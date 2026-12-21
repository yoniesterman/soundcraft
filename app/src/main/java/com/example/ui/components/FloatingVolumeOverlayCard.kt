package com.example.ui.components

import android.media.AudioDeviceInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.OutputAudioDevice
import com.example.data.OutputCategory
import com.example.data.PanelSide
import com.example.shizuku.ShizukuStatus
import kotlin.math.roundToInt

data class OverlayAppRowModel(
    val packageName: String,
    val appName: String,
    val volume: Float,
    val isPlaying: Boolean,
    val isPinned: Boolean,
    val routedDeviceId: Int,
    val routedDeviceName: String
)

/**
 * Shared floating volume rocker panel used by both [com.example.service.VolumeOverlayService]
 * and [com.example.ui.mixer.MixerPanelActivity] for consistent animations and controls.
 */
@Composable
fun FloatingVolumeOverlayCard(
    visible: Boolean,
    side: PanelSide,
    category: OutputCategory,
    shizukuStatus: ShizukuStatus,
    spotlightApp: OverlayAppRowModel?,
    backgroundApps: List<OverlayAppRowModel>,
    outputDevices: List<OutputAudioDevice>,
    masterVolume: Int,
    masterMax: Int,
    isInCall: Boolean = false,
    callVolume: Int = 5,
    callMax: Int = 7,
    onInteraction: () -> Unit,
    onAppVolumeChange: (String, Float) -> Unit,
    onMasterVolumeChange: (Int) -> Unit,
    onCallVolumeChange: (Int) -> Unit = {},
    onSetAppOutputDevice: (String, OutputAudioDevice?) -> Unit,
    onOpenFullRouting: ((OverlayAppRowModel) -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRight = side == PanelSide.RIGHT
    var backgroundExpanded by remember { mutableStateOf(false) }

    val prioritizedDevices = remember(outputDevices) {
        outputDevices.sortedWith(
            compareBy<OutputAudioDevice> {
                when (it.category) {
                    OutputAudioDevice.CATEGORY_BLUETOOTH -> 0
                    OutputAudioDevice.CATEGORY_WIRED_USB -> 1
                    else -> 2
                }
            }.thenBy { it.productName.lowercase() }
        )
    }

    val panelBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
            MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
        )
    )

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(
            animationSpec = spring(
                dampingRatio = 0.80f,
                stiffness = Spring.StiffnessMediumLow
            ),
            initialOffsetX = { if (isRight) (it * 0.55f).roundToInt() else -(it * 0.55f).roundToInt() }
        ) + scaleIn(
            initialScale = 0.94f,
            animationSpec = spring(
                dampingRatio = 0.82f,
                stiffness = Spring.StiffnessMediumLow
            )
        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
        exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = 170),
            targetOffsetX = { if (isRight) (it * 0.45f).roundToInt() else -(it * 0.45f).roundToInt() }
        ) + scaleOut(
            targetScale = 0.95f,
            animationSpec = tween(durationMillis = 160)
        ) + fadeOut(animationSpec = tween(durationMillis = 140)),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            tonalElevation = 10.dp,
            shadowElevation = 18.dp,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
            ),
            modifier = Modifier
                .widthIn(min = 280.dp, max = 336.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(panelBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onInteraction
                )
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = 0.82f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .testTag("floating_mixer_panel")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OverlayHeaderBar(
                    category = category,
                    shizukuConnected = shizukuStatus == ShizukuStatus.CONNECTED,
                    onDismiss = onDismiss
                )

                if (spotlightApp != null) {
                    SpotlightAppSection(
                        item = spotlightApp,
                        shizukuConnected = shizukuStatus == ShizukuStatus.CONNECTED,
                        onVolumeChange = { vol ->
                            onInteraction()
                            onAppVolumeChange(spotlightApp.packageName, vol)
                        },
                        onToggleMute = {
                            onInteraction()
                            val next = if (spotlightApp.volume > 0.01f) 0f else 1f
                            onAppVolumeChange(spotlightApp.packageName, next)
                        }
                    )

                    if (prioritizedDevices.isNotEmpty()) {
                        QuickRoutingChipStrip(
                            targetApp = spotlightApp,
                            devices = prioritizedDevices,
                            onSelectDevice = { dev ->
                                onInteraction()
                                onSetAppOutputDevice(spotlightApp.packageName, dev)
                            },
                            onOpenMore = onOpenFullRouting?.let { cb ->
                                {
                                    onInteraction()
                                    cb(spotlightApp)
                                }
                            }
                        )
                    }
                }

                if (backgroundApps.isNotEmpty()) {
                    CollapsibleBackgroundAppsSection(
                        apps = backgroundApps,
                        expanded = backgroundExpanded,
                        onToggleExpanded = {
                            onInteraction()
                            backgroundExpanded = !backgroundExpanded
                        },
                        onAppVolumeChange = { pkg, vol ->
                            onInteraction()
                            onAppVolumeChange(pkg, vol)
                        }
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )

                AnimatedVisibility(
                    visible = isInCall,
                    enter = expandVertically(
                        animationSpec = spring(
                            dampingRatio = 0.82f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                    exit = shrinkVertically(animationSpec = tween(durationMillis = 160)) +
                        fadeOut(animationSpec = tween(durationMillis = 120))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CallVolumeSection(
                            callVolume = callVolume,
                            callMax = callMax,
                            onSetCallVolume = { next ->
                                onInteraction()
                                onCallVolumeChange(next)
                            }
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                    }
                }

                MasterVolumeFooter(
                    masterVolume = masterVolume,
                    masterMax = masterMax,
                    onSetMasterVolume = { next ->
                        onInteraction()
                        onMasterVolumeChange(next)
                    }
                )
            }
        }
    }
}

@Composable
private fun SoundCraftMiniMark(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    Canvas(modifier = modifier) {
        val barHeights = floatArrayOf(0.45f, 0.78f, 1.0f, 0.78f, 0.45f)
        val count = barHeights.size
        val gap = size.width * 0.09f
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        for (i in barHeights.indices) {
            val h = (size.height * barHeights[i]).coerceAtLeast(barWidth)
            val x = i * (barWidth + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = if (i == 1 || i == 3) primary else onSurface,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
private fun OverlayHeaderBar(
    category: OutputCategory,
    shizukuConnected: Boolean,
    onDismiss: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                SoundCraftMiniMark(
                    modifier = Modifier.size(width = 18.dp, height = 16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "SoundCraft",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (shizukuConnected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            }
                        )
                )
                Text(
                    text = if (shizukuConnected) category.label else "Master Mode",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("close_floating_mixer")
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close volume panel",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SpotlightAppSection(
    item: OverlayAppRowModel,
    shizukuConnected: Boolean,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    val pct = (item.volume * 100f).roundToInt()
    val muted = item.volume <= 0.01f

    val containerColor by animateColorAsState(
        targetValue = if (muted) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.34f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
        },
        animationSpec = tween(durationMillis = 200),
        label = "spotlight_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (muted) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
        },
        animationSpec = tween(durationMillis = 200),
        label = "spotlight_border"
    )
    val accentColor by animateColorAsState(
        targetValue = if (muted) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(durationMillis = 180),
        label = "spotlight_accent"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconBadge(
                    packageName = item.packageName,
                    contentDescription = item.appName,
                    size = 36.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.appName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            muted && shizukuConnected -> "Silenced • PLAY_AUDIO"
                            muted -> "Muted"
                            item.routedDeviceName.isNotBlank() -> item.routedDeviceName
                            item.isPlaying -> "Playing now"
                            item.isPinned -> "Pinned level"
                            else -> "Foreground app"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.testTag("overlay_mute_spotlight")
                ) {
                    AnimatedContent(
                        targetState = muted,
                        transitionSpec = {
                            (fadeIn(tween(150)) + scaleIn(initialScale = 0.8f)) togetherWith
                                (fadeOut(tween(120)) + scaleOut(targetScale = 0.8f))
                        },
                        label = "spotlight_mute_icon"
                    ) { isMuted ->
                        Icon(
                            imageVector = if (isMuted) {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = if (isMuted) "Unmute ${item.appName}" else "Mute ${item.appName}",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                StudioSlider(
                    value = item.volume,
                    onValueChange = onVolumeChange,
                    accentColor = accentColor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("overlay_spotlight_slider")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    modifier = Modifier.width(38.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickRoutingChipStrip(
    targetApp: OverlayAppRowModel,
    devices: List<OutputAudioDevice>,
    onSelectDevice: (OutputAudioDevice?) -> Unit,
    onOpenMore: (() -> Unit)?
) {
    val hasBluetooth = remember(devices) {
        devices.any { it.category == OutputAudioDevice.CATEGORY_BLUETOOTH }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 2.dp)
        ) {
            Icon(
                imageVector = if (hasBluetooth) Icons.Rounded.Bluetooth else Icons.Rounded.SpeakerGroup,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "Route ${targetApp.appName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onOpenMore != null) {
                Text(
                    text = "All",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenMore)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("overlay_open_full_routing")
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("overlay_routing_chips_row")
        ) {
            item(key = "route_auto") {
                QuickRouteChip(
                    label = "Auto",
                    selected = targetApp.routedDeviceId == -1,
                    icon = Icons.Rounded.SpeakerGroup,
                    onClick = { onSelectDevice(null) },
                    testTag = "overlay_route_auto"
                )
            }
            items(
                items = devices,
                key = { "${it.id}_${it.type}_${it.address}" }
            ) { device ->
                val shortLabel = remember(device.productName, device.type) {
                    when (device.type) {
                        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
                        else -> device.productName.take(16)
                    }
                }
                QuickRouteChip(
                    label = shortLabel,
                    selected = targetApp.routedDeviceId == device.id,
                    icon = outputDeviceIconForType(device.type),
                    onClick = { onSelectDevice(device) },
                    testTag = "overlay_route_${device.id}"
                )
            }
        }
    }
}

@Composable
private fun QuickRouteChip(
    label: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    testTag: String
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
        },
        animationSpec = tween(durationMillis = 180),
        label = "chip_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 180),
        label = "chip_fg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(durationMillis = 180),
        label = "chip_border"
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CollapsibleBackgroundAppsSection(
    apps: List<OverlayAppRowModel>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onAppVolumeChange: (String, Float) -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(
            dampingRatio = 0.75f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bg_chevron"
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggleExpanded)
                .testTag("overlay_toggle_background_apps")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    apps.take(3).forEach { app ->
                        AppIconBadge(
                            packageName = app.packageName,
                            contentDescription = app.appName,
                            size = 18.dp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Other apps (${apps.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse other apps" else "Expand other apps",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRotation)
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 160)
            ) + fadeOut(animationSpec = tween(durationMillis = 120))
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 196.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(apps, key = { it.packageName }) { item ->
                    BackgroundOverlayAppRow(
                        item = item,
                        onVolumeChange = { vol -> onAppVolumeChange(item.packageName, vol) },
                        onToggleMute = {
                            val next = if (item.volume > 0.01f) 0f else 1f
                            onAppVolumeChange(item.packageName, next)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BackgroundOverlayAppRow(
    item: OverlayAppRowModel,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    val pct = (item.volume * 100f).roundToInt()
    val muted = item.volume <= 0.01f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconBadge(
                    packageName = item.packageName,
                    contentDescription = item.appName,
                    size = 24.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.appName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.testTag("overlay_mute_${item.packageName}")
                ) {
                    Icon(
                        imageVector = if (muted) {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = if (muted) "Unmute ${item.appName}" else "Mute ${item.appName}",
                        tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(34.dp)
                )
            }
            StudioSlider(
                value = item.volume,
                onValueChange = onVolumeChange,
                accentColor = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            )
        }
    }
}

@Composable
private fun CallVolumeSection(
    callVolume: Int,
    callMax: Int,
    onSetCallVolume: (Int) -> Unit
) {
    val safeMax = callMax.coerceAtLeast(1)
    val targetFraction = (callVolume.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = 0.90f,
            stiffness = Spring.StiffnessHigh
        ),
        label = "call_slider_anim"
    )
    val pct = (targetFraction * 100f).roundToInt()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = "Call volume",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Call Volume",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            StudioSlider(
                value = animatedFraction,
                onValueChange = { next -> onSetCallVolume((next * safeMax).roundToInt()) },
                accentColor = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("overlay_call_slider")
            )
        }
    }
}

@Composable
private fun MasterVolumeFooter(
    masterVolume: Int,
    masterMax: Int,
    onSetMasterVolume: (Int) -> Unit
) {
    val safeMax = masterMax.coerceAtLeast(1)
    val targetFraction = (masterVolume.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = 0.90f,
            stiffness = Spring.StiffnessHigh
        ),
        label = "master_slider_anim"
    )
    val pct = (targetFraction * 100f).roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = if (masterVolume == 0) {
                    Icons.AutoMirrored.Rounded.VolumeOff
                } else {
                    Icons.AutoMirrored.Rounded.VolumeUp
                },
                contentDescription = "Master media volume",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Master Media",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        StudioSlider(
            value = animatedFraction,
            onValueChange = { next -> onSetMasterVolume((next * safeMax).roundToInt()) },
            accentColor = MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("overlay_master_slider")
        )
    }
}
