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
        parseSettings(prefs)
    }

    val savedAppsFlow: Flow<Map<String, SavedAppConfig>> = dataStore.data.map { prefs ->
        parseSavedApps(prefs)
    }

    val automationRulesFlow: Flow<List<VolumeAutomationRule>> = dataStore.data.map { prefs ->
        parseRules(prefs[KEY_AUTOMATION_RULES_JSON])
    }

    val soundProfilesFlow: Flow<List<SoundProfile>> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_SOUND_PROFILES_JSON]
        if (raw.isNullOrBlank()) DEFAULT_PROFILES else parseProfiles(raw)
    }

    suspend fun getSettingsOnce(): AppSettings = settingsFlow.first()

    suspend fun getSavedAppOnce(packageName: String): SavedAppConfig? {
        val all = savedAppsFlow.first()
        return all[packageName]
    }

    suspend fun getRulesOnce(): List<VolumeAutomationRule> = automationRulesFlow.first()

    suspend fun getProfilesOnce(): List<SoundProfile> = soundProfilesFlow.first()

    suspend fun setAppVolume(
        packageName: String,
        volume: Float,
        category: OutputCategory,
        perCategoryEnabled: Boolean,
        bluetoothDeviceName: String? = null
    ) {
        val clamped = volume.coerceIn(0.0f, 1.0f)
        dataStore.edit { prefs ->
            val currentSet = prefs[KEY_SAVED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            currentSet.add(packageName)
            prefs[KEY_SAVED_PACKAGES] = currentSet

            prefs[volKeyDefault(packageName)] = clamped
            if (perCategoryEnabled) {
                prefs[volKeyCategory(packageName, category)] = clamped
                if (category == OutputCategory.BLUETOOTH && !bluetoothDeviceName.isNullOrBlank()) {
                    val map = parseBtDeviceVolumes(prefs[btDeviceVolsKey(packageName)]).toMutableMap()
                    map[SavedAppConfig.normalizeBluetoothDeviceKey(bluetoothDeviceName)] = clamped
                    prefs[btDeviceVolsKey(packageName)] = serializeFloatMap(map)
                }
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
            prefs.remove(btDeviceVolsKey(packageName))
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
            prefs.remove(btDeviceVolsKey(packageName))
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
                prefs[routeKey(packageName)] = serializeRoute(route).toString()
            }
        }
    }

    suspend fun upsertProfile(profile: SoundProfile) {
        dataStore.edit { prefs ->
            val raw = prefs[KEY_SOUND_PROFILES_JSON]
            val existing = (if (raw.isNullOrBlank()) DEFAULT_PROFILES else parseProfiles(raw)).toMutableList()
            val idx = existing.indexOfFirst { it.id == profile.id }
            if (idx >= 0) {
                existing[idx] = profile
            } else {
                existing.add(profile)
            }
            prefs[KEY_SOUND_PROFILES_JSON] = serializeProfiles(existing)
        }
    }

    suspend fun deleteProfile(profileId: String) {
        dataStore.edit { prefs ->
            val raw = prefs[KEY_SOUND_PROFILES_JSON]
            val existing = if (raw.isNullOrBlank()) DEFAULT_PROFILES else parseProfiles(raw)
            val filtered = existing.filterNot { it.id == profileId }
            prefs[KEY_SOUND_PROFILES_JSON] = serializeProfiles(filtered)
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
            val current = parseSettings(prefs)
            val next = transform(current)
            writeSettings(prefs, next)
        }
    }

    suspend fun exportAllAsJson(): String {
        val prefs = dataStore.data.first()
        val settings = parseSettings(prefs)
        val savedApps = parseSavedApps(prefs)
        val rules = parseRules(prefs[KEY_AUTOMATION_RULES_JSON])
        val profiles = prefs[KEY_SOUND_PROFILES_JSON]?.takeIf { it.isNotBlank() }?.let { parseProfiles(it) }
            ?: DEFAULT_PROFILES

        val root = JSONObject().apply {
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("settings", JSONObject().apply {
                put("panelSide", settings.panelSide.name)
                put("themeMode", settings.themeMode.name)
                put("perOutputCategoryEnabled", settings.perOutputCategoryEnabled)
                put("inAppVolumeIntercept", settings.inAppVolumeIntercept)
                put("rebootReminderEnabled", settings.rebootReminderEnabled)
                put("locationAutoCheckEnabled", settings.locationAutoCheckEnabled)
                put("dynamicColorEnabled", settings.dynamicColorEnabled)
                put("crashlyticsEnabled", settings.crashlyticsEnabled)
                if (settings.defaultCallBluetoothDevice != null) {
                    put("defaultCallBluetoothDevice", serializeRoute(settings.defaultCallBluetoothDevice))
                } else {
                    put("defaultCallBluetoothDevice", JSONObject.NULL)
                }
            })

            val appsArray = JSONArray()
            savedApps.values.forEach { cfg ->
                appsArray.put(JSONObject().apply {
                    put("packageName", cfg.packageName)
                    put("defaultVolume", cfg.defaultVolume.toDouble())
                    put("speakerVolume", cfg.speakerVolume.toDouble())
                    put("bluetoothVolume", cfg.bluetoothVolume.toDouble())
                    put("wiredVolume", cfg.wiredVolume.toDouble())
                    put("multiSoundEnabled", cfg.multiSoundEnabled)
                    put("bluetoothDeviceVolumes", JSONObject(serializeFloatMap(cfg.bluetoothDeviceVolumes)))
                    if (cfg.outputRoute != null) {
                        put("outputRoute", serializeRoute(cfg.outputRoute))
                    } else {
                        put("outputRoute", JSONObject.NULL)
                    }
                })
            }
            put("savedApps", appsArray)
            put("automationRules", JSONArray(serializeRules(rules)))
            put("soundProfiles", JSONArray(serializeProfiles(profiles)))
        }
        return root.toString(2)
    }

    suspend fun importAllFromJson(rawJson: String): ImportBackupResult {
        return try {
            val root = JSONObject(rawJson)
            if (!root.has("settings") && !root.has("savedApps") && !root.has("automationRules") && !root.has("soundProfiles")) {
                return ImportBackupResult(
                    success = false,
                    errorMessage = "File does not look like a SoundCraft backup."
                )
            }

            var importedApps = 0
            var importedRules = 0
            var importedProfiles = 0

            dataStore.edit { prefs ->
                root.optJSONObject("settings")?.let { s ->
                    val current = parseSettings(prefs)
                    val callRoute = if (s.has("defaultCallBluetoothDevice") && !s.isNull("defaultCallBluetoothDevice")) {
                        parseRoute(s.optJSONObject("defaultCallBluetoothDevice")?.toString())
                    } else {
                        null
                    }
                    val next = current.copy(
                        panelSide = if (s.optString("panelSide", current.panelSide.name) == PanelSide.LEFT.name) PanelSide.LEFT else PanelSide.RIGHT,
                        themeMode = parseThemeMode(s.optString("themeMode", current.themeMode.name)),
                        perOutputCategoryEnabled = s.optBoolean("perOutputCategoryEnabled", current.perOutputCategoryEnabled),
                        inAppVolumeIntercept = s.optBoolean("inAppVolumeIntercept", current.inAppVolumeIntercept),
                        rebootReminderEnabled = s.optBoolean("rebootReminderEnabled", current.rebootReminderEnabled),
                        locationAutoCheckEnabled = s.optBoolean("locationAutoCheckEnabled", current.locationAutoCheckEnabled),
                        dynamicColorEnabled = s.optBoolean("dynamicColorEnabled", current.dynamicColorEnabled),
                        crashlyticsEnabled = s.optBoolean("crashlyticsEnabled", current.crashlyticsEnabled),
                        defaultCallBluetoothDevice = callRoute
                    )
                    writeSettings(prefs, next)
                }

                root.optJSONArray("savedApps")?.let { appsArray ->
                    val oldSet = prefs[KEY_SAVED_PACKAGES] ?: emptySet()
                    oldSet.forEach { oldPkg ->
                        prefs.remove(volKeyDefault(oldPkg))
                        prefs.remove(volKeyCategory(oldPkg, OutputCategory.SPEAKER))
                        prefs.remove(volKeyCategory(oldPkg, OutputCategory.BLUETOOTH))
                        prefs.remove(volKeyCategory(oldPkg, OutputCategory.WIRED_USB))
                        prefs.remove(btDeviceVolsKey(oldPkg))
                        prefs.remove(multiSoundKey(oldPkg))
                        prefs.remove(routeKey(oldPkg))
                    }
                    val nextSet = mutableSetOf<String>()
                    for (i in 0 until appsArray.length()) {
                        val obj = appsArray.optJSONObject(i) ?: continue
                        val pkg = obj.optString("packageName", "").trim()
                        if (pkg.isBlank()) continue
                        nextSet.add(pkg)
                        val defaultVol = obj.optDouble("defaultVolume", 1.0).toFloat().coerceIn(0f, 1f)
                        prefs[volKeyDefault(pkg)] = defaultVol
                        prefs[volKeyCategory(pkg, OutputCategory.SPEAKER)] =
                            obj.optDouble("speakerVolume", defaultVol.toDouble()).toFloat().coerceIn(0f, 1f)
                        prefs[volKeyCategory(pkg, OutputCategory.BLUETOOTH)] =
                            obj.optDouble("bluetoothVolume", defaultVol.toDouble()).toFloat().coerceIn(0f, 1f)
                        prefs[volKeyCategory(pkg, OutputCategory.WIRED_USB)] =
                            obj.optDouble("wiredVolume", defaultVol.toDouble()).toFloat().coerceIn(0f, 1f)
                        prefs[multiSoundKey(pkg)] = obj.optBoolean("multiSoundEnabled", false)
                        val btVolsObj = obj.optJSONObject("bluetoothDeviceVolumes")
                        if (btVolsObj != null) {
                            val parsedBt = parseBtDeviceVolumes(btVolsObj.toString())
                            if (parsedBt.isNotEmpty()) {
                                prefs[btDeviceVolsKey(pkg)] = serializeFloatMap(parsedBt)
                            }
                        }
                        if (obj.has("outputRoute") && !obj.isNull("outputRoute")) {
                            obj.optJSONObject("outputRoute")?.let { routeObj ->
                                prefs[routeKey(pkg)] = routeObj.toString()
                            }
                        }
                        importedApps++
                    }
                    prefs[KEY_SAVED_PACKAGES] = nextSet
                }

                root.optJSONArray("automationRules")?.let { rulesArray ->
                    val parsedRules = parseRules(rulesArray.toString())
                    prefs[KEY_AUTOMATION_RULES_JSON] = serializeRules(parsedRules)
                    importedRules = parsedRules.size
                }

                root.optJSONArray("soundProfiles")?.let { profilesArray ->
                    val parsedProfiles = parseProfiles(profilesArray.toString())
                    prefs[KEY_SOUND_PROFILES_JSON] = serializeProfiles(parsedProfiles)
                    importedProfiles = parsedProfiles.size
                }
            }

            ImportBackupResult(
                success = true,
                savedAppsCount = importedApps,
                rulesCount = importedRules,
                profilesCount = importedProfiles
            )
        } catch (t: Throwable) {
            ImportBackupResult(
                success = false,
                errorMessage = t.message ?: "Could not parse backup JSON."
            )
        }
    }

    private fun parseSettings(prefs: Preferences): AppSettings = AppSettings(
        panelSide = if (prefs[KEY_PANEL_SIDE] == PanelSide.LEFT.name) PanelSide.LEFT else PanelSide.RIGHT,
        themeMode = parseThemeMode(prefs[KEY_THEME_MODE]),
        perOutputCategoryEnabled = prefs[KEY_PER_OUTPUT_CATEGORY] ?: true,
        inAppVolumeIntercept = prefs[KEY_IN_APP_VOLUME_INTERCEPT] ?: true,
        rebootReminderEnabled = prefs[KEY_REBOOT_REMINDER] ?: true,
        locationAutoCheckEnabled = prefs[KEY_LOCATION_AUTO_CHECK] ?: true,
        dynamicColorEnabled = prefs[KEY_DYNAMIC_COLOR] ?: false,
        crashlyticsEnabled = prefs[KEY_CRASHLYTICS_ENABLED] ?: true,
        defaultCallBluetoothDevice = parseRoute(prefs[KEY_DEFAULT_CALL_BT_DEVICE])
    )

    private fun writeSettings(prefs: androidx.datastore.preferences.core.MutablePreferences, next: AppSettings) {
        prefs[KEY_PANEL_SIDE] = next.panelSide.name
        prefs[KEY_THEME_MODE] = next.themeMode.name
        prefs[KEY_PER_OUTPUT_CATEGORY] = next.perOutputCategoryEnabled
        prefs[KEY_IN_APP_VOLUME_INTERCEPT] = next.inAppVolumeIntercept
        prefs[KEY_REBOOT_REMINDER] = next.rebootReminderEnabled
        prefs[KEY_LOCATION_AUTO_CHECK] = next.locationAutoCheckEnabled
        prefs[KEY_DYNAMIC_COLOR] = next.dynamicColorEnabled
        prefs[KEY_CRASHLYTICS_ENABLED] = next.crashlyticsEnabled
        if (next.defaultCallBluetoothDevice != null) {
            prefs[KEY_DEFAULT_CALL_BT_DEVICE] = serializeRoute(next.defaultCallBluetoothDevice).toString()
        } else {
            prefs.remove(KEY_DEFAULT_CALL_BT_DEVICE)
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
            val btDeviceVols = parseBtDeviceVolumes(prefs[btDeviceVolsKey(pkg)])
            val multiSound = prefs[multiSoundKey(pkg)] ?: false
            val route = parseRoute(prefs[routeKey(pkg)])
            result[pkg] = SavedAppConfig(
                packageName = pkg,
                defaultVolume = defaultVol,
                speakerVolume = speakerVol,
                bluetoothVolume = btVol,
                wiredVolume = wiredVol,
                bluetoothDeviceVolumes = btDeviceVols,
                multiSoundEnabled = multiSound,
                outputRoute = route
            )
        }
        return result
    }

    private fun parseBtDeviceVolumes(raw: String?): Map<String, Float> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, Float>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[SavedAppConfig.normalizeBluetoothDeviceKey(key)] =
                    obj.optDouble(key, 1.0).toFloat().coerceIn(0f, 1f)
            }
            map
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun serializeFloatMap(map: Map<String, Float>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(k, v.coerceIn(0f, 1f).toDouble())
        }
        return obj.toString()
    }

    private fun serializeRoute(route: SavedOutputRoute): JSONObject = JSONObject().apply {
        put("deviceId", route.deviceId)
        put("deviceType", route.deviceType)
        put("deviceAddress", route.deviceAddress)
        put("deviceName", route.deviceName)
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

    private fun parseProfiles(raw: String?): List<SoundProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val list = ArrayList<SoundProfile>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val volObj = obj.optJSONObject("appVolumes")
                val volMap = LinkedHashMap<String, Float>()
                if (volObj != null) {
                    val keys = volObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        volMap[k] = volObj.optDouble(k, 1.0).toFloat().coerceIn(0f, 1f)
                    }
                }
                list.add(
                    SoundProfile(
                        id = obj.getString("id"),
                        name = obj.optString("name", "Profile"),
                        masterVolumePercent = obj.optInt("masterVolumePercent", 60).coerceIn(0, 100),
                        appVolumes = volMap,
                        isBuiltIn = obj.optBoolean("isBuiltIn", false)
                    )
                )
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun serializeProfiles(profiles: List<SoundProfile>): String {
        val array = JSONArray()
        for (profile in profiles) {
            array.put(JSONObject().apply {
                put("id", profile.id)
                put("name", profile.name)
                put("masterVolumePercent", profile.masterVolumePercent.coerceIn(0, 100))
                val volObj = JSONObject()
                profile.appVolumes.forEach { (pkg, vol) ->
                    volObj.put(pkg, vol.coerceIn(0f, 1f).toDouble())
                }
                put("appVolumes", volObj)
                put("isBuiltIn", profile.isBuiltIn)
            })
        }
        return array.toString()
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

    private fun btDeviceVolsKey(pkg: String) = stringPreferencesKey("app_bt_vols_$pkg")
    private fun multiSoundKey(pkg: String) = booleanPreferencesKey("app_multisound_$pkg")
    private fun routeKey(pkg: String) = stringPreferencesKey("app_route_$pkg")

    private fun parseThemeMode(raw: String?): ThemeMode {
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    companion object {
        private const val BACKUP_SCHEMA_VERSION = 2

        private val KEY_SAVED_PACKAGES = stringSetPreferencesKey("saved_apps_set")
        private val KEY_AUTOMATION_RULES_JSON = stringPreferencesKey("automation_rules_json")
        private val KEY_SOUND_PROFILES_JSON = stringPreferencesKey("sound_profiles_json")
        private val KEY_DEFAULT_CALL_BT_DEVICE = stringPreferencesKey("default_call_bt_device")
        private val KEY_PANEL_SIDE = stringPreferencesKey("volume_panel_side")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_PER_OUTPUT_CATEGORY = booleanPreferencesKey("per_output_category_enabled")
        private val KEY_IN_APP_VOLUME_INTERCEPT = booleanPreferencesKey("in_app_volume_intercept")
        private val KEY_REBOOT_REMINDER = booleanPreferencesKey("reboot_reminder_enabled")
        private val KEY_LOCATION_AUTO_CHECK = booleanPreferencesKey("location_auto_check_enabled")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        private val KEY_CRASHLYTICS_ENABLED = booleanPreferencesKey("crashlytics_enabled")

        val DEFAULT_PROFILES = listOf(
            SoundProfile(
                id = "builtin_focus",
                name = "Focus",
                masterVolumePercent = 40,
                appVolumes = emptyMap(),
                isBuiltIn = true
            ),
            SoundProfile(
                id = "builtin_night",
                name = "Night Quiet",
                masterVolumePercent = 20,
                appVolumes = emptyMap(),
                isBuiltIn = true
            ),
            SoundProfile(
                id = "builtin_loud",
                name = "Full Volume",
                masterVolumePercent = 100,
                appVolumes = emptyMap(),
                isBuiltIn = true
            )
        )

        @Volatile
        private var instance: SoundPreferencesRepository? = null

        fun getInstance(context: Context): SoundPreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: SoundPreferencesRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
