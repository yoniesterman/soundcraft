package com.example.data

import com.example.audio.OutputAudioDevice
import java.util.Calendar

enum class OutputCategory(val code: Int, val label: String) {
    SPEAKER(OutputAudioDevice.CATEGORY_SPEAKER, "Speaker"),
    BLUETOOTH(OutputAudioDevice.CATEGORY_BLUETOOTH, "Bluetooth"),
    WIRED_USB(OutputAudioDevice.CATEGORY_WIRED_USB, "Wired / USB");

    companion object {
        fun fromCode(code: Int): OutputCategory =
            entries.firstOrNull { it.code == code } ?: SPEAKER
    }
}

enum class PanelSide {
    LEFT,
    RIGHT
}

data class SavedOutputRoute(
    val deviceId: Int,
    val deviceType: Int,
    val deviceAddress: String,
    val deviceName: String
)

data class SavedAppConfig(
    val packageName: String,
    val defaultVolume: Float = 1.0f,
    val speakerVolume: Float = 1.0f,
    val bluetoothVolume: Float = 1.0f,
    val wiredVolume: Float = 1.0f,
    val bluetoothDeviceVolumes: Map<String, Float> = emptyMap(),
    val multiSoundEnabled: Boolean = false,
    val outputRoute: SavedOutputRoute? = null
) {
    fun volumeFor(
        category: OutputCategory,
        perCategoryEnabled: Boolean,
        bluetoothDeviceName: String? = null
    ): Float {
        if (!perCategoryEnabled) return defaultVolume
        if (category == OutputCategory.BLUETOOTH && !bluetoothDeviceName.isNullOrBlank()) {
            val normalizedKey = normalizeBluetoothDeviceKey(bluetoothDeviceName)
            bluetoothDeviceVolumes[normalizedKey]?.let { return it }
        }
        return when (category) {
            OutputCategory.SPEAKER -> speakerVolume
            OutputCategory.BLUETOOTH -> bluetoothVolume
            OutputCategory.WIRED_USB -> wiredVolume
        }
    }

    companion object {
        fun normalizeBluetoothDeviceKey(name: String): String = name.trim().lowercase()
    }
}

data class SoundProfile(
    val id: String,
    val name: String,
    val masterVolumePercent: Int = 60,
    val appVolumes: Map<String, Float> = emptyMap(),
    val isBuiltIn: Boolean = false
)

data class ImportBackupResult(
    val success: Boolean,
    val savedAppsCount: Int = 0,
    val rulesCount: Int = 0,
    val profilesCount: Int = 0,
    val errorMessage: String? = null
)

enum class RuleTriggerType {
    TIME,
    LOCATION
}

data class VolumeAutomationRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val triggerType: RuleTriggerType = RuleTriggerType.TIME,
    val hour: Int = 9,
    val minute: Int = 0,
    val daysOfWeek: Set<Int> = setOf(
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
        Calendar.FRIDAY
    ),
    val latitude: Double = 37.4220,
    val longitude: Double = -122.0841,
    val radiusMeters: Int = 200,
    val locationLabel: String = "Office",
    val masterVolumePercent: Int? = 60,
    val appVolumes: Map<String, Float> = emptyMap(),
    val lastTriggeredAt: Long = 0L
)

enum class ThemeMode(val label: String) {
    SYSTEM("Match System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class AppSettings(
    val panelSide: PanelSide = PanelSide.RIGHT,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val perOutputCategoryEnabled: Boolean = true,
    val inAppVolumeIntercept: Boolean = true,
    val rebootReminderEnabled: Boolean = true,
    val locationAutoCheckEnabled: Boolean = true,
    val dynamicColorEnabled: Boolean = false,
    val crashlyticsEnabled: Boolean = true,
    val defaultCallBluetoothDevice: SavedOutputRoute? = null
)
