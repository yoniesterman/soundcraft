package com.example.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.audio.ActiveAudioApp
import com.example.data.AppSettings
import com.example.data.OutputCategory
import com.example.data.PanelSide
import com.example.data.SavedAppConfig
import com.example.data.SoundPreferencesRepository
import com.example.diagnostics.CrashReporter
import com.example.shizuku.ShizukuAudioManager
import com.example.shizuku.ShizukuStatus
import com.example.ui.components.AppCatalogCache
import com.example.ui.components.AppIconBadge
import com.example.ui.components.StudioSlider
import com.example.ui.theme.SoundCraftTheme
import com.example.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class VolumeOverlayService : AccessibilityService(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var repository: SoundPreferencesRepository
    private lateinit var shizukuAudioManager: ShizukuAudioManager

    private val latestSettings = MutableStateFlow(AppSettings())
    private val latestSavedApps = MutableStateFlow<Map<String, SavedAppConfig>>(emptyMap())

    private var overlayView: ComposeView? = null
    private var currentSide: PanelSide = PanelSide.RIGHT

    private val dismissRunnable = Runnable {
        hideOverlay()
    }

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repository = SoundPreferencesRepository.getInstance(applicationContext)
        shizukuAudioManager = ShizukuAudioManager.getInstance(applicationContext)
        shizukuAudioManager.initialize()

        serviceScope.launch {
            repository.settingsFlow.collectLatest { settings ->
                latestSettings.value = settings
            }
        }
        serviceScope.launch {
            repository.savedAppsFlow.collectLatest { saved ->
                latestSavedApps.value = saved
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isServiceConnectedState.value = true
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        shizukuAudioManager.refreshState()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isBlank() || IGNORED_PACKAGES.contains(pkg) || pkg == applicationContext.packageName) {
            return
        }
        shizukuAudioManager.setForegroundPackage(pkg)
    }

    override fun onInterrupt() {
        hideOverlay()
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false
        }

        val settings = latestSettings.value
        val canDraw = Settings.canDrawOverlays(this)
        val shizukuReady = shizukuAudioManager.isConnected()

        // Never suppress standard Pixel volume controls when override is off, overlay missing, or Shizuku offline
        if (!settings.inAppVolumeIntercept || !canDraw || !shizukuReady) {
            return false
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            val delta = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1
            shizukuAudioManager.adjustMasterVolumeBy(delta)
            mainHandler.post { showOrResetOverlay() }
        }
        return true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SHOW_OVERLAY) {
            mainHandler.post { showOrResetOverlay() }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        hideOverlay()
        instance = null
        isServiceConnectedState.value = false
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        serviceScope.cancel()
        super.onDestroy()
    }

    fun showOverlayExternal() {
        mainHandler.post { showOrResetOverlay() }
    }

    private fun resetDismissTimer() {
        mainHandler.removeCallbacks(dismissRunnable)
        mainHandler.postDelayed(dismissRunnable, AUTO_DISMISS_MS)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOrResetOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        val side = latestSettings.value.panelSide

        if (overlayView != null && currentSide == side) {
            resetDismissTimer()
            return
        }

        if (overlayView != null) {
            hideOverlay()
        }

        currentSide = side
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_VERTICAL or if (side == PanelSide.RIGHT) Gravity.END else Gravity.START
            x = (12 * resources.displayMetrics.density).toInt()
        }

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@VolumeOverlayService)
            setViewTreeSavedStateRegistryOwner(this@VolumeOverlayService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setOnTouchListener { _, motionEvent ->
                if (motionEvent.action == MotionEvent.ACTION_OUTSIDE) {
                    hideOverlay()
                    true
                } else {
                    resetDismissTimer()
                    false
                }
            }
            setContent {
                val settings by latestSettings.collectAsState()
                val savedMap by latestSavedApps.collectAsState()
                val activeApps by shizukuAudioManager.activeApps.collectAsState()
                val foregroundPkg by shizukuAudioManager.foregroundPackage.collectAsState()
                val masterVol by shizukuAudioManager.masterVolume.collectAsState()
                val masterMax by shizukuAudioManager.masterMaxVolume.collectAsState()
                val category by shizukuAudioManager.currentOutputCategory.collectAsState()
                val shizukuStatus by shizukuAudioManager.status.collectAsState()

                val darkTheme = resolveDarkTheme(settings.themeMode)
                SoundCraftTheme(darkTheme = darkTheme, dynamicColor = settings.dynamicColorEnabled) {
                    OverlaySideMixerCard(
                        side = settings.panelSide,
                        foregroundPackage = foregroundPkg,
                        activeApps = activeApps,
                        savedApps = savedMap,
                        category = category,
                        perCategoryEnabled = settings.perOutputCategoryEnabled,
                        shizukuStatus = shizukuStatus,
                        masterVol = masterVol,
                        masterMax = masterMax,
                        onAppVolumeChange = { pkg, vol ->
                            resetDismissTimer()
                            shizukuAudioManager.setAppVolume(pkg, vol)
                        },
                        onMasterVolumeChange = { idx ->
                            resetDismissTimer()
                            shizukuAudioManager.setMasterVolume(idx)
                        },
                        onDismiss = { hideOverlay() }
                    )
                }
            }
        }

        try {
            windowManager.addView(composeView, params)
            overlayView = composeView
            resetDismissTimer()
        } catch (t: Throwable) {
            CrashReporter.recordNonFatal(applicationContext, t, TAG)
        }
    }

    private fun hideOverlay() {
        mainHandler.removeCallbacks(dismissRunnable)
        val view = overlayView ?: return
        overlayView = null
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Throwable) {
        }
    }

    @Composable
    private fun OverlaySideMixerCard(
        side: PanelSide,
        foregroundPackage: String?,
        activeApps: List<ActiveAudioApp>,
        savedApps: Map<String, SavedAppConfig>,
        category: OutputCategory,
        perCategoryEnabled: Boolean,
        shizukuStatus: ShizukuStatus,
        masterVol: Int,
        masterMax: Int,
        onAppVolumeChange: (String, Float) -> Unit,
        onMasterVolumeChange: (Int) -> Unit,
        onDismiss: () -> Unit
    ) {
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { visible = true }

        val topPackage = foregroundPackage
            ?: activeApps.firstOrNull { it.playerState == 2 }?.packageName
            ?: activeApps.firstOrNull()?.packageName

        val topActive = topPackage?.let { pkg -> activeApps.firstOrNull { it.packageName == pkg } }
        val topSaved = topPackage?.let { savedApps[it] }
        val topVolume = topSaved?.volumeFor(category, perCategoryEnabled)
            ?: topActive?.volumeMultiplier
            ?: 1.0f

        val backgroundActive = activeApps.filter { it.packageName != topPackage }.take(4)

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = {
                if (side == PanelSide.RIGHT) it / 2 else -it / 2
            })
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 10.dp,
                shadowElevation = 16.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(min = 264.dp, max = 308.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SoundCraft",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (shizukuStatus == ShizukuStatus.CONNECTED) {
                                    category.label
                                } else {
                                    "Master Mode"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close volume panel"
                            )
                        }
                    }

                    if (topPackage != null) {
                        val topName = AppCatalogCache.getAppLabel(this@VolumeOverlayService, topPackage)
                        val pct = (topVolume * 100f).roundToInt()
                        val muted = topVolume <= 0.01f

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppIconBadge(
                                        packageName = topPackage,
                                        contentDescription = topName,
                                        size = 32.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = topName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.BookmarkAdded,
                                                contentDescription = "Saved",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (topSaved != null) "Pinned • Foreground" else "Foreground App",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            onAppVolumeChange(topPackage, if (muted) 1.0f else 0.0f)
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = if (muted) "Unmute $topName" else "Mute $topName",
                                            tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StudioSlider(
                                        value = topVolume,
                                        onValueChange = { onAppVolumeChange(topPackage, it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "$pct%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(36.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (backgroundActive.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(backgroundActive, key = { it.packageName }) { item ->
                                val name = AppCatalogCache.getAppLabel(this@VolumeOverlayService, item.packageName)
                                val vol = savedApps[item.packageName]?.volumeFor(category, perCategoryEnabled)
                                    ?: item.volumeMultiplier
                                val pct = (vol * 100f).roundToInt()
                                val muted = vol <= 0.01f

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            AppIconBadge(
                                                packageName = item.packageName,
                                                contentDescription = name,
                                                size = 24.dp
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { onAppVolumeChange(item.packageName, if (muted) 1f else 0f) }
                                            ) {
                                                Icon(
                                                    imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                                    contentDescription = "Mute $name",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            Text(
                                                text = "$pct%",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.width(32.dp)
                                            )
                                        }
                                        StudioSlider(
                                            value = vol,
                                            onValueChange = { onAppVolumeChange(item.packageName, it) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(26.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    val safeMax = masterMax.coerceAtLeast(1)
                    val masterFraction = (masterVol.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Master Media",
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
                                text = "${(masterFraction * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        StudioSlider(
                            value = masterFraction,
                            onValueChange = { next -> onMasterVolumeChange((next * safeMax).roundToInt()) },
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "VolumeOverlayService"
        private const val AUTO_DISMISS_MS = 3_000L
        const val ACTION_SHOW_OVERLAY = "com.example.action.SHOW_VOLUME_OVERLAY"

        private val IGNORED_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.inputmethod.latin",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher"
        )

        @Volatile
        private var instance: VolumeOverlayService? = null

        val isServiceConnectedState = MutableStateFlow(false)

        fun isRunning(): Boolean = instance != null

        fun showIfActive(): Boolean {
            val svc = instance ?: return false
            svc.showOverlayExternal()
            return true
        }
    }
}
