package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.IBinder
import android.util.Log
import com.example.BuildConfig
import com.example.audio.ActiveAudioApp
import com.example.audio.IAudioControlService
import com.example.audio.IAudioPlaybackEventListener
import com.example.audio.OutputAudioDevice
import com.example.data.OutputCategory
import com.example.data.SavedOutputRoute
import com.example.data.SoundPreferencesRepository
import com.example.data.SoundProfile
import com.example.data.VolumeAutomationRule
import com.example.diagnostics.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

enum class ShizukuStatus {
    NOT_INSTALLED,
    STOPPED,
    PERMISSION_REQUIRED,
    CONNECTING,
    CONNECTED
}

class ShizukuAudioManager private constructor(private val context: Context) {

    private val appContext = context.applicationContext
    private val repository = SoundPreferencesRepository.getInstance(appContext)
    private val localAudioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var remoteService: IAudioControlService? = null
    private var listenersRegistered = false
    private var outputCategoryObserverStarted = false
    private var modeListenerRegistered = false
    private var isBound = false

    private val _status = MutableStateFlow(ShizukuStatus.STOPPED)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val _activeApps = MutableStateFlow<List<ActiveAudioApp>>(emptyList())
    val activeApps: StateFlow<List<ActiveAudioApp>> = _activeApps.asStateFlow()

    private val _outputDevices = MutableStateFlow<List<OutputAudioDevice>>(emptyList())
    val outputDevices: StateFlow<List<OutputAudioDevice>> = _outputDevices.asStateFlow()

    private val _currentOutputCategory = MutableStateFlow(OutputCategory.SPEAKER)
    val currentOutputCategory: StateFlow<OutputCategory> = _currentOutputCategory.asStateFlow()

    private val _activeBluetoothDeviceName = MutableStateFlow<String?>(null)
    val activeBluetoothDeviceName: StateFlow<String?> = _activeBluetoothDeviceName.asStateFlow()

    private val _masterVolume = MutableStateFlow(localAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    val masterVolume: StateFlow<Int> = _masterVolume.asStateFlow()

    private val _masterMaxVolume = MutableStateFlow(localAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1))
    val masterMaxVolume: StateFlow<Int> = _masterMaxVolume.asStateFlow()

    private val _callVolume = MutableStateFlow(localAudioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL))
    val callVolume: StateFlow<Int> = _callVolume.asStateFlow()

    private val _callMaxVolume = MutableStateFlow(localAudioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1))
    val callMaxVolume: StateFlow<Int> = _callMaxVolume.asStateFlow()

    private val _isInCall = MutableStateFlow(isCallMode(localAudioManager.mode))
    val isInCall: StateFlow<Boolean> = _isInCall.asStateFlow()

    private val _lastSpotlightPackage = MutableStateFlow<String?>(null)
    val lastSpotlightPackage: StateFlow<String?> = _lastSpotlightPackage.asStateFlow()

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

    private val modeChangedListener = AudioManager.OnModeChangedListener { mode ->
        val inCall = isCallMode(mode)
        _isInCall.value = inCall
        refreshCallVolumeLocal()
        if (inCall) {
            scope.launch {
                val settings = repository.getSettingsOnce()
                settings.defaultCallBluetoothDevice?.let { route ->
                    try {
                        remoteService?.setDefaultCallBluetoothDevice(
                            route.deviceId,
                            route.deviceType,
                            route.deviceAddress,
                            route.deviceName
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    fun setForegroundPackage(packageName: String) {
        if (packageName.isNotBlank()) {
            _foregroundPackage.value = packageName
        }
    }

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(appContext, AudioControlService::class.java))
            .daemon(false)
            .processNameSuffix("audio_control")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val playbackListener = object : IAudioPlaybackEventListener.Stub() {
        override fun onPlaybackAppsChanged(activeApps: MutableList<ActiveAudioApp>?) {
            val list = activeApps ?: emptyList()
            _activeApps.value = list
            list.firstOrNull { it.playerState == 2 }?.let { playing ->
                _lastSpotlightPackage.value = playing.packageName
            } ?: list.firstOrNull()?.let { first ->
                _lastSpotlightPackage.value = first.packageName
            }
            scope.launch {
                refreshLocalAndDevices()
            }
        }

        override fun onNewPlaybackStarted(packageName: String?, uid: Int, outputCategory: Int) {
            if (packageName.isNullOrBlank()) return
            _lastSpotlightPackage.value = packageName
            val category = OutputCategory.fromCode(outputCategory)
            _currentOutputCategory.value = category
            scope.launch {
                val settings = repository.getSettingsOnce()
                val saved = repository.getSavedAppOnce(packageName) ?: return@launch
                val btName = _activeBluetoothDeviceName.value
                val targetVol = AudioControlService.normalizeVolume(
                    saved.volumeFor(category, settings.perOutputCategoryEnabled, btName)
                )
                try {
                    remoteService?.setAppVolume(packageName, targetVol)
                } catch (_: Throwable) {
                }
                saved.outputRoute?.let { route ->
                    try {
                        remoteService?.setAppOutputDevice(
                            packageName,
                            route.deviceId,
                            route.deviceType,
                            route.deviceAddress,
                            route.deviceName
                        )
                    } catch (_: Throwable) {
                    }
                }
                refreshFromRemote()
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = IAudioControlService.Stub.asInterface(service)
            remoteService = stub
            isBound = true
            _status.value = ShizukuStatus.CONNECTED
            try {
                stub?.registerListener(playbackListener)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register listener on UserService", t)
            }
            scope.launch {
                syncSavedConfigsToService()
                refreshFromRemote()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remoteService = null
            isBound = false
            evaluateShizukuState()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        evaluateShizukuState()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        remoteService = null
        isBound = false
        evaluateShizukuState()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE && grantResult == PackageManager.PERMISSION_GRANTED) {
            bindAudioService()
        } else {
            evaluateShizukuState()
        }
    }

    fun initialize() {
        if (!listenersRegistered) {
            listenersRegistered = true
            try {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to attach Shizuku listeners", t)
            }
        }
        if (!modeListenerRegistered) {
            modeListenerRegistered = true
            try {
                localAudioManager.addOnModeChangedListener(appContext.mainExecutor, modeChangedListener)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to attach OnModeChangedListener", t)
            }
        }
        if (!outputCategoryObserverStarted) {
            outputCategoryObserverStarted = true
            scope.launch {
                _currentOutputCategory
                    .drop(1)
                    .collect {
                        if (remoteService != null) {
                            syncSavedConfigsToService()
                        }
                    }
            }
            scope.launch {
                _activeBluetoothDeviceName
                    .drop(1)
                    .collect {
                        if (remoteService != null) {
                            syncSavedConfigsToService()
                        }
                    }
            }
        }
        evaluateShizukuState()
        scope.launch { refreshLocalAndDevices() }
    }

    fun evaluateShizukuState() {
        val shizukuInstalled = isShizukuManagerInstalled()
        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }

        if (!binderAlive) {
            val next = if (shizukuInstalled) ShizukuStatus.STOPPED else ShizukuStatus.NOT_INSTALLED
            _status.value = next
            CrashReporter.setCustomKey(appContext, "shizuku_status", next.name)
            return
        }

        val hasPermission = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        if (!hasPermission) {
            _status.value = ShizukuStatus.PERMISSION_REQUIRED
            CrashReporter.setCustomKey(appContext, "shizuku_status", ShizukuStatus.PERMISSION_REQUIRED.name)
            return
        }

        if (remoteService != null && isBound) {
            _status.value = ShizukuStatus.CONNECTED
            CrashReporter.setCustomKey(appContext, "shizuku_status", ShizukuStatus.CONNECTED.name)
        } else {
            bindAudioService()
        }
    }

    fun requestPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                evaluateShizukuState()
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bindAudioService()
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed requesting Shizuku permission", t)
            evaluateShizukuState()
        }
    }

    fun openShizukuApp() {
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(launchIntent)
        }
    }

    private fun bindAudioService() {
        try {
            _status.value = ShizukuStatus.CONNECTING
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed binding Shizuku UserService", t)
            _status.value = ShizukuStatus.STOPPED
        }
    }

    fun refreshState() {
        evaluateShizukuState()
        scope.launch {
            refreshLocalAndDevices()
            refreshFromRemote()
        }
    }

    fun syncSavedConfigs() {
        scope.launch {
            syncSavedConfigsToService()
            refreshFromRemote()
        }
    }

    private suspend fun syncSavedConfigsToService() {
        val svc = remoteService ?: return
        val settings = repository.getSettingsOnce()
        val devices = try {
            svc.availableOutputDevices ?: queryLocalOutputDevices()
        } catch (_: Throwable) {
            queryLocalOutputDevices()
        }
        _outputDevices.value = devices
        val category = try {
            OutputCategory.fromCode(svc.currentOutputCategory)
        } catch (_: Throwable) {
            detectLocalOutputCategory()
        }
        _currentOutputCategory.value = category
        val btName = detectActiveBluetoothDeviceName(devices)
        _activeBluetoothDeviceName.value = btName

        val defaultCallBt = settings.defaultCallBluetoothDevice
        if (defaultCallBt != null) {
            try {
                svc.setDefaultCallBluetoothDevice(
                    defaultCallBt.deviceId,
                    defaultCallBt.deviceType,
                    defaultCallBt.deviceAddress,
                    defaultCallBt.deviceName
                )
            } catch (_: Throwable) {
            }
        }

        val savedApps = repository.savedAppsFlow.first()
        for ((pkg, cfg) in savedApps) {
            val targetVol = AudioControlService.normalizeVolume(
                cfg.volumeFor(category, settings.perOutputCategoryEnabled, btName)
            )
            try {
                svc.setAppVolume(pkg, targetVol)
            } catch (_: Throwable) {
            }
            if (cfg.multiSoundEnabled) {
                try {
                    svc.setMultiSoundEnabled(pkg, true)
                } catch (_: Throwable) {
                }
            }
            cfg.outputRoute?.let { route ->
                try {
                    svc.setAppOutputDevice(pkg, route.deviceId, route.deviceType, route.deviceAddress, route.deviceName)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun refreshFromRemote() {
        val svc = remoteService ?: return
        try {
            val active = svc.activeAudioApps ?: emptyList()
            _activeApps.value = active
            active.firstOrNull { it.playerState == 2 }?.let {
                _lastSpotlightPackage.value = it.packageName
            }
            val devices = svc.availableOutputDevices ?: queryLocalOutputDevices()
            _outputDevices.value = devices
            _currentOutputCategory.value = OutputCategory.fromCode(svc.currentOutputCategory)
            _activeBluetoothDeviceName.value = detectActiveBluetoothDeviceName(devices)
            _masterMaxVolume.value = svc.masterMediaMaxVolume.coerceAtLeast(1)
            _masterVolume.value = svc.masterMediaVolume
            _callMaxVolume.value = svc.callMaxVolume.coerceAtLeast(1)
            _callVolume.value = svc.callVolume
            _isInCall.value = isCallMode(localAudioManager.mode)
        } catch (t: Throwable) {
            CrashReporter.recordNonFatal(appContext, t, TAG)
        }
    }

    private fun refreshLocalAndDevices() {
        _masterMaxVolume.value = localAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        _masterVolume.value = localAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        refreshCallVolumeLocal()
        _isInCall.value = isCallMode(localAudioManager.mode)
        if (remoteService == null) {
            val devices = queryLocalOutputDevices()
            _outputDevices.value = devices
            _currentOutputCategory.value = detectLocalOutputCategory()
            _activeBluetoothDeviceName.value = detectActiveBluetoothDeviceName(devices)
        }
    }

    private fun refreshCallVolumeLocal() {
        _callMaxVolume.value = localAudioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL).coerceAtLeast(1)
        _callVolume.value = localAudioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
    }

    fun setAppVolume(packageName: String, volume: Float) {
        val normalized = AudioControlService.normalizeVolume(volume)
        scope.launch {
            try {
                remoteService?.setAppVolume(packageName, normalized)
            } catch (_: Throwable) {
            }
            val settings = repository.getSettingsOnce()
            val category = _currentOutputCategory.value
            val btName = _activeBluetoothDeviceName.value
            repository.setAppVolume(packageName, normalized, category, settings.perOutputCategoryEnabled, btName)
            refreshFromRemote()
        }
    }

    fun resetAppVolume(packageName: String) {
        scope.launch {
            repository.resetAppVolume(packageName)
            try {
                remoteService?.resetAppVolume(packageName)
            } catch (_: Throwable) {
            }
            refreshFromRemote()
        }
    }

    fun removeSavedApp(packageName: String) {
        scope.launch {
            try {
                remoteService?.resetAppVolume(packageName)
            } catch (_: Throwable) {
            }
            repository.removeSavedApp(packageName)
            refreshFromRemote()
        }
    }

    fun setMultiSoundEnabled(packageName: String, enabled: Boolean) {
        scope.launch {
            repository.setMultiSoundEnabled(packageName, enabled)
            try {
                remoteService?.setMultiSoundEnabled(packageName, enabled)
            } catch (_: Throwable) {
            }
            refreshFromRemote()
        }
    }

    fun setAppOutputRoute(packageName: String, device: OutputAudioDevice?) {
        scope.launch {
            if (device == null) {
                repository.setAppOutputRoute(packageName, null)
                try {
                    remoteService?.clearAppOutputDevice(packageName)
                } catch (_: Throwable) {
                }
            } else {
                val savedRoute = SavedOutputRoute(
                    deviceId = device.id,
                    deviceType = device.type,
                    deviceAddress = device.address,
                    deviceName = device.productName
                )
                repository.setAppOutputRoute(packageName, savedRoute)
                try {
                    remoteService?.setAppOutputDevice(
                        packageName,
                        device.id,
                        device.type,
                        device.address,
                        device.productName
                    )
                } catch (_: Throwable) {
                }
            }
            refreshFromRemote()
        }
    }

    fun setMasterVolume(index: Int) {
        val max = _masterMaxVolume.value
        val clamped = index.coerceIn(0, max)
        _masterVolume.value = clamped
        scope.launch {
            try {
                val svc = remoteService
                if (svc != null) {
                    svc.setMasterMediaVolume(clamped)
                } else {
                    localAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
                }
            } catch (_: Throwable) {
                localAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
            }
        }
    }

    fun adjustMasterVolumeBy(delta: Int) {
        val current = localAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        setMasterVolume(current + delta)
    }

    fun setCallVolume(index: Int) {
        val max = _callMaxVolume.value.coerceAtLeast(1)
        val clamped = index.coerceIn(0, max)
        _callVolume.value = clamped
        scope.launch {
            try {
                val svc = remoteService
                if (svc != null) {
                    svc.setCallVolume(clamped)
                } else {
                    localAudioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, clamped, 0)
                }
            } catch (_: Throwable) {
                localAudioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, clamped, 0)
            }
        }
    }

    fun setDefaultCallBluetoothDevice(device: OutputAudioDevice?) {
        scope.launch {
            if (device == null) {
                repository.updateSettings { it.copy(defaultCallBluetoothDevice = null) }
                try {
                    remoteService?.clearDefaultCallBluetoothDevice()
                } catch (_: Throwable) {
                    try {
                        localAudioManager.clearCommunicationDevice()
                    } catch (_: Throwable) {
                    }
                }
            } else {
                val savedRoute = SavedOutputRoute(
                    deviceId = device.id,
                    deviceType = device.type,
                    deviceAddress = device.address,
                    deviceName = device.productName
                )
                repository.updateSettings { it.copy(defaultCallBluetoothDevice = savedRoute) }
                try {
                    remoteService?.setDefaultCallBluetoothDevice(
                        device.id,
                        device.type,
                        device.address,
                        device.productName
                    )
                } catch (_: Throwable) {
                }
            }
            refreshFromRemote()
        }
    }

    suspend fun applySoundProfile(profile: SoundProfile) {
        val settings = repository.getSettingsOnce()
        val category = _currentOutputCategory.value
        val btName = _activeBluetoothDeviceName.value

        val max = localAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetIdx = ((profile.masterVolumePercent.coerceIn(0, 100) / 100f) * max).toInt()
        try {
            remoteService?.setMasterMediaVolume(targetIdx)
                ?: localAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
        } catch (_: Throwable) {
            localAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
        }
        _masterVolume.value = targetIdx

        for ((pkg, vol) in profile.appVolumes) {
            val normalized = AudioControlService.normalizeVolume(vol)
            repository.setAppVolume(pkg, normalized, category, settings.perOutputCategoryEnabled, btName)
            try {
                remoteService?.setAppVolume(pkg, normalized)
            } catch (_: Throwable) {
            }
        }
        refreshFromRemote()
    }

    fun isCallOrRingActive(): Boolean {
        return try {
            when (localAudioManager.mode) {
                AudioManager.MODE_IN_CALL,
                AudioManager.MODE_IN_COMMUNICATION,
                AudioManager.MODE_RINGTONE,
                AudioManager.MODE_CALL_SCREENING -> true
                else -> false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isCallMode(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION

    private fun detectActiveBluetoothDeviceName(devices: List<OutputAudioDevice>): String? {
        return devices.firstOrNull {
            it.category == OutputAudioDevice.CATEGORY_BLUETOOTH && it.productName.isNotBlank()
        }?.productName
    }

    suspend fun applyAutomationRule(rule: VolumeAutomationRule) {
        val settings = repository.getSettingsOnce()
        val category = _currentOutputCategory.value
        val btName = _activeBluetoothDeviceName.value

        rule.masterVolumePercent?.let { pct ->
            val max = localAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val targetIdx = ((pct.coerceIn(0, 100) / 100f) * max).toInt()
            try {
                remoteService?.setMasterMediaVolume(targetIdx)
                    ?: localAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
            } catch (_: Throwable) {
                localAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
            }
            _masterVolume.value = targetIdx
        }

        for ((pkg, vol) in rule.appVolumes) {
            val normalized = AudioControlService.normalizeVolume(vol)
            repository.setAppVolume(pkg, normalized, category, settings.perOutputCategoryEnabled, btName)
            try {
                remoteService?.setAppVolume(pkg, normalized)
            } catch (_: Throwable) {
            }
        }

        repository.markRuleTriggered(rule.id, System.currentTimeMillis())
        refreshFromRemote()
    }

    fun isConnected(): Boolean = _status.value == ShizukuStatus.CONNECTED && remoteService != null

    private fun isShizukuManagerInstalled(): Boolean {
        return try {
            appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun queryLocalOutputDevices(): List<OutputAudioDevice> {
        val raw = localAudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val seen = HashSet<String>()
        val list = ArrayList<OutputAudioDevice>()
        for (info in raw) {
            val cat = when (info.type) {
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
            } ?: continue
            val name = when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Speaker"
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> info.productName?.toString()?.ifBlank { "Wired Headphones" } ?: "Wired Headphones"
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET -> info.productName?.toString()?.ifBlank { "USB Audio Device" } ?: "USB Audio Device"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> info.productName?.toString()?.ifBlank { "Bluetooth Audio" } ?: "Bluetooth Audio"
                else -> info.productName?.toString()?.ifBlank { "Audio Output" } ?: "Audio Output"
            }
            val addr = info.address
            val key = "${info.type}|$addr|$name"
            if (seen.add(key)) {
                list.add(OutputAudioDevice(info.id, info.type, name, addr, cat))
            }
        }
        return list.sortedWith(compareBy<OutputAudioDevice> { it.category }.thenBy { it.productName })
    }

    private fun detectLocalOutputCategory(): OutputCategory {
        val raw = localAudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (raw.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    it.type == AudioDeviceInfo.TYPE_HEARING_AID
            }
        ) {
            return OutputCategory.BLUETOOTH
        }
        if (raw.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_HDMI
            }
        ) {
            return OutputCategory.WIRED_USB
        }
        return OutputCategory.SPEAKER
    }

    companion object {
        private const val TAG = "ShizukuAudioManager"
        private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 1001

        @Volatile
        private var instance: ShizukuAudioManager? = null

        fun getInstance(context: Context): ShizukuAudioManager {
            return instance ?: synchronized(this) {
                instance ?: ShizukuAudioManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
