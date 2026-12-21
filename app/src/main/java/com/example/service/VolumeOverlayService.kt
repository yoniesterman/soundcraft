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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.data.AppSettings
import com.example.data.PanelSide
import com.example.data.SavedAppConfig
import com.example.data.SoundPreferencesRepository
import com.example.diagnostics.CrashReporter
import com.example.shizuku.ShizukuAudioManager
import com.example.ui.components.AppCatalogCache
import com.example.ui.components.FloatingVolumeOverlayCard
import com.example.ui.components.OverlayAppRowModel
import com.example.ui.theme.SoundCraftTheme
import com.example.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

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
    private val overlayVisible = MutableStateFlow(false)

    private var overlayView: ComposeView? = null
    private var currentSide: PanelSide = PanelSide.RIGHT

    private val dismissRunnable = Runnable {
        hideOverlay(animated = true)
    }

    private val detachRunnable = Runnable {
        detachOverlayImmediate()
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

        // Never suppress standard Pixel volume controls when override is off, overlay missing, Shizuku offline,
        // or during an active call/VoIP/ringtone/call screening so speakerphone call volume works natively
        if (!settings.inAppVolumeIntercept || !canDraw || !shizukuReady || shizukuAudioManager.isCallOrRingActive()) {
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
        hideOverlay(animated = false)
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
            mainHandler.removeCallbacks(detachRunnable)
            overlayVisible.value = true
            resetDismissTimer()
            return
        }

        if (overlayView != null) {
            hideOverlay(animated = false)
        }

        currentSide = side
        overlayVisible.value = false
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
                    hideOverlay(animated = true)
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
                val outputDevices by shizukuAudioManager.outputDevices.collectAsState()
                val activeBtName by shizukuAudioManager.activeBluetoothDeviceName.collectAsState()
                val foregroundPkg by shizukuAudioManager.foregroundPackage.collectAsState()
                val masterVol by shizukuAudioManager.masterVolume.collectAsState()
                val masterMax by shizukuAudioManager.masterMaxVolume.collectAsState()
                val callVol by shizukuAudioManager.callVolume.collectAsState()
                val callMax by shizukuAudioManager.callMaxVolume.collectAsState()
                val isInCall by shizukuAudioManager.isInCall.collectAsState()
                val category by shizukuAudioManager.currentOutputCategory.collectAsState()
                val shizukuStatus by shizukuAudioManager.status.collectAsState()
                val isVisible by overlayVisible.collectAsState()

                LaunchedEffect(Unit) {
                    overlayVisible.value = true
                }

                val perCategory = settings.perOutputCategoryEnabled
                val mergedModels = remember(activeApps, savedMap, category, perCategory, activeBtName, foregroundPkg) {
                    val map = LinkedHashMap<String, OverlayAppRowModel>()
                    for (active in activeApps) {
                        val saved = savedMap[active.packageName]
                        val vol = saved?.volumeFor(category, perCategory, activeBtName) ?: active.volumeMultiplier
                        map[active.packageName] = OverlayAppRowModel(
                            packageName = active.packageName,
                            appName = AppCatalogCache.getAppLabel(this@VolumeOverlayService, active.packageName),
                            volume = vol,
                            isPlaying = active.playerState == 2,
                            isPinned = saved != null,
                            routedDeviceId = if (active.routedDeviceId != -1) active.routedDeviceId else saved?.outputRoute?.deviceId ?: -1,
                            routedDeviceName = active.routedDeviceName.ifBlank { saved?.outputRoute?.deviceName.orEmpty() }
                        )
                    }
                    for ((pkg, saved) in savedMap) {
                        if (!map.containsKey(pkg)) {
                            map[pkg] = OverlayAppRowModel(
                                packageName = pkg,
                                appName = AppCatalogCache.getAppLabel(this@VolumeOverlayService, pkg),
                                volume = saved.volumeFor(category, perCategory, activeBtName),
                                isPlaying = false,
                                isPinned = true,
                                routedDeviceId = saved.outputRoute?.deviceId ?: -1,
                                routedDeviceName = saved.outputRoute?.deviceName.orEmpty()
                            )
                        }
                    }
                    val fg = foregroundPkg
                    if (!fg.isNullOrBlank() && !map.containsKey(fg)) {
                        map[fg] = OverlayAppRowModel(
                            packageName = fg,
                            appName = AppCatalogCache.getAppLabel(this@VolumeOverlayService, fg),
                            volume = 1.0f,
                            isPlaying = false,
                            isPinned = false,
                            routedDeviceId = -1,
                            routedDeviceName = ""
                        )
                    }
                    map.values.toList()
                }

                val topPackage = foregroundPkg
                    ?: activeApps.firstOrNull { it.playerState == 2 }?.packageName
                    ?: activeApps.firstOrNull()?.packageName
                    ?: mergedModels.firstOrNull()?.packageName

                val spotlightModel = topPackage?.let { pkg -> mergedModels.firstOrNull { it.packageName == pkg } }
                val backgroundModels = remember(mergedModels, topPackage) {
                    mergedModels
                        .filter { it.packageName != topPackage }
                        .sortedWith(compareByDescending<OverlayAppRowModel> { it.isPlaying }.thenBy { it.appName.lowercase() })
                        .take(6)
                }

                val darkTheme = resolveDarkTheme(settings.themeMode)
                SoundCraftTheme(darkTheme = darkTheme, dynamicColor = settings.dynamicColorEnabled) {
                    FloatingVolumeOverlayCard(
                        visible = isVisible,
                        side = settings.panelSide,
                        category = category,
                        shizukuStatus = shizukuStatus,
                        spotlightApp = spotlightModel,
                        backgroundApps = backgroundModels,
                        outputDevices = outputDevices,
                        masterVolume = masterVol,
                        masterMax = masterMax,
                        isInCall = isInCall,
                        callVolume = callVol,
                        callMax = callMax,
                        onInteraction = { resetDismissTimer() },
                        onAppVolumeChange = { pkg, vol ->
                            resetDismissTimer()
                            shizukuAudioManager.setAppVolume(pkg, vol)
                        },
                        onMasterVolumeChange = { idx ->
                            resetDismissTimer()
                            shizukuAudioManager.setMasterVolume(idx)
                        },
                        onCallVolumeChange = { idx ->
                            resetDismissTimer()
                            shizukuAudioManager.setCallVolume(idx)
                        },
                        onSetAppOutputDevice = { pkg, dev ->
                            resetDismissTimer()
                            shizukuAudioManager.setAppOutputRoute(pkg, dev)
                        },
                        onDismiss = { hideOverlay(animated = true) }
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

    private fun hideOverlay(animated: Boolean = true) {
        mainHandler.removeCallbacks(dismissRunnable)
        mainHandler.removeCallbacks(detachRunnable)
        if (overlayView == null) return
        if (!animated) {
            detachOverlayImmediate()
            return
        }
        overlayVisible.value = false
        mainHandler.postDelayed(detachRunnable, EXIT_ANIM_MS)
    }

    private fun detachOverlayImmediate() {
        mainHandler.removeCallbacks(detachRunnable)
        val view = overlayView ?: return
        overlayView = null
        overlayVisible.value = false
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "VolumeOverlayService"
        private const val AUTO_DISMISS_MS = 4_000L
        private const val EXIT_ANIM_MS = 200L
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
