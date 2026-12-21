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
import java.util.concurrent.TimeUnit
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
    private val silencedPackages = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val checkedPlayAudioOpPackages = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val multiSoundCache = ConcurrentHashMap<String, Boolean>()
    private val lastPlayerStates = ConcurrentHashMap<Int, Int>()
    private val pidPackageCache = ConcurrentHashMap<Int, String>()

    private val packageRegex = Regex("^[a-zA-Z0-9._]+$")

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            handlePlaybackChanged(configs)
        }
    }

    @Volatile
    private var defaultCallTarget: OutputDeviceTarget? = null

    private val modeChangedListener = AudioManager.OnModeChangedListener { mode ->
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) {
            defaultCallTarget?.let { target ->
                applyCallDeviceRouting(target)
            }
        }
    }

    init {
        enableHiddenApiBypass()
        try {
            audioManager.registerAudioPlaybackCallback(playbackCallback, mainHandler)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register AudioPlaybackCallback", t)
        }
        try {
            audioManager.addOnModeChangedListener(context.mainExecutor, modeChangedListener)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register OnModeChangedListener", t)
        }
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun enableHiddenApiBypass() {
        try {
            val forName = Class::class.java.getDeclaredMethod("forName", String::class.java)
            val getDeclaredMethod = Class::class.java.getDeclaredMethod(
                "getDeclaredMethod",
                String::class.java,
                arrayOf<Class<*>>().javaClass
            )
            val vmRuntimeClass = forName.invoke(null, "dalvik.system.VMRuntime") as Class<*>
            val getRuntime = getDeclaredMethod.invoke(vmRuntimeClass, "getRuntime", null) as java.lang.reflect.Method
            val setHiddenApiExemptions = getDeclaredMethod.invoke(
                vmRuntimeClass,
                "setHiddenApiExemptions",
                arrayOf<Class<*>>(arrayOf<String>().javaClass)
            ) as java.lang.reflect.Method
            val vmRuntime = getRuntime.invoke(null)
            setHiddenApiExemptions.invoke(vmRuntime, arrayOf("L"))
            Log.d(TAG, "Hidden API exemptions enabled")
        } catch (t: Throwable) {
            Log.w(TAG, "Hidden API exemption unavailable", t)
        }
    }

    private fun handlePlaybackChanged(configs: List<AudioPlaybackConfiguration>) {
        val currentOutputCategory = getCurrentOutputCategory()
        val seenPlayerIds = HashSet<Int>()
        val processMap = buildPidToPackageMap()

        for (config in configs) {
            val playerId = getPlayerInterfaceId(config)
            seenPlayerIds.add(playerId)

            val uid = getClientUid(config)
            val pid = getClientPid(config)
            val pkg = processMap[pid] ?: resolvePackageName(pid, uid) ?: continue
            val state = getPlayerState(config)
            val previousState = lastPlayerStates.put(playerId, state)

            val isNewPlayer = previousState == null
            val justStarted = state == PLAYER_STATE_STARTED && previousState != PLAYER_STATE_STARTED

            appliedVolumes[pkg]?.let { savedVol ->
                val isSilenced = isSilenceLevel(savedVol)
                if (isSilenced) {
                    if (!silencedPackages.contains(pkg)) {
                        setPlayAudioBlocked(pkg, true)
                    }
                    // Always enforce 0f on new or playing players for silenced apps
                    if (isNewPlayer || state == PLAYER_STATE_STARTED) {
                        applyVolumeToConfig(config, pkg, 0.0f)
                    }
                } else if (isNewPlayer || justStarted) {
                    applyVolumeToConfig(config, pkg, savedVol)
                }
            }

            if (isNewPlayer || justStarted) {
                routedDevices[pkg]?.let { savedRoute ->
                    applyDeviceRoutingInternal(pkg, uid, savedRoute)
                }
            }

            if (isNewPlayer) {
                notifyNewPlayback(pkg, uid, currentOutputCategory)
            }
        }

        lastPlayerStates.keys.retainAll(seenPlayerIds)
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
            val supportsVol = silencedPackages.contains(pkg) ||
                (!unsupportedVolumePackages.contains(pkg) && hasVolumeHandle(config))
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
                    multiSoundEnabled = multiSoundCache.getOrPut(pkg) { queryMultiSoundEnabled(pkg) },
                    routedDeviceId = route?.id ?: -1,
                    routedDeviceName = route?.name ?: ""
                )
            }
        }

        return byPackage.values.toList()
    }

    override fun setAppVolume(packageName: String, volume: Float): Boolean {
        val normalized = normalizeVolume(volume)
        appliedVolumes[packageName] = normalized
        val shouldSilence = isSilenceLevel(normalized)

        var opApplied = false
        if (shouldSilence) {
            if (!silencedPackages.contains(packageName)) {
                opApplied = setPlayAudioBlocked(packageName, true)
            } else {
                opApplied = true
            }
            checkedPlayAudioOpPackages.add(packageName)
        } else {
            val needsClear = silencedPackages.contains(packageName) ||
                (checkedPlayAudioOpPackages.add(packageName) && isPlayAudioBlocked(packageName))
            if (needsClear) {
                setPlayAudioBlocked(packageName, false)
            }
        }

        val configs = try {
            audioManager.activePlaybackConfigurations
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to get active playback configurations", t)
            return opApplied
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
                if (applyVolumeToConfig(config, packageName, normalized)) {
                    appliedAny = true
                }
            }
        }

        return (shouldSilence && opApplied) || appliedAny || !hadTargetPlayer
    }

    override fun resetAppVolume(packageName: String): Boolean {
        appliedVolumes.remove(packageName)
        unsupportedVolumePackages.remove(packageName)
        setPlayAudioBlocked(packageName, false)
        checkedPlayAudioOpPackages.add(packageName)
        val result = setAppVolume(packageName, 1.0f)
        appliedVolumes.remove(packageName)
        return result
    }

    private fun applyVolumeToConfig(
        config: AudioPlaybackConfiguration,
        packageName: String,
        volume: Float
    ): Boolean {
        val proxyOk = try {
            val proxy = getPlayerProxy(config)
            if (proxy != null) {
                val setVolumeMethod = proxy.javaClass.getMethod("setVolume", Float::class.javaPrimitiveType)
                setVolumeMethod.isAccessible = true
                setVolumeMethod.invoke(proxy, volume)
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "PlayerProxy.setVolume failed for $packageName: ${t.message}")
            false
        }

        if (proxyOk) {
            unsupportedVolumePackages.remove(packageName)
            return true
        }

        // Fallback: call IPlayer.setVolume(float) directly on AudioPlaybackConfiguration
        val iPlayerOk = try {
            val iPlayer = getIPlayer(config)
            if (iPlayer != null) {
                val setVolumeMethod = iPlayer.javaClass.getMethod("setVolume", Float::class.javaPrimitiveType)
                setVolumeMethod.isAccessible = true
                setVolumeMethod.invoke(iPlayer, volume)
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "IPlayer.setVolume failed for $packageName: ${t.message}")
            false
        }

        if (iPlayerOk) {
            unsupportedVolumePackages.remove(packageName)
            return true
        }

        unsupportedVolumePackages.add(packageName)
        return false
    }

    private fun setPlayAudioBlocked(packageName: String, blocked: Boolean): Boolean {
        if (!packageRegex.matches(packageName)) return false
        val mode = if (blocked) "ignore" else "default"
        val commands = listOf(
            arrayOf("appops", "set", packageName, "PLAY_AUDIO", mode),
            arrayOf("cmd", "appops", "set", packageName, "PLAY_AUDIO", mode)
        )
        for (cmd in commands) {
            val (exitCode, output) = runShellCommand(*cmd)
            if (exitCode == 0) {
                if (blocked) {
                    silencedPackages.add(packageName)
                } else {
                    silencedPackages.remove(packageName)
                }
                Log.i(TAG, "PLAY_AUDIO -> $mode for $packageName")
                return true
            } else {
                Log.w(TAG, "PLAY_AUDIO cmd failed ($exitCode) for $packageName: $output")
            }
        }
        return false
    }

    private fun isPlayAudioBlocked(packageName: String): Boolean {
        if (!packageRegex.matches(packageName)) return false
        val (exitCode, output) = runShellCommand("appops", "get", packageName, "PLAY_AUDIO")
        if (exitCode != 0) return false
        val blocked = output.contains("ignore", ignoreCase = true) || output.contains("deny", ignoreCase = true)
        if (blocked) silencedPackages.add(packageName) else silencedPackages.remove(packageName)
        return blocked
    }

    override fun setMultiSoundEnabled(packageName: String, enabled: Boolean): Boolean {
        if (!packageRegex.matches(packageName)) return false
        val mode = if (enabled) "ignore" else "default"
        val (exitCode, output) = runShellCommand("appops", "set", packageName, "TAKE_AUDIO_FOCUS", mode)
        val success = exitCode == 0
        if (success) {
            multiSoundCache[packageName] = enabled
        } else {
            Log.w(TAG, "Failed to set TAKE_AUDIO_FOCUS for $packageName ($exitCode): $output")
        }
        return success
    }

    override fun isMultiSoundEnabled(packageName: String): Boolean {
        if (!packageRegex.matches(packageName)) return false
        return multiSoundCache.getOrPut(packageName) { queryMultiSoundEnabled(packageName) }
    }

    private fun queryMultiSoundEnabled(packageName: String): Boolean {
        val (exitCode, output) = runShellCommand("appops", "get", packageName, "TAKE_AUDIO_FOCUS")
        return exitCode == 0 && output.contains("ignore", ignoreCase = true)
    }

    private fun runShellCommand(vararg command: String): Pair<Int, String> {
        return try {
            val process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return -1 to "timeout"
            }
            process.exitValue() to output
        } catch (t: Throwable) {
            Log.w(TAG, "Shell command failed: ${command.joinToString(" ")}", t)
            -1 to (t.message ?: "error")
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
            val address = info.address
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
        return clearPreferredStrategyForUsage(AudioAttributes.USAGE_MEDIA)
    }

    override fun setDefaultCallBluetoothDevice(
        deviceId: Int,
        deviceType: Int,
        deviceAddress: String,
        deviceName: String
    ): Boolean {
        val target = OutputDeviceTarget(deviceId, deviceType, deviceAddress, deviceName)
        defaultCallTarget = target
        return applyCallDeviceRouting(target)
    }

    override fun clearDefaultCallBluetoothDevice(): Boolean {
        defaultCallTarget = null
        var cleared = false
        try {
            audioManager.clearCommunicationDevice()
            cleared = true
        } catch (t: Throwable) {
            Log.d(TAG, "clearCommunicationDevice unavailable: ${t.message}")
        }
        cleared = clearPreferredStrategyForUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION) || cleared
        return cleared || true
    }

    private fun applyCallDeviceRouting(target: OutputDeviceTarget): Boolean {
        var routed = false
        try {
            val commDevices = audioManager.availableCommunicationDevices
            val match = commDevices.firstOrNull { dev ->
                target.address.isNotBlank() && dev.address.equals(target.address, ignoreCase = true)
            } ?: commDevices.firstOrNull { dev ->
                target.name.isNotBlank() && dev.productName?.toString()?.equals(target.name, ignoreCase = true) == true
            } ?: commDevices.firstOrNull { dev ->
                dev.id == target.id
            }
            if (match != null) {
                routed = audioManager.setCommunicationDevice(match)
            }
        } catch (t: Throwable) {
            Log.d(TAG, "setCommunicationDevice failed: ${t.message}")
        }

        if (setPreferredStrategyForUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION, target)) {
            routed = true
        }
        return routed
    }

    @SuppressLint("PrivateApi")
    private fun setPreferredStrategyForUsage(usage: Int, target: OutputDeviceTarget): Boolean {
        return try {
            val strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy")
            val strategies = strategyClass.getMethod("getAudioProductStrategies")
                .invoke(null) as? List<*> ?: return false
            val supportsMethod = strategyClass.getMethod("supportsAudioAttributes", AudioAttributes::class.java)
            val attr = AudioAttributes.Builder().setUsage(usage).build()
            val matchedStrategy = strategies.firstOrNull { strategy ->
                strategy != null && (supportsMethod.invoke(strategy, attr) as? Boolean == true)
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
            setPreferred.invoke(audioManager, matchedStrategy, deviceAttributes) as? Boolean ?: false
        } catch (t: Throwable) {
            Log.d(TAG, "setPreferredDeviceForStrategy(usage=$usage) failed: ${t.message}")
            false
        }
    }

    @SuppressLint("PrivateApi")
    private fun clearPreferredStrategyForUsage(usage: Int): Boolean {
        return try {
            val strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy")
            val strategies = strategyClass.getMethod("getAudioProductStrategies")
                .invoke(null) as? List<*> ?: return false
            val supportsMethod = strategyClass.getMethod("supportsAudioAttributes", AudioAttributes::class.java)
            val attr = AudioAttributes.Builder().setUsage(usage).build()
            val matchedStrategy = strategies.firstOrNull { strategy ->
                strategy != null && (supportsMethod.invoke(strategy, attr) as? Boolean == true)
            } ?: return false

            val clearPreferred = AudioManager::class.java.getMethod(
                "clearPreferredDeviceForStrategy",
                strategyClass
            )
            clearPreferred.invoke(audioManager, matchedStrategy) as? Boolean ?: false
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

    override fun getCallVolume(): Int = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)

    override fun getCallMaxVolume(): Int = audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)

    override fun setCallVolume(index: Int) {
        val max = getCallMaxVolume().coerceAtLeast(1)
        val clamped = index.coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, clamped, 0)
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
        try {
            audioManager.removeOnModeChangedListener(modeChangedListener)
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
            val method = AudioPlaybackConfiguration::class.java.getMethod("getPlayerProxy")
            method.isAccessible = true
            method.invoke(config)
        } catch (_: Throwable) {
            null
        }
    }

    private fun getIPlayer(config: AudioPlaybackConfiguration): Any? {
        return try {
            val method = AudioPlaybackConfiguration::class.java.getMethod("getIPlayer")
            method.isAccessible = true
            method.invoke(config)
        } catch (_: Throwable) {
            null
        }
    }

    private fun hasVolumeHandle(config: AudioPlaybackConfiguration): Boolean =
        getPlayerProxy(config) != null || getIPlayer(config) != null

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
        const val SILENCE_THRESHOLD = 0.01f

        fun normalizeVolume(volume: Float): Float {
            val clamped = volume.coerceIn(0.0f, 1.0f)
            return if (clamped <= SILENCE_THRESHOLD) 0.0f else clamped
        }

        fun isSilenceLevel(volume: Float): Boolean = volume <= SILENCE_THRESHOLD
    }
}
