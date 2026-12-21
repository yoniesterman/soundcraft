package com.example.ui.screens

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Dock
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.PanelSide
import com.example.data.ThemeMode
import com.example.shizuku.ShizukuStatus
import com.example.ui.SoundCraftUiState

@Composable
fun SettingsScreen(
    state: SoundCraftUiState,
    onSetPanelSide: (PanelSide) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetPerOutputCategory: (Boolean) -> Unit,
    onSetInAppVolumeIntercept: (Boolean) -> Unit,
    onSetRebootReminder: (Boolean) -> Unit,
    onSetLocationAutoCheck: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetCrashlyticsEnabled: (Boolean) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    onClearBackupMessage: () -> Unit,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> onRefreshPermissions() }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportBackup(uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "theme_mode_card") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.BrightnessMedium,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Appearance",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Match your Pixel system theme or lock Light or Dark mode.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = state.settings.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = idx,
                                    count = ThemeMode.entries.size
                                ),
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            ) {
                                Text(mode.label)
                            }
                        }
                    }
                }
            }
        }

        item(key = "panel_side_card") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Dock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Quick Mixer Side",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Choose which edge hosts the Quick Settings floating mixer panel.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = state.settings.panelSide == PanelSide.LEFT,
                            onClick = { onSetPanelSide(PanelSide.LEFT) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.testTag("panel_side_left")
                        ) {
                            Text("Left Edge")
                        }
                        SegmentedButton(
                            selected = state.settings.panelSide == PanelSide.RIGHT,
                            onClick = { onSetPanelSide(PanelSide.RIGHT) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.testTag("panel_side_right")
                        ) {
                            Text("Right Edge")
                        }
                    }
                }
            }
        }

        item(key = "toggle_settings_card") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingSwitchRow(
                        icon = Icons.Rounded.Headphones,
                        title = "Separate Speaker & Bluetooth Volumes",
                        subtitle = "Save independent per-app multipliers for Speaker, Bluetooth, and Wired/USB outputs.",
                        checked = state.settings.perOutputCategoryEnabled,
                        onCheckedChange = onSetPerOutputCategory,
                        testTag = "switch_per_output_category"
                    )

                    SettingSwitchRow(
                        icon = Icons.Rounded.Tune,
                        title = "Volume Rocker Override",
                        subtitle = "Show the floating SoundCraft panel on hardware volume press when Shizuku & Accessibility are active.",
                        checked = state.settings.inAppVolumeIntercept,
                        onCheckedChange = onSetInAppVolumeIntercept,
                        testTag = "switch_in_app_volume"
                    )

                    SettingSwitchRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Reboot Shizuku Reminder",
                        subtitle = "Show a one-tap notification shortcut after reboot if Shizuku needs restarting.",
                        checked = state.settings.rebootReminderEnabled,
                        onCheckedChange = { enabled ->
                            onSetRebootReminder(enabled)
                            if (enabled && !state.notificationsGranted) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        testTag = "switch_reboot_reminder"
                    )

                    SettingSwitchRow(
                        icon = Icons.Rounded.LocationOn,
                        title = "Auto-Apply Nearby Location Rules",
                        subtitle = "Automatically match location volume rules using foreground location when active.",
                        checked = state.settings.locationAutoCheckEnabled,
                        onCheckedChange = onSetLocationAutoCheck,
                        testTag = "switch_location_autocheck"
                    )

                    SettingSwitchRow(
                        icon = Icons.Rounded.ColorLens,
                        title = "Material You Dynamic Color",
                        subtitle = "Blend Pixel wallpaper colors instead of the default Studio Amber palette.",
                        checked = state.settings.dynamicColorEnabled,
                        onCheckedChange = onSetDynamicColor,
                        testTag = "switch_dynamic_color"
                    )

                    SettingSwitchRow(
                        icon = Icons.Rounded.BugReport,
                        title = "Firebase Crashlytics Reporting",
                        subtitle = if (state.crashlyticsConfigured) {
                            "Send anonymous crash and hidden-API diagnostic reports."
                        } else {
                            "Ready — add google-services.json from Firebase Console to upload reports."
                        },
                        checked = state.settings.crashlyticsEnabled,
                        onCheckedChange = onSetCrashlyticsEnabled,
                        testTag = "switch_crashlytics"
                    )
                }
            }
        }

        item(key = "backup_restore_card") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("backup_restore_card")
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Backup & Restore",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Export or restore all app levels, per-device Bluetooth memory, profiles, rules, and settings as JSON.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalButton(
                            onClick = { exportLauncher.launch("soundcraft-backup.json") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_backup_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export JSON")
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("import_backup_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Upload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import JSON")
                        }
                    }

                    AnimatedVisibility(visible = !state.backupMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                            ) {
                                Text(
                                    text = state.backupMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onClearBackupMessage,
                                    modifier = Modifier.testTag("dismiss_backup_message_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Dismiss backup status",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "compliance_diagnostics_card") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Diagnostics & Access",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Text(
                        text = "Shizuku: ${state.shizukuStatus.name} • Overlay: ${if (state.overlayGranted) "GRANTED" else "MISSING"} • Accessibility: ${if (state.accessibilityEnabled) "ENABLED" else "OFF"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.shizukuStatus == ShizukuStatus.CONNECTED && state.overlayGranted && state.accessibilityEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                    Text(
                        text = if (state.crashlyticsConfigured) {
                            "Crashlytics: Connected (FirebaseApp active)"
                        } else {
                            "Crashlytics: SDK ready (awaiting app/google-services.json)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Sideload Tip: Enable Shizuku, Display Over Other Apps, and the SoundCraft Accessibility Service on the Mixer tab, or add the Sound Mixer Quick Settings tile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
