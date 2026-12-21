package com.example.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.ActiveAudioApp
import com.example.audio.OutputAudioDevice
import com.example.automation.LocationMatchResult
import com.example.automation.LocationRuleEvaluator
import com.example.automation.NotificationHelper
import com.example.automation.RuleScheduler
import com.example.data.AppSettings
import com.example.data.OutputCategory
import com.example.data.PanelSide
import com.example.data.RuleTriggerType
import com.example.data.SavedAppConfig
import com.example.data.SoundPreferencesRepository
import com.example.data.SoundProfile
import com.example.data.ThemeMode
import com.example.data.VolumeAutomationRule
import com.example.diagnostics.CrashReporter
import com.example.service.VolumeOverlayService
import com.example.shizuku.ShizukuAudioManager
import com.example.shizuku.ShizukuStatus
import com.example.ui.components.AppCatalogCache
import com.example.ui.components.InstalledAppMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

data class AppMixerItemUi(
    val packageName: String,
    val appName: String,
    val isPlaying: Boolean,
    val isActiveSession: Boolean,
    val currentVolume: Float,
    val supportsVolumeControl: Boolean,
    val multiSoundEnabled: Boolean,
    val routedDeviceId: Int,
    val routedDeviceName: String,
    val savedConfig: SavedAppConfig?
)

data class SoundCraftUiState(
    val shizukuStatus: ShizukuStatus = ShizukuStatus.STOPPED,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val notificationsGranted: Boolean = false,
    val locationGranted: Boolean = false,
    val currentCategory: OutputCategory = OutputCategory.SPEAKER,
    val activeBluetoothDeviceName: String? = null,
    val masterVolume: Int = 7,
    val masterMaxVolume: Int = 15,
    val callVolume: Int = 5,
    val callMaxVolume: Int = 7,
    val isInCall: Boolean = false,
    val mixerItems: List<AppMixerItemUi> = emptyList(),
    val outputDevices: List<OutputAudioDevice> = emptyList(),
    val installedApps: List<InstalledAppMeta> = emptyList(),
    val rules: List<VolumeAutomationRule> = emptyList(),
    val profiles: List<SoundProfile> = emptyList(),
    val activeProfileId: String? = null,
    val locationMatch: LocationMatchResult = LocationMatchResult(null, null, emptyMap(), emptyList()),
    val settings: AppSettings = AppSettings(),
    val crashlyticsConfigured: Boolean = false,
    val backupMessage: String? = null
)

class SoundCraftViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val repository = SoundPreferencesRepository.getInstance(context)
    private val shizukuAudioManager = ShizukuAudioManager.getInstance(context)

    private val _installedApps = MutableStateFlow<List<InstalledAppMeta>>(emptyList())
    private val _permissionsVersion = MutableStateFlow(0)
    private val _locationMatch = MutableStateFlow(LocationMatchResult(null, null, emptyMap(), emptyList()))
    private val _activeProfileId = MutableStateFlow<String?>(null)
    private val _backupMessage = MutableStateFlow<String?>(null)

    private val audioTelemetryFlow = combine(
        shizukuAudioManager.status,
        shizukuAudioManager.activeApps,
        shizukuAudioManager.outputDevices,
        shizukuAudioManager.currentOutputCategory,
        shizukuAudioManager.activeBluetoothDeviceName
    ) { status, activeApps, devices, category, btName ->
        AudioTelemetry(status, activeApps, devices, category, btName)
    }

    private val volumeTelemetryFlow = combine(
        shizukuAudioManager.masterVolume,
        shizukuAudioManager.masterMaxVolume,
        shizukuAudioManager.callVolume,
        shizukuAudioManager.callMaxVolume,
        shizukuAudioManager.isInCall
    ) { masterVol, masterMax, callVol, callMax, inCall ->
        VolumeTelemetry(masterVol, masterMax, callVol, callMax, inCall)
    }

    private val metaUiFlow = combine(
        _installedApps,
        _permissionsVersion,
        _locationMatch,
        _activeProfileId,
        _backupMessage
    ) { installed, _, locMatch, activeProfileId, backupMsg ->
        MetaUi(installed, locMatch, activeProfileId, backupMsg)
    }

    val uiState: StateFlow<SoundCraftUiState> = combine(
        audioTelemetryFlow,
        volumeTelemetryFlow,
        repository.savedAppsFlow,
        repository.automationRulesFlow,
        repository.soundProfilesFlow,
        repository.settingsFlow,
        metaUiFlow
    ) { values ->
        val audio = values[0] as AudioTelemetry
        val volumes = values[1] as VolumeTelemetry
        @Suppress("UNCHECKED_CAST")
        val savedMap = values[2] as Map<String, SavedAppConfig>
        @Suppress("UNCHECKED_CAST")
        val rules = values[3] as List<VolumeAutomationRule>
        @Suppress("UNCHECKED_CAST")
        val profiles = values[4] as List<SoundProfile>
        val settings = values[5] as AppSettings
        val meta = values[6] as MetaUi

        val items = mergeMixerItems(
            audio.activeApps,
            savedMap,
            audio.category,
            settings.perOutputCategoryEnabled,
            audio.activeBluetoothDeviceName
        )

        SoundCraftUiState(
            shizukuStatus = audio.status,
            overlayGranted = Settings.canDrawOverlays(context),
            accessibilityEnabled = isAccessibilityServiceEnabled(),
            notificationsGranted = NotificationHelper.canPostNotifications(context),
            locationGranted = LocationRuleEvaluator.hasCoarseLocationPermission(context),
            currentCategory = audio.category,
            activeBluetoothDeviceName = audio.activeBluetoothDeviceName,
            masterVolume = volumes.masterVol,
            masterMaxVolume = volumes.masterMax,
            callVolume = volumes.callVol,
            callMaxVolume = volumes.callMax,
            isInCall = volumes.inCall,
            mixerItems = items,
            outputDevices = audio.devices,
            installedApps = meta.installed,
            rules = rules,
            profiles = profiles,
            activeProfileId = meta.activeProfileId,
            locationMatch = meta.locationMatch,
            settings = settings,
            crashlyticsConfigured = CrashReporter.isFirebaseConfigured(context),
            backupMessage = meta.backupMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SoundCraftUiState()
    )

    private data class AudioTelemetry(
        val status: ShizukuStatus,
        val activeApps: List<ActiveAudioApp>,
        val devices: List<OutputAudioDevice>,
        val category: OutputCategory,
        val activeBluetoothDeviceName: String?
    )

    private data class VolumeTelemetry(
        val masterVol: Int,
        val masterMax: Int,
        val callVol: Int,
        val callMax: Int,
        val inCall: Boolean
    )

    private data class MetaUi(
        val installed: List<InstalledAppMeta>,
        val locationMatch: LocationMatchResult,
        val activeProfileId: String?,
        val backupMessage: String?
    )

    init {
        shizukuAudioManager.initialize()
        loadInstalledApps()
        viewModelScope.launch(Dispatchers.IO) {
            val initialSettings = repository.getSettingsOnce()
            CrashReporter.initialize(context, initialSettings.crashlyticsEnabled)
            CrashReporter.setCustomKey(context, "theme_mode", initialSettings.themeMode.name)
            RuleScheduler.rescheduleAll(context)
            evaluateLocationRulesIfEnabled()
        }
    }

    fun refreshAll() {
        shizukuAudioManager.refreshState()
        _permissionsVersion.value += 1
        loadInstalledApps()
        evaluateLocationRulesIfEnabled()
    }

    fun requestShizukuPermission() {
        shizukuAudioManager.requestPermission()
    }

    fun openShizukuApp() {
        shizukuAudioManager.openShizukuApp()
    }

    fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        if (VolumeOverlayService.isServiceConnectedState.value || VolumeOverlayService.isRunning()) {
            return true
        }
        val expected = ComponentName(context, VolumeOverlayService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun openAppNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun setAppVolume(packageName: String, volume: Float) {
        _activeProfileId.value = null
        shizukuAudioManager.setAppVolume(packageName, volume)
    }

    fun resetAppVolume(packageName: String) {
        _activeProfileId.value = null
        shizukuAudioManager.resetAppVolume(packageName)
    }

    fun removeSavedApp(packageName: String) {
        shizukuAudioManager.removeSavedApp(packageName)
    }

    fun addAppToMixer(packageName: String, initialVolume: Float = 0.8f) {
        viewModelScope.launch {
            repository.addSavedApp(packageName, initialVolume)
            if (shizukuAudioManager.isConnected()) {
                shizukuAudioManager.setAppVolume(packageName, initialVolume)
            }
        }
    }

    fun setMultiSoundEnabled(packageName: String, enabled: Boolean) {
        shizukuAudioManager.setMultiSoundEnabled(packageName, enabled)
    }

    fun setAppOutputDevice(packageName: String, device: OutputAudioDevice?) {
        shizukuAudioManager.setAppOutputRoute(packageName, device)
    }

    fun setDefaultCallBluetoothDevice(device: OutputAudioDevice?) {
        shizukuAudioManager.setDefaultCallBluetoothDevice(device)
    }

    fun setMasterVolume(index: Int) {
        _activeProfileId.value = null
        shizukuAudioManager.setMasterVolume(index)
    }

    fun setCallVolume(index: Int) {
        shizukuAudioManager.setCallVolume(index)
    }

    fun applyProfile(profile: SoundProfile) {
        _activeProfileId.value = profile.id
        viewModelScope.launch {
            shizukuAudioManager.applySoundProfile(profile)
        }
    }

    fun saveCurrentMixAsProfile(name: String) {
        val cleanName = name.trim().ifBlank { "Custom Profile" }
        val snapshot = uiState.value
        val max = snapshot.masterMaxVolume.coerceAtLeast(1)
        val masterPct = ((snapshot.masterVolume.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val appVols = LinkedHashMap<String, Float>()
        snapshot.mixerItems.forEach { item ->
            appVols[item.packageName] = item.currentVolume.coerceIn(0f, 1f)
        }
        val profile = SoundProfile(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            masterVolumePercent = masterPct,
            appVolumes = appVols,
            isBuiltIn = false
        )
        viewModelScope.launch {
            repository.upsertProfile(profile)
            _activeProfileId.value = profile.id
        }
    }

    fun deleteProfile(profileId: String) {
        if (_activeProfileId.value == profileId) {
            _activeProfileId.value = null
        }
        viewModelScope.launch {
            repository.deleteProfile(profileId)
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resultMessage = try {
                val json = repository.exportAllAsJson()
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open destination file.")
                "Backup exported successfully."
            } catch (t: Throwable) {
                "Export failed: ${t.message ?: "unknown error"}"
            }
            _backupMessage.value = resultMessage
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resultMessage = try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                } ?: error("Unable to read selected file.")
                val res = repository.importAllFromJson(raw)
                if (res.success) {
                    withContext(Dispatchers.Main) {
                        RuleScheduler.rescheduleAll(context)
                        shizukuAudioManager.syncSavedConfigs()
                    }
                    "Restored ${res.savedAppsCount} apps, ${res.rulesCount} rules, and ${res.profilesCount} profiles."
                } else {
                    "Import failed: ${res.errorMessage}"
                }
            } catch (t: Throwable) {
                "Import failed: ${t.message ?: "unknown error"}"
            }
            _backupMessage.value = resultMessage
        }
    }

    fun clearBackupMessage() {
        _backupMessage.value = null
    }

    fun saveRule(rule: VolumeAutomationRule) {
        viewModelScope.launch {
            val normalized = if (rule.id.isBlank()) rule.copy(id = UUID.randomUUID().toString()) else rule
            repository.upsertRule(normalized)
            if (normalized.triggerType == RuleTriggerType.TIME) {
                RuleScheduler.scheduleTimeRule(context, normalized)
            } else {
                evaluateLocationRulesIfEnabled(forceApply = false)
            }
        }
    }

    fun toggleRule(rule: VolumeAutomationRule, enabled: Boolean) {
        viewModelScope.launch {
            repository.setRuleEnabled(rule.id, enabled)
            val updated = rule.copy(enabled = enabled)
            if (updated.triggerType == RuleTriggerType.TIME) {
                RuleScheduler.scheduleTimeRule(context, updated)
            } else {
                evaluateLocationRulesIfEnabled(forceApply = false)
            }
        }
    }

    fun deleteRule(ruleId: String) {
        viewModelScope.launch {
            RuleScheduler.cancelRule(context, ruleId)
            repository.deleteRule(ruleId)
        }
    }

    fun runRuleNow(rule: VolumeAutomationRule) {
        viewModelScope.launch {
            shizukuAudioManager.applyAutomationRule(rule)
        }
    }

    fun evaluateLocationRulesIfEnabled(forceApply: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val rules = repository.getRulesOnce()
            val settings = repository.getSettingsOnce()
            val result = LocationRuleEvaluator.evaluateLocationRules(context, rules)
            _locationMatch.value = result
            if ((settings.locationAutoCheckEnabled || forceApply) && result.matchedRules.isNotEmpty()) {
                val now = System.currentTimeMillis()
                for (rule in result.matchedRules) {
                    val cooldownPassed = now - rule.lastTriggeredAt > 10 * 60 * 1_000L
                    if (forceApply || cooldownPassed) {
                        shizukuAudioManager.applyAutomationRule(rule)
                    }
                }
            }
        }
    }

    fun getCurrentCoordinates(): Pair<Double, Double>? {
        val result = LocationRuleEvaluator.evaluateLocationRules(context, emptyList())
        val lat = result.currentLat
        val lon = result.currentLon
        return if (lat != null && lon != null) Pair(lat, lon) else null
    }

    fun setPanelSide(side: PanelSide) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(panelSide = side) }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        CrashReporter.setCustomKey(context, "theme_mode", mode.name)
        viewModelScope.launch {
            repository.updateSettings { it.copy(themeMode = mode) }
        }
    }

    fun setCrashlyticsEnabled(enabled: Boolean) {
        CrashReporter.setCollectionEnabled(context, enabled)
        viewModelScope.launch {
            repository.updateSettings { it.copy(crashlyticsEnabled = enabled) }
        }
    }

    fun setPerOutputCategoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(perOutputCategoryEnabled = enabled) }
            shizukuAudioManager.syncSavedConfigs()
        }
    }

    fun setInAppVolumeIntercept(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(inAppVolumeIntercept = enabled) }
        }
    }

    fun setRebootReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(rebootReminderEnabled = enabled) }
        }
    }

    fun setLocationAutoCheckEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(locationAutoCheckEnabled = enabled) }
        }
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(dynamicColorEnabled = enabled) }
        }
    }

    private fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = AppCatalogCache.queryLauncherApps(context)
        }
    }

    private fun mergeMixerItems(
        activeApps: List<ActiveAudioApp>,
        savedMap: Map<String, SavedAppConfig>,
        category: OutputCategory,
        perCategoryEnabled: Boolean,
        activeBluetoothDeviceName: String?
    ): List<AppMixerItemUi> {
        val byPackage = LinkedHashMap<String, AppMixerItemUi>()

        for (active in activeApps) {
            val saved = savedMap[active.packageName]
            val vol = saved?.volumeFor(category, perCategoryEnabled, activeBluetoothDeviceName) ?: active.volumeMultiplier
            val routedName = active.routedDeviceName.ifBlank { saved?.outputRoute?.deviceName.orEmpty() }
            val routedId = if (active.routedDeviceId != -1) active.routedDeviceId else saved?.outputRoute?.deviceId ?: -1
            byPackage[active.packageName] = AppMixerItemUi(
                packageName = active.packageName,
                appName = AppCatalogCache.getAppLabel(context, active.packageName),
                isPlaying = active.playerState == 2,
                isActiveSession = true,
                currentVolume = vol,
                supportsVolumeControl = active.supportsVolumeControl,
                multiSoundEnabled = active.multiSoundEnabled || (saved?.multiSoundEnabled == true),
                routedDeviceId = routedId,
                routedDeviceName = routedName,
                savedConfig = saved
            )
        }

        for ((pkg, saved) in savedMap) {
            if (!byPackage.containsKey(pkg)) {
                byPackage[pkg] = AppMixerItemUi(
                    packageName = pkg,
                    appName = AppCatalogCache.getAppLabel(context, pkg),
                    isPlaying = false,
                    isActiveSession = false,
                    currentVolume = saved.volumeFor(category, perCategoryEnabled, activeBluetoothDeviceName),
                    supportsVolumeControl = true,
                    multiSoundEnabled = saved.multiSoundEnabled,
                    routedDeviceId = saved.outputRoute?.deviceId ?: -1,
                    routedDeviceName = saved.outputRoute?.deviceName.orEmpty(),
                    savedConfig = saved
                )
            }
        }

        return byPackage.values.sortedWith(
            compareByDescending<AppMixerItemUi> { it.isPlaying }
                .thenByDescending { it.isActiveSession }
                .thenBy { it.appName.lowercase() }
        )
    }
}
