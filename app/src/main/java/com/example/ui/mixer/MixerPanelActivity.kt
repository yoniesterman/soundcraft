package com.example.ui.mixer

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PanelSide
import com.example.shizuku.ShizukuAudioManager
import com.example.shizuku.ShizukuStatus
import com.example.ui.AppMixerItemUi
import com.example.ui.SoundCraftUiState
import com.example.ui.SoundCraftViewModel
import com.example.ui.components.AppIconBadge
import com.example.ui.components.DeviceRoutingSheet
import com.example.ui.components.StudioSlider
import com.example.ui.theme.SoundCraftTheme
import com.example.ui.theme.resolveDarkTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class MixerPanelActivity : ComponentActivity() {

    private val viewModel: SoundCraftViewModel by viewModels()
    private val lastInteractionTick = mutableLongStateOf(System.currentTimeMillis())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.refreshAll()

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val interactionMs by lastInteractionTick

            LaunchedEffect(interactionMs) {
                delay(AUTO_DISMISS_MS)
                finish()
            }

            val darkTheme = resolveDarkTheme(state.settings.themeMode)

            SoundCraftTheme(darkTheme = darkTheme, dynamicColor = state.settings.dynamicColorEnabled) {
                FloatingMixerPanelOverlay(
                    state = state,
                    onInteraction = { lastInteractionTick.longValue = System.currentTimeMillis() },
                    onSetAppVolume = { pkg, vol ->
                        lastInteractionTick.longValue = System.currentTimeMillis()
                        viewModel.setAppVolume(pkg, vol)
                    },
                    onSetMasterVolume = { idx ->
                        lastInteractionTick.longValue = System.currentTimeMillis()
                        viewModel.setMasterVolume(idx)
                    },
                    onSetAppOutputDevice = { pkg, dev ->
                        lastInteractionTick.longValue = System.currentTimeMillis()
                        viewModel.setAppOutputDevice(pkg, dev)
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val manager = ShizukuAudioManager.getInstance(applicationContext)
        if (!manager.isConnected()) {
            return super.onKeyDown(keyCode, event)
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                lastInteractionTick.longValue = System.currentTimeMillis()
                manager.adjustMasterVolumeBy(1)
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                lastInteractionTick.longValue = System.currentTimeMillis()
                manager.adjustMasterVolumeBy(-1)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    companion object {
        private const val AUTO_DISMISS_MS = 3_000L
    }
}

@Composable
private fun FloatingMixerPanelOverlay(
    state: SoundCraftUiState,
    onInteraction: () -> Unit,
    onSetAppVolume: (String, Float) -> Unit,
    onSetMasterVolume: (Int) -> Unit,
    onSetAppOutputDevice: (String, com.example.audio.OutputAudioDevice?) -> Unit,
    onDismiss: () -> Unit
) {
    val isRight = state.settings.panelSide == PanelSide.RIGHT
    var visible by remember { mutableStateOf(false) }
    var routingTarget by remember { mutableStateOf<AppMixerItemUi?>(null) }

    LaunchedEffect(Unit) {
        visible = true
    }

    val spotlightApp = state.mixerItems.firstOrNull { it.isPlaying }
        ?: state.mixerItems.firstOrNull()
    val backgroundApps = state.mixerItems
        .filter { it.packageName != spotlightApp?.packageName && (it.isActiveSession || it.savedConfig != null) }
        .take(4)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 24.dp),
        contentAlignment = if (isRight) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { if (isRight) it / 2 else -it / 2 })
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 10.dp,
                shadowElevation = 16.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .widthIn(min = 276.dp, max = 332.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onInteraction
                    )
                    .testTag("floating_mixer_panel")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SoundCraft Mixer",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (state.shizukuStatus == ShizukuStatus.CONNECTED) {
                                    state.currentCategory.label
                                } else {
                                    "Master Mode (Shizuku offline)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_floating_mixer")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close mixer"
                            )
                        }
                    }

                    if (spotlightApp != null) {
                        SpotlightAppSliderCard(
                            item = spotlightApp,
                            onVolumeChange = { onSetAppVolume(spotlightApp.packageName, it) },
                            onToggleMute = {
                                val next = if (spotlightApp.currentVolume > 0.01f) 0f else 1f
                                onSetAppVolume(spotlightApp.packageName, next)
                            },
                            onOpenRouting = {
                                onInteraction()
                                routingTarget = spotlightApp
                            }
                        )
                    }

                    if (backgroundApps.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(backgroundApps, key = { it.packageName }) { item ->
                                CompactBackgroundSliderRow(
                                    item = item,
                                    onVolumeChange = { onSetAppVolume(item.packageName, it) },
                                    onToggleMute = {
                                        val next = if (item.currentVolume > 0.01f) 0f else 1f
                                        onSetAppVolume(item.packageName, next)
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    MasterBottomSlider(
                        masterVolume = state.masterVolume,
                        masterMax = state.masterMaxVolume,
                        onSetMasterVolume = onSetMasterVolume
                    )
                }
            }
        }
    }

    routingTarget?.let { target ->
        DeviceRoutingSheet(
            appName = target.appName,
            currentDeviceId = target.routedDeviceId,
            devices = state.outputDevices,
            onSelectDevice = { dev ->
                onSetAppOutputDevice(target.packageName, dev)
                routingTarget = null
            },
            onDismiss = { routingTarget = null }
        )
    }
}

@Composable
private fun SpotlightAppSliderCard(
    item: AppMixerItemUi,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onOpenRouting: () -> Unit
) {
    val pct = (item.currentVolume * 100f).roundToInt()
    val muted = item.currentVolume <= 0.01f

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdded,
                            contentDescription = "Saved level",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (item.isPlaying) "Playing • Pinned" else "Pinned Level",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = onOpenRouting) {
                    Icon(
                        imageVector = Icons.Rounded.SpeakerGroup,
                        contentDescription = "Output route",
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
                IconButton(onClick = onToggleMute) {
                    Icon(
                        imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (muted) "Unmute" else "Mute",
                        tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                StudioSlider(
                    value = item.currentVolume,
                    onValueChange = onVolumeChange,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(38.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactBackgroundSliderRow(
    item: AppMixerItemUi,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    val pct = (item.currentVolume * 100f).roundToInt()
    val muted = item.currentVolume <= 0.01f

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconBadge(
                    packageName = item.packageName,
                    contentDescription = item.appName,
                    size = 28.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.appName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onToggleMute) {
                    Icon(
                        imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (muted) "Unmute ${item.appName}" else "Mute ${item.appName}",
                        tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(34.dp)
                )
            }
            StudioSlider(
                value = item.currentVolume,
                onValueChange = onVolumeChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            )
        }
    }
}

@Composable
private fun MasterBottomSlider(
    masterVolume: Int,
    masterMax: Int,
    onSetMasterVolume: (Int) -> Unit
) {
    val safeMax = masterMax.coerceAtLeast(1)
    val fraction = (masterVolume.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
    val pct = (fraction * 100f).roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = "Master media volume",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Master Media",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        StudioSlider(
            value = fraction,
            onValueChange = { next -> onSetMasterVolume((next * safeMax).roundToInt()) },
            accentColor = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
