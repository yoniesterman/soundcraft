package com.example.ui.mixer

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.audio.OutputAudioDevice
import com.example.data.PanelSide
import com.example.shizuku.ShizukuAudioManager
import com.example.ui.AppMixerItemUi
import com.example.ui.SoundCraftUiState
import com.example.ui.SoundCraftViewModel
import com.example.ui.components.DeviceRoutingSheet
import com.example.ui.components.FloatingVolumeOverlayCard
import com.example.ui.components.OverlayAppRowModel
import com.example.ui.theme.SoundCraftTheme
import com.example.ui.theme.resolveDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
            var panelVisible by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()

            fun dismissWithAnimation() {
                if (!panelVisible) {
                    finish()
                    return
                }
                panelVisible = false
                scope.launch {
                    delay(EXIT_ANIM_MS)
                    finish()
                }
            }

            LaunchedEffect(Unit) {
                panelVisible = true
            }

            LaunchedEffect(interactionMs, panelVisible) {
                if (panelVisible) {
                    delay(AUTO_DISMISS_MS)
                    dismissWithAnimation()
                }
            }

            val darkTheme = resolveDarkTheme(state.settings.themeMode)

            SoundCraftTheme(darkTheme = darkTheme, dynamicColor = state.settings.dynamicColorEnabled) {
                FloatingMixerPanelOverlay(
                    visible = panelVisible,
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
                    onSetCallVolume = { idx ->
                        lastInteractionTick.longValue = System.currentTimeMillis()
                        viewModel.setCallVolume(idx)
                    },
                    onSetAppOutputDevice = { pkg, dev ->
                        lastInteractionTick.longValue = System.currentTimeMillis()
                        viewModel.setAppOutputDevice(pkg, dev)
                    },
                    onDismiss = { dismissWithAnimation() }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val manager = ShizukuAudioManager.getInstance(applicationContext)
        if (!manager.isConnected() || manager.isCallOrRingActive()) {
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
        private const val AUTO_DISMISS_MS = 4_000L
        private const val EXIT_ANIM_MS = 190L
    }
}

@Composable
private fun FloatingMixerPanelOverlay(
    visible: Boolean,
    state: SoundCraftUiState,
    onInteraction: () -> Unit,
    onSetAppVolume: (String, Float) -> Unit,
    onSetMasterVolume: (Int) -> Unit,
    onSetCallVolume: (Int) -> Unit,
    onSetAppOutputDevice: (String, OutputAudioDevice?) -> Unit,
    onDismiss: () -> Unit
) {
    val isRight = state.settings.panelSide == PanelSide.RIGHT
    var routingTarget by remember { mutableStateOf<AppMixerItemUi?>(null) }

    val spotlightItem = state.mixerItems.firstOrNull { it.isPlaying }
        ?: state.mixerItems.firstOrNull()
    val backgroundModels = remember(state.mixerItems, spotlightItem) {
        state.mixerItems
            .filter { it.packageName != spotlightItem?.packageName && (it.isActiveSession || it.savedConfig != null) }
            .take(6)
            .map { it.toOverlayModel() }
    }
    val spotlightModel = remember(spotlightItem) {
        spotlightItem?.toOverlayModel()
    }

    val scrimColor by animateColorAsState(
        targetValue = if (visible) Color.Black.copy(alpha = 0.28f) else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "overlay_scrim"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scrimColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 24.dp),
        contentAlignment = if (isRight) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        FloatingVolumeOverlayCard(
            visible = visible,
            side = state.settings.panelSide,
            category = state.currentCategory,
            shizukuStatus = state.shizukuStatus,
            spotlightApp = spotlightModel,
            backgroundApps = backgroundModels,
            outputDevices = state.outputDevices,
            masterVolume = state.masterVolume,
            masterMax = state.masterMaxVolume,
            isInCall = state.isInCall,
            callVolume = state.callVolume,
            callMax = state.callMaxVolume,
            onInteraction = onInteraction,
            onAppVolumeChange = onSetAppVolume,
            onMasterVolumeChange = onSetMasterVolume,
            onCallVolumeChange = onSetCallVolume,
            onSetAppOutputDevice = onSetAppOutputDevice,
            onOpenFullRouting = { model ->
                onInteraction()
                routingTarget = state.mixerItems.firstOrNull { it.packageName == model.packageName }
            },
            onDismiss = onDismiss
        )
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

private fun AppMixerItemUi.toOverlayModel() = OverlayAppRowModel(
    packageName = packageName,
    appName = appName,
    volume = currentVolume,
    isPlaying = isPlaying,
    isPinned = savedConfig != null,
    routedDeviceId = routedDeviceId,
    routedDeviceName = routedDeviceName
)
