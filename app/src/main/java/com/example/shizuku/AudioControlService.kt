package com.example.shizuku

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaRoute2Info
import android.media.RoutingSessionInfo
import android.os.Handler
import android.os.Looper
import android.os.RemoteCallbackList
import android.util.Log
import androidx.annotation.Keep
import com.example.audio.ActiveAudioApp
import com.example.audio.IAudioControlService
import com.example.audio.IAudioPlaybackEventListener
import com.example.audio.OutputAudioDevice
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.system.exitProcess

@Keep
class AudioControlService(private val context: Context) : IAudioControlService.Stub() {

    private data class OutputDeviceTarget(
        val id: Int,
        val type: Int,
        val address: String,
        val name: String
    )

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val packageManager: PackageManager = context.packageManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val listeners = RemoteCallbackList<IAudioPlaybackEventListener>()
    private val appliedVolumes = ConcurrentHashMap<String, Float>()
    private val routedDevices = ConcurrentHashMap<String, OutputDeviceTarget>()
    private val unsupportedVolumePackages = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val knownPlayerIds = Collections.newSetFromMap(ConcurrentHashMap<Int, Boolean>())
    private val pidPackageCache = ConcurrentHashMap<Int, String>()

    private val packageRegex = Regex("^[a-zA-Z0-9._]+$")

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            handlePlaybackChanged(configs)
        }
    }

    init {
        try {
            audioManager.registerAudioPlaybackCallback(playbackCallback, mainHandler)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register AudioPlaybackCallback", t)
        }
    }

    private fun handlePlaybackChanged(configs: List<AudioPlaybackConfiguration>) {
        val currentOutputCategory = getCurrentOutputCategory()
        val seenPlayerIds = HashSet<Int>()

        for (config in configs) {
            val playerId = getPlayerInterfaceId(config)
            seenPlayerIds.add(playerId)

            val uid = getClientUid(config)
            val pid = getClientPid(config)
            val pkg = resolvePackageName(pid, uid) ?: continue

            val isNewPlayer = knownPlayerIds.add(playerId)
            if (isNewPlayer) {
                appliedVolumes[pkg]?.let { savedVol ->
                    applyVolumeToConfig(config, pkg, savedVol)
                }
                routedDevices[pkg]?.let { savedRoute ->
                    applyDeviceRoutingInternal(pkg, uid, savedRoute)
                }
                notifyNewPlayback(pkg, uid, currentOutputCategory)
            }
        }

        knownPlayerIds.retainAll(seenPlayerIds)
        notifyPlaybackAppsChanged(buildActiveAudioApps(configs))
    }

    override fun getActiveAudioApps(): List<ActiveAudioApp> {
        val configs = try {
            audioManager.activePlaybackConfigurations
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to read activePlaybackConfigurations", t)
            emptyList()
        }
        return buildActiveAudioApps(configs)
    }

    private fun buildActiveAudioApps(configs: List<AudioPlaybackConfiguration>): List<ActiveAudioApp> {
        val byPackage = LinkedHashMap<String, ActiveAudioApp>()
        val processMap = buildPidToPackageMap()

        for (config in configs) {
            val pid = getClientPid(config)
            val uid = getClientUid(config)
            val pkg = processMap[pid] ?: resolvePackageName(pid, uid) ?: continue
            val playerId = getPlayerInterfaceId(config)
            val state = getPlayerState(config)
            val supportsVol = !unsupportedVolumePackages.contains(pkg) && hasPlayerProxy(config)
            val currentMultiplier = appliedVolumes[pkg] ?: 1.0f
            val route = routedDevices[pkg]

            val existing = byPackage[pkg]
            if (existing == null || state == PLAYER_STATE_STARTED) {
                byPackage[pkg] = ActiveAudioApp(
                    packageName = pkg,
                    uid = uid,
                    pid = pid,
                    playerId = playerId,
                    playerState = state,
                    volumeMultiplier = currentMultiplier,
                    supportsVolumeControl = supportsVol,
                    multiSoundEnabled = isMultiSoundEnabled(pkg),
                    routedDeviceId = route?.id ?: -1,
                    routedDeviceName = route?.name ?: ""
                )
            }
        }

        return byPackage.values.toList()
    }

    override fun setAppVolume(packageName: String, volume: Float): Boolean {
        val clamped = volume.coerceIn(0.0f, 1.0f)
        appliedVolumes[packageName] = clamped

        val configs = try {
            audioManager.activePlaybackConfigurations
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to get active playback configurations", t)
            return false
        }

        var appliedAny = false
        var hadTargetPlayer = false
        val processMap = buildPidToPackageMap()

        for (config in configs) {
            val pid = getClientPid(config)
            val uid = getClientUid(config)
            val pkg = processMap[pid] ?: resolvePackageName(pid, uid)
            if (pkg == packageName) {
                hadTargetPlayer = true
                if (applyVolumeToConfig(config, packageName, clamped)) {
                    appliedAny = true
                }
            }
        }

        return appliedAny || !hadTargetPlayer
    }

    override fun resetAppVolume(packageName: String): Boolean {
        appliedVolumes.remove(packageName)
        unsupportedVolumePackages.remove(packageName)
        val result = setAppVolume(packageName, 1.0f)
        appliedVolumes.remove(packageName)
        return result
    }

    private fun applyVolumeToConfig(
        config: AudioPlaybackConfiguration,
        packageName: String,
        volume: Float
    ): Boolean {
        return try {
            val proxy = getPlayerProxy(config)
            if (proxy == null) {
                unsupportedVolumePackages.add(packageName)
                false
            } else {
                val setVolumeMethod = proxy.javaClass.getMethod("setVolume", Float::class.javaPrimitiveType)
                setVolumeMethod.isAccessible = true
                setVolumeMethod.invoke(proxy, volume)
                unsupportedVolumePackages.remove(packageName)
                true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "PlayerProxy.setVolume failed for $packageName (likely native/AAudio stream)", t)
            unsupportedVolumePackages.add(packageName)
            false
        }
    }

    override fun setMultiSoundEnabled(packageName: String, enabled: Boolean): Boolean {
        if (!packageRegex.matches(packageName)) return false
        val mode = if (enabled) "ignore" else "default"
        return try {
            val process = ProcessBuilder("appops", "set", packageName, "TAKE_AUDIO_FOCUS", mode)
                .redirectErrorStream(true)
                .start()
            val exitCode = process.waitFor()
            exitCode == 0
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to set TAKE_AUDIO_FOCUS appop for $packageName", t)
            false
        }
    }

    override fun isMultiSoundEnabled(packageName: String): Boolean {
        if (!packageRegex.matches(packageName)) return false
        return try {
            val process = ProcessBuilder("appops", "get", packageName, "TAKE_AUDIO_FOCUS")
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            output.contains("ignore", ignoreCase = true)
        } catch (t: Throwable) {
            false
        }
    }

    override fun getAvailableOutputDevices(): List<OutputAudioDevice> {
        val rawDevices = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        } catch (t: Throwable) {
            emptyArray()
        }

        val seenKeys = HashSet<String>()
        val results = ArrayList<OutputAudioDevice>()

        for (info in rawDevices) {
            val category = mapDeviceCategory(info.type) ?: continue
            val name = buildFriendlyDeviceName(info)
            val address = info.address ?: ""
            val dedupKey = "${info.type}|$address|$name"
            if (seenKeys.add(dedupKey)) {
                results.add(
                    OutputAudioDevice(
                        id = info.id,
                        type = info.type,
                        productName = name,
                        address = address,
                        category = category
                    )
                )
            }
        }

        return results.sortedWith(compareBy<OutputAudioDevice> { it.category }.thenBy { it.productName })
    }

    override fun setAppOutputDevice(
        packageName: String,
        deviceId: Int,
        deviceType: Int,
        deviceAddress: String,
        deviceName: String
    ): Boolean {
        if (!packageRegex.matches(packageName)) return false
        val target = OutputDeviceTarget(deviceId, deviceType, deviceAddress, deviceName)
        routedDevices[packageName] = target
        val uid = resolveUidForPackage(packageName)
        return applyDeviceRoutingInternal(packageName, uid, target)
    }

    override fun clearAppOutputDevice(packageName: String): Boolean {
        if (!packageRegex.matches(packageName)) return false
        routedDevices.remove(packageName)
        val uid = resolveUidForPackage(packageName)
        var cleared = false

        // 1. Clear hidden IAudioService UID device affinity if supported
        if (uid > 0) {
            cleared = clearUidAffinityViaAudioService(uid) || cleared
        }

        // 2. Clear preferred strategy if set
        cleared = clearPreferredMediaStrategy() || cleared

        // 3. Reset MediaRouter2Manager active session back to system default route
        cleared = resetMediaRouter2Session(packageName) || cleared

        return cleared || true
    }

    private fun applyDeviceRoutingInternal(
        packageName: String,
        uid: Int,
        target: OutputDeviceTarget
    ): Boolean {
        var routed = false

        // Layer 1: Hidden IAudioService.setUidDeviceAffinity (per-UID hardware routing)
        if (uid > 0 && setUidAffinityViaAudioService(uid, target)) {
            routed = true
        }

        // Layer 2: Privileged MediaRouter2Manager session transfer (Android 13-15 media routing)
        if (transferMediaRouter2Session(packageName, target)) {
            routed = true
        }

        // Layer 3: AudioManager.setPreferredDeviceForStrategy fallback for media usage
        if (setPreferredMediaStrategy(target)) {
            routed = true
        }

        return routed
    }

    @SuppressLint("PrivateApi")
    private fun setUidAffinityViaAudioService(uid: Int, target: OutputDeviceTarget): Boolean {
        return try {
            val getService = AudioManager::class.java.getDeclaredMethod("getService")
            getService.isAccessible = true
            val audioService = getService.invoke(null) ?: return false

            val types = intArrayOf(target.type)
            val addresses = arrayOf(target.address)

            val candidate = audioService.javaClass.methods.firstOrNull { method ->
                method.name == "setUidDeviceAffinity"
            } ?: return false

            val params = candidate.parameterTypes
            when (params.size) {
                3 -> {
                    candidate.invoke(audioService, uid, types, addresses)
                    true
                }
                4 -> {
                    candidate.invoke(audioService, null, uid, types, addresses)
                    true
                }
                else -> false
            }
        } catch (t: Throwable) {
            Log.d(TAG, "IAudioService.setUidDeviceAffinity unavailable: ${t.message}")
            false
        }
    }

    @SuppressLint("PrivateApi")
    private fun clearUidAffinityViaAudioService(uid: Int): Boolean {
        return try {
            val getService = AudioManager::class.java.getDeclaredMethod("getService")
            getService.isAccessible = true
            val audioService = getService.invoke(null) ?: return false

            val candidate = audioService.javaClass.methods.firstOrNull { method ->
                method.name == "removeUidDeviceAffinity"
            } ?: return false

            when (candidate.parameterTypes.size) {
                1 -> {
                    candidate.invoke(audioService, uid)
                    true
                }
                2 -> {
                    candidate.invoke(audioService, null, uid)
                    true
                }
                else -> false
            }
        } catch (t: Throwable) {
            Log.d(TAG, "IAudioService.removeUidDeviceAffinity unavailable: ${t.message}")
            false
        }
    }

    @SuppressLint("PrivateApi")
    private fun transferMediaRouter2Session(packageName: String, target: OutputDeviceTarget): Boolean {
        return try {
            val mrmClass = Class.forName("android.media.MediaRouter2Manager")
            val getInstance = mrmClass.getMethod("getInstance", Context::class.java)
            val mrm = getInstance.invoke(null, context) ?: return false

            val getSessions = mrmClass.getMethod("getRoutingSessions", String::class.java)
            @Suppress("UNCHECKED_CAST")
            val sessions = getSessions.invoke(mrm, packageName) as? List<RoutingSessionInfo> ?: emptyList()

            val getAllRoutes = mrmClass.getMethod("getAllRoutes")
            @Suppress("UNCHECKED_CAST")
            val routes = getAllRoutes.invoke(mrm) as? List<MediaRoute2Info> ?: emptyList()

            val targetRoute = matchMediaRoute(routes, target) ?: return false
            val transferMethod = mrmClass.getMethod(
                "transfer",
                RoutingSessionInfo::class.java,
                MediaRoute2Info::class.java
            )

            var transferred = false
            for (session in sessions) {
                transferMethod.invoke(mrm, session, targetRoute)
                transferred = true
            }
            transferred
        } catch (t: Throwable) {
            Log.d(TAG, "MediaRouter2Manager transfer unavailable: ${t.message}")
            false
        }
    }

    @SuppressLint("PrivateApi")
    private fun resetMediaRouter2Session(packageName: String): Boolean {
        return try {
            val mrmClass = Class.forName("android.media.MediaRouter2Manager")
            val mrm = mrmClass.getMethod("getInstance", Context::class.java).invoke(null, context) ?: return false
            val getSessions = mrmClass.getMethod("getRoutingSessions", String::class.java)
            @Suppress("UNCHECKED_CAST")
            val sessions = getSessions.invoke(mrm, packageName) as? List<RoutingSessionInfo> ?: emptyList()
            val getSystemRoutes = mrmClass.getMethod("getSystemRoutingSession", String::class.java)
            val systemSession = getSystemRoutes.invoke(mrm, null as String?) as? RoutingSessionInfo
            val systemRouteId = systemSession?.selectedRoutes?.firstOrNull()
            val getAllRoutes = mrmClass.getMethod("getAllRoutes")
            @Suppress("UNCHECKED_CAST")
            val routes = getAllRoutes.invoke(mrm) as? List<MediaRoute2Info> ?: emptyList()
            val defaultRoute = routes.firstOrNull { it.id == systemRouteId }
                ?: routes.firstOrNull { it.isSystemRoute }
                ?: return false

            val transferMethod = mrmClass.getMethod(
                "transfer",
                RoutingSessionInfo::class.java,
                MediaRoute2Info::class.java
            )
            for (session in sessions) {
                transferMethod.invoke(mrm, session, defaultRoute)
            }
            sessions.isNotEmpty()
        } catch (t: Throwable) {
            false
        }
    }

    private fun matchMediaRoute(routes: List<MediaRoute2Info>, target: OutputDeviceTarget): MediaRoute2Info? {
        val desiredRouteType = when (target.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> MediaRoute2Info.TYPE_BUILTIN_SPEAKER
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> MediaRoute2Info.TYPE_WIRED_HEADSET
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> MediaRoute2Info.TYPE_WIRED_HEADPHONES
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> MediaRoute2Info.TYPE_BLUETOOTH_A2DP
            AudioDeviceInfo.TYPE_USB_DEVICE -> MediaRoute2Info.TYPE_USB_DEVICE
            AudioDeviceInfo.TYPE_USB_HEADSET -> MediaRoute2Info.TYPE_USB_HEADSET
            AudioDeviceInfo.TYPE_HDMI -> MediaRoute2Info.TYPE_HDMI
            AudioDeviceInfo.TYPE_HEARING_AID -> MediaRoute2Info.TYPE_HEARING_AID
            AudioDeviceInfo.TYPE_BLE_HEADSET -> MediaRoute2Info.TYPE_BLE_HEADSET
            else -> MediaRoute2Info.TYPE_UNKNOWN
        }

        return routes.firstOrNull { route ->
            route.name.toString().equals(target.name, ignoreCase = true)
        } ?: routes.firstOrNull { route ->
            desiredRouteType != MediaRoute2Info.TYPE_UNKNOWN && route.type == desiredRouteType
        }
    }

    @SuppressLint("PrivateApi")
    private fun setPreferredMediaStrategy(target: OutputDeviceTarget): Boolean {
        return try {
            val strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy")
            val strategies = strategyClass.getMethod("getAudioProductStrategies")
                .invoke(null) as? List<*> ?: return false
            val supportsMethod = strategyClass.getMethod("supportsAudioAttributes", AudioAttributes::class.java)
            val mediaAttr = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            val mediaStrategy = strategies.firstOrNull { strategy ->
                strategy != null && (supportsMethod.invoke(strategy, mediaAttr) as? Boolean == true)
            } ?: return false

            val deviceAttrClass = Class.forName("android.media.AudioDeviceAttributes")
            val roleOutput = deviceAttrClass.getField("ROLE_OUTPUT").getInt(null)
            val ctor = deviceAttrClass.getConstructor(
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            val deviceAttributes = ctor.newInstance(roleOutput, target.type, target.address)

            val setPreferred = AudioManager::class.java.getMethod(
                "setPreferredDeviceForStrategy",
                strategyClass,
                deviceAttrClass
            )
            setPreferred.invoke(audioManager, mediaStrategy, deviceAttributes) as? Boolean ?: false
        } catch (t: Throwable) {
            Log.d(TAG, "setPreferredDeviceForStrategy failed: ${t.message}")
            false
        }
    }

    @SuppressLint("PrivateApi")
    private fun clearPreferredMediaStrategy(): Boolean {
        return try {
            val strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy")
            val strategies = strategyClass.getMethod("getAudioProductStrategies")
                .invoke(null) as? List<*> ?: return false
            val supportsMethod = strategyClass.getMethod("supportsAudioAttributes", AudioAttributes::class.java)
            val mediaAttr = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            val mediaStrategy = strategies.firstOrNull { strategy ->
                strategy != null && (supportsMethod.invoke(strategy, mediaAttr) as? Boolean == true)
            } ?: return false

            val clearPreferred = AudioManager::class.java.getMethod(
                "clearPreferredDeviceForStrategy",
                strategyClass
            )
            clearPreferred.invoke(audioManager, mediaStrategy) as? Boolean ?: false
        } catch (t: Throwable) {
            false
        }
    }

    override fun getCurrentOutputCategory(): Int {
        val outputs = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        } catch (t: Throwable) {
            emptyArray()
        }

        val hasBluetooth = outputs.any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                it.type == AudioDeviceInfo.TYPE_HEARING_AID
        }
        if (hasBluetooth) return OutputAudioDevice.CATEGORY_BLUETOOTH

        val hasWiredOrUsb = outputs.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_HDMI
        }
        if (hasWiredOrUsb) return OutputAudioDevice.CATEGORY_WIRED_USB

        return OutputAudioDevice.CATEGORY_SPEAKER
    }

    override fun getMasterMediaVolume(): Int = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

    override fun getMasterMediaMaxVolume(): Int = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    override fun setMasterMediaVolume(index: Int) {
        val max = getMasterMediaMaxVolume()
        val clamped = index.coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
    }

    override fun registerListener(listener: IAudioPlaybackEventListener?) {
        if (listener != null) {
            listeners.register(listener)
        }
    }

    override fun unregisterListener(listener: IAudioPlaybackEventListener?) {
        if (listener != null) {
            listeners.unregister(listener)
        }
    }

    override fun destroy() {
        try {
            audioManager.unregisterAudioPlaybackCallback(playbackCallback)
        } catch (_: Throwable) {
        }
        listeners.kill()
        exitProcess(0)
    }

    private fun notifyPlaybackAppsChanged(apps: List<ActiveAudioApp>) {
        val count = listeners.beginBroadcast()
        try {
            for (i in 0 until count) {
                try {
                    listeners.getBroadcastItem(i).onPlaybackAppsChanged(apps)
                } catch (_: Throwable) {
                }
            }
        } finally {
            listeners.finishBroadcast()
        }
    }

    private fun notifyNewPlayback(packageName: String, uid: Int, outputCategory: Int) {
        val count = listeners.beginBroadcast()
        try {
            for (i in 0 until count) {
                try {
                    listeners.getBroadcastItem(i).onNewPlaybackStarted(packageName, uid, outputCategory)
                } catch (_: Throwable) {
                }
            }
        } finally {
            listeners.finishBroadcast()
        }
    }

    private fun buildPidToPackageMap(): Map<Int, String> {
        val map = HashMap<Int, String>()
        try {
            val running = activityManager.runningAppProcesses ?: emptyList()
            for (proc in running) {
                val pkg = proc.pkgList?.firstOrNull() ?: proc.processName.substringBefore(":")
                if (pkg.isNotBlank()) {
                    map[proc.pid] = pkg
                    pidPackageCache[proc.pid] = pkg
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to query runningAppProcesses", t)
        }
        return map
    }

    private fun resolvePackageName(pid: Int, uid: Int): String? {
        if (pid > 0) {
            pidPackageCache[pid]?.let { return it }
            try {
                val running = activityManager.runningAppProcesses ?: emptyList()
                for (proc in running) {
                    if (proc.pid == pid) {
                        val pkg = proc.pkgList?.firstOrNull() ?: proc.processName.substringBefore(":")
                        if (pkg.isNotBlank()) {
                            pidPackageCache[pid] = pkg
                            return pkg
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        if (uid > 0) {
            try {
                val pkgs = packageManager.getPackagesForUid(uid)
                if (!pkgs.isNullOrEmpty()) {
                    val pkg = pkgs[0]
                    if (pid > 0) pidPackageCache[pid] = pkg
                    return pkg
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun resolveUidForPackage(packageName: String): Int {
        return try {
            packageManager.getPackageUid(packageName, PackageManager.PackageInfoFlags.of(0))
        } catch (_: Throwable) {
            -1
        }
    }

    private fun getClientPid(config: AudioPlaybackConfiguration): Int {
        return try {
            AudioPlaybackConfiguration::class.java.getMethod("getClientPid").invoke(config) as? Int ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun getClientUid(config: AudioPlaybackConfiguration): Int {
        return try {
            AudioPlaybackConfiguration::class.java.getMethod("getClientUid").invoke(config) as? Int ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun getPlayerInterfaceId(config: AudioPlaybackConfiguration): Int {
        return try {
            AudioPlaybackConfiguration::class.java.getMethod("getPlayerInterfaceId").invoke(config) as? Int ?: config.hashCode()
        } catch (_: Throwable) {
            config.hashCode()
        }
    }

    private fun getPlayerState(config: AudioPlaybackConfiguration): Int {
        return try {
            AudioPlaybackConfiguration::class.java.getMethod("getPlayerState").invoke(config) as? Int ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun getPlayerProxy(config: AudioPlaybackConfiguration): Any? {
        return try {
            AudioPlaybackConfiguration::class.java.getMethod("getPlayerProxy").invoke(config)
        } catch (_: Throwable) {
            null
        }
    }

    private fun hasPlayerProxy(config: AudioPlaybackConfiguration): Boolean = getPlayerProxy(config) != null

    private fun mapDeviceCategory(type: Int): Int? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputAudioDevice.CATEGORY_SPEAKER
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HEARING_AID -> OutputAudioDevice.CATEGORY_BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_HDMI -> OutputAudioDevice.CATEGORY_WIRED_USB
        else -> null
    }

    private fun buildFriendlyDeviceName(info: AudioDeviceInfo): String {
        val rawName = info.productName?.toString()?.trim().orEmpty()
        return when (info.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Speaker"
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> rawName.ifBlank { "Wired Headphones" }
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET -> rawName.ifBlank { "USB Audio Device" }
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> rawName.ifBlank { "Bluetooth Audio" }
            AudioDeviceInfo.TYPE_HDMI -> rawName.ifBlank { "HDMI Display Audio" }
            AudioDeviceInfo.TYPE_HEARING_AID -> rawName.ifBlank { "Hearing Aid" }
            else -> rawName.ifBlank { "Audio Device #${info.id}" }
        }
    }

    companion object {
        private const val TAG = "SoundCraftUserService"
        private const val PLAYER_STATE_STARTED = 2
    }
}
