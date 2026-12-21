package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.automation.RuleScheduler
import com.example.data.OutputCategory
import com.example.data.RuleTriggerType
import com.example.data.SavedAppConfig
import com.example.data.SavedOutputRoute
import com.example.data.SoundPreferencesRepository
import com.example.data.VolumeAutomationRule
import com.example.shizuku.AudioControlService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SoundCraftLogicTest {

    @Test
    fun `saved app config respects speaker vs bluetooth categories`() {
        val config = SavedAppConfig(
            packageName = "com.spotify.music",
            defaultVolume = 0.8f,
            speakerVolume = 0.35f,
            bluetoothVolume = 0.9f,
            wiredVolume = 0.6f
        )

        assertEquals(0.35f, config.volumeFor(OutputCategory.SPEAKER, perCategoryEnabled = true), 0.001f)
        assertEquals(0.9f, config.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = true), 0.001f)
        assertEquals(0.6f, config.volumeFor(OutputCategory.WIRED_USB, perCategoryEnabled = true), 0.001f)
        assertEquals(0.8f, config.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = false), 0.001f)
    }

    @Test
    fun `rule scheduler computes next future trigger for matching weekday`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 18, 8, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val rule = VolumeAutomationRule(
            id = "morning",
            name = "Morning",
            enabled = true,
            triggerType = RuleTriggerType.TIME,
            hour = 9,
            minute = 15,
            daysOfWeek = setOf(Calendar.FRIDAY)
        )

        val next = RuleScheduler.computeNextTriggerTimeMillis(rule, cal.timeInMillis)
        assertNotNull(next)
        val resultCal = Calendar.getInstance().apply { timeInMillis = next!! }
        assertEquals(9, resultCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, resultCal.get(Calendar.MINUTE))
        assertEquals(Calendar.FRIDAY, resultCal.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `datastore repository persists app volume output route and rules`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SoundPreferencesRepository.getInstance(context)

        repo.setAppVolume("com.duolingo", 0.42f, OutputCategory.SPEAKER, perCategoryEnabled = true)
        repo.setAppOutputRoute(
            "com.spotify.music",
            SavedOutputRoute(deviceId = 7, deviceType = 8, deviceAddress = "AA:BB", deviceName = "Pixel Buds")
        )
        repo.upsertRule(
            VolumeAutomationRule(
                id = "office_rule",
                name = "Office",
                triggerType = RuleTriggerType.LOCATION,
                latitude = 37.422,
                longitude = -122.084,
                radiusMeters = 150,
                masterVolumePercent = 40,
                appVolumes = mapOf("com.duolingo" to 0.25f)
            )
        )

        val saved = repo.savedAppsFlow.first()
        assertEquals(0.42f, saved["com.duolingo"]?.speakerVolume ?: 0f, 0.001f)
        assertEquals("Pixel Buds", saved["com.spotify.music"]?.outputRoute?.deviceName)

        val rules = repo.automationRulesFlow.first()
        assertTrue(rules.any { it.id == "office_rule" && it.masterVolumePercent == 40 })

        repo.updateSettings {
            it.copy(
                themeMode = com.example.data.ThemeMode.LIGHT,
                crashlyticsEnabled = false
            )
        }
        val updatedSettings = repo.settingsFlow.first()
        assertEquals(com.example.data.ThemeMode.LIGHT, updatedSettings.themeMode)
        assertEquals(false, updatedSettings.crashlyticsEnabled)
    }

    @Test
    fun `silence normalization snaps near-zero levels to mute`() {
        assertEquals(0.0f, AudioControlService.normalizeVolume(-0.1f), 0.0001f)
        assertEquals(0.0f, AudioControlService.normalizeVolume(0.0f), 0.0001f)
        assertEquals(0.0f, AudioControlService.normalizeVolume(0.008f), 0.0001f)
        assertEquals(0.0f, AudioControlService.normalizeVolume(0.01f), 0.0001f)
        assertEquals(0.05f, AudioControlService.normalizeVolume(0.05f), 0.0001f)
        assertEquals(0.5f, AudioControlService.normalizeVolume(0.5f), 0.0001f)
        assertEquals(1.0f, AudioControlService.normalizeVolume(1.2f), 0.0001f)

        assertTrue(AudioControlService.isSilenceLevel(0.0f))
        assertTrue(AudioControlService.isSilenceLevel(0.008f))
        assertTrue(AudioControlService.isSilenceLevel(0.01f))
        assertFalse(AudioControlService.isSilenceLevel(0.05f))
        assertFalse(AudioControlService.isSilenceLevel(0.5f))
        assertFalse(AudioControlService.isSilenceLevel(1.0f))
    }

    @Test
    fun `saved app config remembers per-device bluetooth volumes by normalized name`() {
        val config = SavedAppConfig(
            packageName = "com.spotify.music",
            defaultVolume = 0.8f,
            speakerVolume = 0.4f,
            bluetoothVolume = 0.65f,
            wiredVolume = 0.5f,
            bluetoothDeviceVolumes = mapOf(
                SavedAppConfig.normalizeBluetoothDeviceKey("Pixel Buds Pro 2") to 0.3f,
                SavedAppConfig.normalizeBluetoothDeviceKey("WH-1000XM5") to 0.9f
            )
        )

        assertEquals(
            0.3f,
            config.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = true, bluetoothDeviceName = "  pixel buds pro 2 "),
            0.001f
        )
        assertEquals(
            0.9f,
            config.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = true, bluetoothDeviceName = "WH-1000XM5"),
            0.001f
        )
        // Unknown Bluetooth device falls back to generic Bluetooth category volume
        assertEquals(
            0.65f,
            config.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = true, bluetoothDeviceName = "JBL Flip 6"),
            0.001f
        )
        // Speaker ignores Bluetooth device map
        assertEquals(
            0.4f,
            config.volumeFor(OutputCategory.SPEAKER, perCategoryEnabled = true, bluetoothDeviceName = "Pixel Buds Pro 2"),
            0.001f
        )
        // Unified mode ignores per-device and per-category maps
        assertEquals(
            0.8f,
            config.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = false, bluetoothDeviceName = "Pixel Buds Pro 2"),
            0.001f
        )
    }

    @Test
    fun `repository persists profiles and round-trips full json backup`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SoundPreferencesRepository.getInstance(context)

        val customProfile = com.example.data.SoundProfile(
            id = "custom_study",
            name = "Study",
            masterVolumePercent = 35,
            appVolumes = mapOf("com.spotify.music" to 0.5f, "com.duolingo" to 0.0f),
            isBuiltIn = false
        )
        repo.upsertProfile(customProfile)
        repo.setAppVolume(
            packageName = "com.spotify.music",
            volume = 0.28f,
            category = OutputCategory.BLUETOOTH,
            perCategoryEnabled = true,
            bluetoothDeviceName = "Pixel Buds Pro 2"
        )
        val callRoute = SavedOutputRoute(
            deviceId = 12,
            deviceType = 8,
            deviceAddress = "11:22:33:44:55:66",
            deviceName = "Pixel Buds Pro 2"
        )
        repo.updateSettings { it.copy(defaultCallBluetoothDevice = callRoute) }

        val exported = repo.exportAllAsJson()
        assertTrue(exported.contains("custom_study"))
        assertTrue(exported.contains("pixel buds pro 2"))

        // Mutate state, then verify import restores it cleanly
        repo.deleteProfile("custom_study")
        repo.removeSavedApp("com.spotify.music")
        repo.updateSettings { it.copy(defaultCallBluetoothDevice = null) }

        assertFalse(repo.getProfilesOnce().any { it.id == "custom_study" })

        val result = repo.importAllFromJson(exported)
        assertTrue(result.success)
        assertTrue(result.profilesCount >= 1)
        assertTrue(result.savedAppsCount >= 1)

        val restoredProfiles = repo.getProfilesOnce()
        val restoredStudy = restoredProfiles.firstOrNull { it.id == "custom_study" }
        assertNotNull(restoredStudy)
        assertEquals(35, restoredStudy!!.masterVolumePercent)
        assertEquals(0.0f, restoredStudy.appVolumes["com.duolingo"] ?: 1f, 0.001f)

        val restoredApp = repo.getSavedAppOnce("com.spotify.music")
        assertNotNull(restoredApp)
        assertEquals(
            0.28f,
            restoredApp!!.volumeFor(OutputCategory.BLUETOOTH, perCategoryEnabled = true, bluetoothDeviceName = "Pixel Buds Pro 2"),
            0.001f
        )

        val restoredSettings = repo.getSettingsOnce()
        assertEquals("Pixel Buds Pro 2", restoredSettings.defaultCallBluetoothDevice?.deviceName)
        assertEquals("11:22:33:44:55:66", restoredSettings.defaultCallBluetoothDevice?.deviceAddress)
    }

    @Test
    fun `invalid backup json fails gracefully`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SoundPreferencesRepository.getInstance(context)

        val badJson = repo.importAllFromJson("{ not valid json")
        assertFalse(badJson.success)
        assertNotNull(badJson.errorMessage)

        val wrongSchema = repo.importAllFromJson("""{"foo": "bar"}""")
        assertFalse(wrongSchema.success)
        assertNotNull(wrongSchema.errorMessage)
    }
}
