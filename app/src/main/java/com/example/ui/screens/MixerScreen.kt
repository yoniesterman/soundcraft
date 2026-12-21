package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.OutputAudioDevice
import com.example.data.OutputCategory
import com.example.data.SoundProfile
import com.example.shizuku.ShizukuStatus
import com.example.ui.AppMixerItemUi
import com.example.ui.SoundCraftUiState
import com.example.ui.components.AppIconBadge
import com.example.ui.components.AppPickerSheet
import com.example.ui.components.DeviceRoutingSheet
import com.example.ui.components.LiveSpectrumWave
import com.example.ui.components.StudioSlider
import com.example.ui.components.outputDeviceIcon
import kotlin.math.roundToInt

@Composable
fun MixerScreen(
    state: SoundCraftUiState,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRefresh: () -> Unit,
    onOpenQuickMixer: () -> Unit,
    onSetMasterVolume: (Int) -> Unit,
    onSetAppVolume: (String, Float) -> Unit,
    onResetAppVolume: (String) -> Unit,
    onRemoveApp: (String) -> Unit,
    onAddApp: (String) -> Unit,
    onSetMultiSound: (String, Boolean) -> Unit,
    onSetAppOutputDevice: (String, OutputAudioDevice?) -> Unit,
    onApplyProfile: (SoundProfile) -> Unit,
    onSaveProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAppPicker by remember { mutableStateOf(false) }
    var routingTargetItem by remember { mutableStateOf<AppMixerItemUi?>(null) }
    var showSaveProfileDialog by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> onRefresh() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "shizuku_status_card") {
            ShizukuStatusCard(
                status = state.shizukuStatus,
                overlayGranted = state.overlayGranted,
                accessibilityEnabled = state.accessibilityEnabled,
                notificationsGranted = state.notificationsGranted,
                onRequestShizuku = onRequestShizuku,
                onOpenShizuku = onOpenShizuku,
                onOpenOverlaySettings = onOpenOverlaySettings,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onGrantNotifications = {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                onRefresh = onRefresh,
                onOpenQuickMixer = onOpenQuickMixer
            )
        }

        item(key = "master_studio_card") {
            MasterMediaConsoleCard(
                state = state,
                onSetMasterVolume = onSetMasterVolume
            )
        }

        item(key = "quick_profiles_row") {
            QuickProfilesStrip(
                profiles = state.profiles,
                activeProfileId = state.activeProfileId,
                onApplyProfile = onApplyProfile,
                onSaveClick = { showSaveProfileDialog = true },
                onDeleteProfile = onDeleteProfile
            )
        }

        item(key = "apps_header") {
            val activeBt = state.activeBluetoothDeviceName
            val subtitleText = when {
                !state.settings.perOutputCategoryEnabled ->
                    "Saving unified level across all outputs"
                state.currentCategory == OutputCategory.BLUETOOTH && !activeBt.isNullOrBlank() ->
                    "Saving separate levels for $activeBt"
                else ->
                    "Saving separate levels for ${state.currentCategory.label}"
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Per-App Mixers",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { showAppPicker = true },
                    modifier = Modifier.testTag("add_app_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add App")
                }
            }
        }

        if (state.mixerItems.isEmpty()) {
            item(key = "empty_mixer_state") {
                EmptyMixerCard(onAddAppClick = { showAppPicker = true })
            }
        } else {
            items(state.mixerItems, key = { it.packageName }) { item ->
                AppMixerCard(
                    item = item,
                    shizukuConnected = state.shizukuStatus == ShizukuStatus.CONNECTED,
                    onVolumeChange = { vol -> onSetAppVolume(item.packageName, vol) },
                    onToggleMute = {
                        val next = if (item.currentVolume > 0.01f) 0.0f else 1.0f
                        onSetAppVolume(item.packageName, next)
                    },
                    onToggleMultiSound = { enabled -> onSetMultiSound(item.packageName, enabled) },
                    onOpenRoutePicker = { routingTargetItem = item },
                    onReset = { onResetAppVolume(item.packageName) },
                    onRemove = if (!item.isActiveSession) {
                        { onRemoveApp(item.packageName) }
                    } else null
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showAppPicker) {
        AppPickerSheet(
            title = "Add App to Mixer",
            installedApps = state.installedApps,
            excludedPackages = state.mixerItems.map { it.packageName }.toSet(),
            onSelectApp = { meta ->
                onAddApp(meta.packageName)
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false }
        )
    }

    routingTargetItem?.let { item ->
        DeviceRoutingSheet(
            appName = item.appName,
            currentDeviceId = item.routedDeviceId,
            devices = state.outputDevices,
            onSelectDevice = { dev ->
                onSetAppOutputDevice(item.packageName, dev)
                routingTargetItem = null
            },
            onDismiss = { routingTargetItem = null }
        )
    }

    if (showSaveProfileDialog) {
        SaveProfileDialog(
            onSave = { name ->
                onSaveProfile(name)
                showSaveProfileDialog = false
            },
            onDismiss = { showSaveProfileDialog = false }
        )
    }
}

@Composable
private fun QuickProfilesStrip(
    profiles: List<SoundProfile>,
    activeProfileId: String?,
    onApplyProfile: (SoundProfile) -> Unit,
    onSaveClick: () -> Unit,
    onDeleteProfile: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Quick Profiles",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${profiles.size} presets",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(profiles, key = { it.id }) { profile ->
                val selected = profile.id == activeProfileId
                if (!profile.isBuiltIn) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = selected,
                                onClick = { onApplyProfile(profile) },
                                label = {
                                    Text(
                                        text = "${profile.name} · ${profile.masterVolumePercent}%",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("profile_chip_${profile.id}")
                            )
                            IconButton(
                                onClick = { onDeleteProfile(profile.id) },
                                modifier = Modifier.testTag("delete_profile_${profile.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Delete profile ${profile.name}",
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                } else {
                    FilterChip(
                        selected = selected,
                        onClick = { onApplyProfile(profile) },
                        label = {
                            Text(
                                text = "${profile.name} · ${profile.masterVolumePercent}%",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.testTag("profile_chip_${profile.id}")
                    )
                }
            }

            item(key = "save_profile_action") {
                AssistChip(
                    onClick = onSaveClick,
                    label = { Text("Save Mix") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = "Save current mix as profile",
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier.testTag("save_mix_profile_button")
                )
            }
        }
    }
}

@Composable
private fun SaveProfileDialog(
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Sound Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saves your current master volume and all visible per-app levels as a one-tap preset.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile name") },
                    placeholder = { Text("e.g., Study, Podcast, Evening") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("confirm_save_profile_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ShizukuStatusCard(
    status: ShizukuStatus,
    overlayGranted: Boolean,
    accessibilityEnabled: Boolean,
    notificationsGranted: Boolean,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onGrantNotifications: () -> Unit,
    onRefresh: () -> Unit,
    onOpenQuickMixer: () -> Unit
) {
    val isConnected = status == ShizukuStatus.CONNECTED
    val allReady = isConnected && overlayGranted && accessibilityEnabled
    val containerBrush = Brush.linearGradient(
        colors = if (allReady) {
            listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            )
        } else {
            listOf(
                MaterialTheme.colorScheme.surfaceContainer,
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            )
        }
    )

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .background(containerBrush)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (allReady) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            } else {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)
                            }
                        )
                ) {
                    Icon(
                        imageVector = if (allReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (allReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            allReady -> "SoundCraft Engine Ready"
                            isConnected -> "Complete Overlay Setup"
                            status == ShizukuStatus.PERMISSION_REQUIRED -> "Grant Shizuku Permission"
                            status == ShizukuStatus.CONNECTING -> "Binding Shizuku Service…"
                            status == ShizukuStatus.STOPPED -> "Shizuku Service Not Running"
                            else -> "Shizuku App Required"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (allReady) {
                            "Shizuku, Volume Rocker Override, and Floating Overlay are active."
                        } else {
                            "Grant Shizuku, Display Over Apps, and Accessibility for full hardware volume override."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("refresh_status_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh status"
                    )
                }
            }

            OnboardingStepRow(
                label = "1. Shizuku Privileged Service",
                granted = isConnected,
                actionLabel = when (status) {
                    ShizukuStatus.PERMISSION_REQUIRED -> "Grant"
                    ShizukuStatus.CONNECTING -> "Binding…"
                    ShizukuStatus.CONNECTED -> "Active"
                    ShizukuStatus.STOPPED -> "Open Shizuku"
                    ShizukuStatus.NOT_INSTALLED -> "Open Shizuku"
                },
                actionEnabled = !isConnected && status != ShizukuStatus.CONNECTING,
                onAction = {
                    if (status == ShizukuStatus.PERMISSION_REQUIRED) onRequestShizuku() else onOpenShizuku()
                },
                testTag = "onboarding_shizuku_button"
            )

            OnboardingStepRow(
                label = "2. Display Over Other Apps",
                granted = overlayGranted,
                actionLabel = if (overlayGranted) "Granted" else "Allow",
                actionEnabled = !overlayGranted,
                onAction = onOpenOverlaySettings,
                testTag = "onboarding_overlay_button"
            )

            OnboardingStepRow(
                label = "3. Accessibility Volume Key Service",
                granted = accessibilityEnabled,
                actionLabel = if (accessibilityEnabled) "Enabled" else "Enable",
                actionEnabled = !accessibilityEnabled,
                onAction = onOpenAccessibilitySettings,
                testTag = "onboarding_accessibility_button"
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onOpenQuickMixer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("launch_floating_mixer_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Preview Floating Mixer")
                }

                if (!notificationsGranted) {
                    OutlinedButton(
                        onClick = onGrantNotifications,
                        modifier = Modifier.testTag("grant_notifications_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Alerts")
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingStepRow(
    label: String,
    granted: Boolean,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onAction,
                enabled = actionEnabled,
                modifier = Modifier.testTag(testTag)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun MasterMediaConsoleCard(
    state: SoundCraftUiState,
    onSetMasterVolume: (Int) -> Unit
) {
    val max = state.masterMaxVolume.coerceAtLeast(1)
    val fraction = (state.masterVolume.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    val pct = (fraction * 100).roundToInt()
    val anyPlaying = state.mixerItems.any { it.isPlaying }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Master media volume",
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Master Media Volume",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = outputDeviceIcon(state.currentCategory.code),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Active Output: ${state.currentCategory.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            LiveSpectrumWave(
                isPlaying = anyPlaying,
                level = fraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            )

            StudioSlider(
                value = fraction,
                onValueChange = { next ->
                    onSetMasterVolume((next * max).roundToInt())
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("master_volume_slider")
            )
        }
    }
}

@Composable
private fun AppMixerCard(
    item: AppMixerItemUi,
    shizukuConnected: Boolean,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleMultiSound: (Boolean) -> Unit,
    onOpenRoutePicker: () -> Unit,
    onReset: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val pct = (item.currentVolume * 100f).roundToInt()
    val muted = item.currentVolume <= 0.01f

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (item.isPlaying) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mixer_card_${item.packageName}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconBadge(
                    packageName = item.packageName,
                    contentDescription = item.appName,
                    size = 44.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.appName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (muted && shizukuConnected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                                        contentDescription = "Silenced",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "SILENCED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        } else if (item.isPlaying) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Playing",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = item.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.testTag("mute_button_${item.packageName}")
                ) {
                    Icon(
                        imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (muted) "Unmute ${item.appName}" else "Mute ${item.appName}",
                        tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(42.dp)
                )
            }

            StudioSlider(
                value = item.currentVolume,
                onValueChange = onVolumeChange,
                enabled = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_slider_${item.packageName}")
            )

            AnimatedVisibility(visible = muted && shizukuConnected) {
                Text(
                    text = "Silenced via system PLAY_AUDIO block (blocks SFX & native audio).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            AnimatedVisibility(visible = muted && !shizukuConnected) {
                Text(
                    text = "Connect Shizuku to enforce system-level silence for this app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            AnimatedVisibility(visible = !muted && !item.supportsVolumeControl && item.isActiveSession && shizukuConnected) {
                Text(
                    text = "Partial volume is ignored by native/AAudio players. Drag to 0% (Mute) to silence via system PLAY_AUDIO.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AssistChip(
                    onClick = onOpenRoutePicker,
                    label = {
                        Text(
                            text = item.routedDeviceName.ifBlank { "Route Output" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.SpeakerGroup,
                            contentDescription = "Choose audio output device",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = if (item.routedDeviceName.isNotBlank()) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("route_chip_${item.packageName}")
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = if (item.multiSoundEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Multi",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = item.multiSoundEnabled,
                            onCheckedChange = onToggleMultiSound,
                            colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.onPrimary),
                            modifier = Modifier.testTag("multisound_switch_${item.packageName}")
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = onReset,
                    modifier = Modifier.testTag("reset_button_${item.packageName}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset 100%")
                }
                if (onRemove != null) {
                    TextButton(
                        onClick = onRemove,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("remove_button_${item.packageName}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyMixerCard(onAddAppClick: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = "No Active Audio Streams Yet",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Play music or video in any app, or tap Add App to pre-configure Duolingo, Spotify, or games now.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onAddAppClick,
                modifier = Modifier.testTag("empty_add_app_button")
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Pre-Set an App")
            }
        }
    }
}
