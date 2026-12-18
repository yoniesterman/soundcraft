package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.soundDataStore: DataStore<Preferences> by preferencesDataStore(name = "soundcraft_prefs")

class SoundPreferencesRepository private constructor(private val context: Context) {

    private val dataStore = context.applicationContext.soundDataStore

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            panelSide = if (prefs[KEY_PANEL_SIDE] == PanelSide.LEFT.name) PanelSide.LEFT else PanelSide.RIGHT,
            themeMode = parseThemeMode(prefs[KEY_THEME_MODE]),
            perOutputCategoryEnabled = prefs[KEY_PER_OUTPUT_CATEGORY] ?: true,
            inAppVolumeIntercept = prefs[KEY_IN_APP_VOLUME_INTERCEPT] ?: true,
            rebootReminderEnabled = prefs[KEY_REBOOT_REMINDER] ?: true,
            locationAutoCheckEnabled = prefs[KEY_LOCATION_AUTO_CHECK] ?: true,
            dynamicColorEnabled = prefs[KEY_DYNAMIC_COLOR] ?: false,
            crashlyticsEnabled = prefs[KEY_CRASHLYTICS_ENABLED] ?: true
        )
    }

    val savedAppsFlow: Flow<Map<String, SavedAppConfig>> = dataStore.data.map { prefs ->
        parseSavedApps(prefs)
    }

    val automationRulesFlow: Flow<List<VolumeAutomationRule>> = dataStore.data.map { prefs ->
        parseRules(prefs[KEY_AUTOMATION_RULES_JSON])
    }

    suspend fun getSettingsOnce(): AppSettings = settingsFlow.first()

    suspend fun getSavedAppOnce(packageName: String): SavedAppConfig? {
        val all = savedAppsFlow.first()
        return all[packageName]
    }

    suspend fun getRulesOnce(): List<VolumeAutomationRule> = automationRulesFlow.first()

    suspend fun setAppVolume(
        packageName: String,
        volume: Float,
        category: OutputCategory,
        perCategoryEnabled: Boolean
    ) {
        val clamped = volume.coerceIn(0.0f, 1.0f)
        dataStore.edit { prefs ->
            val currentSet = prefs[KEY_SAVED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            currentSet.add(packageName)
            prefs[KEY_SAVED_PACKAGES] = currentSet

            prefs[volKeyDefault(packageName)] = clamped
            if (perCategoryEnabled) {
                prefs[volKeyCategory(packageName, category)] = clamped
            } else {
                prefs[volKeyCategory(packageName, OutputCategory.SPEAKER)] = clamped
                prefs[volKeyCategory(packageName, OutputCategory.BLUETOOTH)] = clamped
                prefs[volKeyCategory(packageName, OutputCategory.WIRED_USB)] = clamped
            }
        }
    }

    suspend fun addSavedApp(packageName: String, initialVolume: Float = 1.0f) {
        val clamped = initialVolume.coerceIn(0.0f, 1.0f)
        dataStore.edit { prefs ->
            val currentSet = prefs[KEY_SAVED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            val isNew = currentSet.add(packageName)
            prefs[KEY_SAVED_PACKAGES] = currentSet
            if (isNew || !prefs.contains(volKeyDefault(packageName))) {
                prefs[volKeyDefault(packageName)] = clamped
                prefs[volKeyCategory(packageName, OutputCategory.SPEAKER)] = clamped
                prefs[volKeyCategory(packageName, OutputCategory.BLUETOOTH)] = clamped
                prefs[volKeyCategory(packageName, OutputCategory.WIRED_USB)] = clamped
            }
        }
    }

    suspend fun resetAppVolume(packageName: String) {
        dataStore.edit { prefs ->
            prefs[volKeyDefault(packageName)] = 1.0f
            prefs[volKeyCategory(packageName, OutputCategory.SPEAKER)] = 1.0f
            prefs[volKeyCategory(packageName, OutputCategory.BLUETOOTH)] = 1.0f
            prefs[volKeyCategory(packageName, OutputCategory.WIRED_USB)] = 1.0f
        }
    }

    suspend fun removeSavedApp(packageName: String) {
        dataStore.edit { prefs ->
            val currentSet = prefs[KEY_SAVED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            currentSet.remove(packageName)
            prefs[KEY_SAVED_PACKAGES] = currentSet
            prefs.remove(volKeyDefault(packageName))
            prefs.remove(volKeyCategory(packageName, OutputCategory.SPEAKER))
            prefs.remove(volKeyCategory(packageName, OutputCategory.BLUETOOTH))
            prefs.remove(volKeyCategory(packageName, OutputCategory.WIRED_USB))
            prefs.remove(multiSoundKey(packageName))
            prefs.remove(routeKey(packageName))
        }
    }

    suspend fun setMultiSoundEnabled(packageName: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val currentSet = prefs[KEY_SAVED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            currentSet.add(packageName)
            prefs[KEY_SAVED_PACKAGES] = currentSet
            prefs[multiSoundKey(packageName)] = enabled
        }
    }

    suspend fun setAppOutputRoute(packageName: String, route: SavedOutputRoute?) {
        dataStore.edit { prefs ->
            val currentSet = prefs[KEY_SAVED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            currentSet.add(packageName)
            prefs[KEY_SAVED_PACKAGES] = currentSet
            if (route == null) {
                prefs.remove(routeKey(packageName))
            } else {
                val json = JSONObject().apply {
                    put("deviceId", route.deviceId)
                    put("deviceType", route.deviceType)
                    put("deviceAddress", route.deviceAddress)
                    put("deviceName", route.deviceName)
                }
                prefs[routeKey(packageName)] = json.toString()
            }
        }
    }

    suspend fun upsertRule(rule: VolumeAutomationRule) {
        dataStore.edit { prefs ->
            val existing = parseRules(prefs[KEY_AUTOMATION_RULES_JSON]).toMutableList()
            val idx = existing.indexOfFirst { it.id == rule.id }
            if (idx >= 0) {
                existing[idx] = rule
            } else {
                existing.add(0, rule)
            }
            prefs[KEY_AUTOMATION_RULES_JSON] = serializeRules(existing)
        }
    }

    suspend fun deleteRule(ruleId: String) {
        dataStore.edit { prefs ->
            val filtered = parseRules(prefs[KEY_AUTOMATION_RULES_JSON]).filterNot { it.id == ruleId }
            prefs[KEY_AUTOMATION_RULES_JSON] = serializeRules(filtered)
        }
    }

    suspend fun setRuleEnabled(ruleId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val updated = parseRules(prefs[KEY_AUTOMATION_RULES_JSON]).map { rule ->
                if (rule.id == ruleId) rule.copy(enabled = enabled) else rule
            }
            prefs[KEY_AUTOMATION_RULES_JSON] = serializeRules(updated)
        }
    }

    suspend fun markRuleTriggered(ruleId: String, timestamp: Long) {
        dataStore.edit { prefs ->
            val updated = parseRules(prefs[KEY_AUTOMATION_RULES_JSON]).map { rule ->
                if (rule.id == ruleId) rule.copy(lastTriggeredAt = timestamp) else rule
            }
            prefs[KEY_AUTOMATION_RULES_JSON] = serializeRules(updated)
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val current = AppSettings(
                panelSide = if (prefs[KEY_PANEL_SIDE] == PanelSide.LEFT.name) PanelSide.LEFT else PanelSide.RIGHT,
                themeMode = parseThemeMode(prefs[KEY_THEME_MODE]),
                perOutputCategoryEnabled = prefs[KEY_PER_OUTPUT_CATEGORY] ?: true,
                inAppVolumeIntercept = prefs[KEY_IN_APP_VOLUME_INTERCEPT] ?: true,
                rebootReminderEnabled = prefs[KEY_REBOOT_REMINDER] ?: true,
                locationAutoCheckEnabled = prefs[KEY_LOCATION_AUTO_CHECK] ?: true,
                dynamicColorEnabled = prefs[KEY_DYNAMIC_COLOR] ?: false,
                crashlyticsEnabled = prefs[KEY_CRASHLYTICS_ENABLED] ?: true
            )
            val next = transform(current)
            prefs[KEY_PANEL_SIDE] = next.panelSide.name
            prefs[KEY_THEME_MODE] = next.themeMode.name
            prefs[KEY_PER_OUTPUT_CATEGORY] = next.perOutputCategoryEnabled
            prefs[KEY_IN_APP_VOLUME_INTERCEPT] = next.inAppVolumeIntercept
            prefs[KEY_REBOOT_REMINDER] = next.rebootReminderEnabled
            prefs[KEY_LOCATION_AUTO_CHECK] = next.locationAutoCheckEnabled
            prefs[KEY_DYNAMIC_COLOR] = next.dynamicColorEnabled
            prefs[KEY_CRASHLYTICS_ENABLED] = next.crashlyticsEnabled
        }
    }

    private fun parseSavedApps(prefs: Preferences): Map<String, SavedAppConfig> {
        val packages = prefs[KEY_SAVED_PACKAGES] ?: emptySet()
        val result = LinkedHashMap<String, SavedAppConfig>()
        for (pkg in packages) {
            val defaultVol = prefs[volKeyDefault(pkg)] ?: 1.0f
            val speakerVol = prefs[volKeyCategory(pkg, OutputCategory.SPEAKER)] ?: defaultVol
            val btVol = prefs[volKeyCategory(pkg, OutputCategory.BLUETOOTH)] ?: defaultVol
            val wiredVol = prefs[volKeyCategory(pkg, OutputCategory.WIRED_USB)] ?: defaultVol
            val multiSound = prefs[multiSoundKey(pkg)] ?: false
            val route = parseRoute(prefs[routeKey(pkg)])
            result[pkg] = SavedAppConfig(
                packageName = pkg,
                defaultVolume = defaultVol,
                speakerVolume = speakerVol,
                bluetoothVolume = btVol,
                wiredVolume = wiredVol,
                multiSoundEnabled = multiSound,
                outputRoute = route
            )
        }
        return result
    }

    private fun parseRoute(raw: String?): SavedOutputRoute? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            SavedOutputRoute(
                deviceId = obj.optInt("deviceId", -1),
                deviceType = obj.optInt("deviceType", 0),
                deviceAddress = obj.optString("deviceAddress", ""),
                deviceName = obj.optString("deviceName", "")
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseRules(raw: String?): List<VolumeAutomationRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val list = ArrayList<VolumeAutomationRule>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val daysArray = obj.optJSONArray("daysOfWeek")
                val days = HashSet<Int>()
                if (daysArray != null) {
                    for (j in 0 until daysArray.length()) {
                        days.add(daysArray.getInt(j))
                    }
                }
                val appVolObj = obj.optJSONObject("appVolumes")
                val appVolMap = LinkedHashMap<String, Float>()
                if (appVolObj != null) {
                    val keys = appVolObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        appVolMap[k] = appVolObj.optDouble(k, 1.0).toFloat().coerceIn(0f, 1f)
                    }
                }
                val triggerStr = obj.optString("triggerType", RuleTriggerType.TIME.name)
                val trigger = if (triggerStr == RuleTriggerType.LOCATION.name) {
                    RuleTriggerType.LOCATION
                } else {
                    RuleTriggerType.TIME
                }
                val masterVol = if (obj.has("masterVolumePercent") && !obj.isNull("masterVolumePercent")) {
                    obj.getInt("masterVolumePercent")
                } else {
                    null
                }
                list.add(
                    VolumeAutomationRule(
                        id = obj.getString("id"),
                        name = obj.optString("name", "Schedule"),
                        enabled = obj.optBoolean("enabled", true),
                        triggerType = trigger,
                        hour = obj.optInt("hour", 9),
                        minute = obj.optInt("minute", 0),
                        daysOfWeek = days,
                        latitude = obj.optDouble("latitude", 37.4220),
                        longitude = obj.optDouble("longitude", -122.0841),
                        radiusMeters = obj.optInt("radiusMeters", 200),
                        locationLabel = obj.optString("locationLabel", "Location"),
                        masterVolumePercent = masterVol,
                        appVolumes = appVolMap,
                        lastTriggeredAt = obj.optLong("lastTriggeredAt", 0L)
                    )
                )
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun serializeRules(rules: List<VolumeAutomationRule>): String {
        val array = JSONArray()
        for (rule in rules) {
            val obj = JSONObject().apply {
                put("id", rule.id)
                put("name", rule.name)
                put("enabled", rule.enabled)
                put("triggerType", rule.triggerType.name)
                put("hour", rule.hour)
                put("minute", rule.minute)
                put("daysOfWeek", JSONArray(rule.daysOfWeek.toList()))
                put("latitude", rule.latitude)
                put("longitude", rule.longitude)
                put("radiusMeters", rule.radiusMeters)
                put("locationLabel", rule.locationLabel)
                if (rule.masterVolumePercent != null) {
                    put("masterVolumePercent", rule.masterVolumePercent)
                } else {
                    put("masterVolumePercent", JSONObject.NULL)
                }
                val volJson = JSONObject()
                rule.appVolumes.forEach { (pkg, vol) ->
                    volJson.put(pkg, vol.toDouble())
                }
                put("appVolumes", volJson)
                put("lastTriggeredAt", rule.lastTriggeredAt)
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun volKeyDefault(pkg: String) = floatPreferencesKey("app_vol_$pkg")
    private fun volKeyCategory(pkg: String, category: OutputCategory) =
        floatPreferencesKey("app_vol_${category.name.lowercase()}_$pkg")

    private fun multiSoundKey(pkg: String) = booleanPreferencesKey("app_multisound_$pkg")
    private fun routeKey(pkg: String) = stringPreferencesKey("app_route_$pkg")

    private fun parseThemeMode(raw: String?): ThemeMode {
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    companion object {
        private val KEY_SAVED_PACKAGES = stringSetPreferencesKey("saved_apps_set")
        private val KEY_AUTOMATION_RULES_JSON = stringPreferencesKey("automation_rules_json")
        private val KEY_PANEL_SIDE = stringPreferencesKey("volume_panel_side")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_PER_OUTPUT_CATEGORY = booleanPreferencesKey("per_output_category_enabled")
        private val KEY_IN_APP_VOLUME_INTERCEPT = booleanPreferencesKey("in_app_volume_intercept")
        private val KEY_REBOOT_REMINDER = booleanPreferencesKey("reboot_reminder_enabled")
        private val KEY_LOCATION_AUTO_CHECK = booleanPreferencesKey("location_auto_check_enabled")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        private val KEY_CRASHLYTICS_ENABLED = booleanPreferencesKey("crashlytics_enabled")

        @Volatile
        private var instance: SoundPreferencesRepository? = null

        fun getInstance(context: Context): SoundPreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: SoundPreferencesRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
