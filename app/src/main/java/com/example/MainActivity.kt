package com.example

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.shizuku.ShizukuAudioManager
import com.example.ui.SoundCraftViewModel
import com.example.ui.mixer.MixerPanelActivity
import com.example.ui.screens.MixerScreen
import com.example.ui.screens.RoutingScreen
import com.example.ui.screens.SchedulesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SoundCraftTheme
import com.example.ui.theme.resolveDarkTheme

private enum class AppDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    MIXER("mixer", "Mixer", Icons.Rounded.Tune, Icons.Outlined.Tune),
    ROUTING("routing", "Routing", Icons.Rounded.SpeakerGroup, Icons.Outlined.SpeakerGroup),
    SCHEDULES("schedules", "Schedules", Icons.Rounded.Schedule, Icons.Outlined.Schedule),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {

    private val viewModel: SoundCraftViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val darkTheme = resolveDarkTheme(state.settings.themeMode)

            LaunchedEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
            }

            SoundCraftTheme(
                darkTheme = darkTheme,
                dynamicColor = state.settings.dynamicColorEnabled
            ) {
                SoundCraftAppShell(
                    state = state,
                    viewModel = viewModel,
                    onLaunchFloatingMixer = { launchFloatingMixer() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAll()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val currentSettings = viewModel.uiState.value.settings
        val manager = ShizukuAudioManager.getInstance(applicationContext)
        if (!currentSettings.inAppVolumeIntercept || !manager.isConnected() || manager.isCallOrRingActive()) {
            return super.onKeyDown(keyCode, event)
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                manager.adjustMasterVolumeBy(1)
                launchFloatingMixer()
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                manager.adjustMasterVolumeBy(-1)
                launchFloatingMixer()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun launchFloatingMixer() {
        if (android.provider.Settings.canDrawOverlays(this) &&
            com.example.service.VolumeOverlayService.showIfActive()
        ) {
            return
        }
        startActivity(Intent(this, MixerPanelActivity::class.java))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundCraftAppShell(
    state: com.example.ui.SoundCraftUiState,
    viewModel: SoundCraftViewModel,
    onLaunchFloatingMixer: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.MIXER.route
    val destinations = AppDestination.entries

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = "SoundCraft",
                            style = MaterialTheme.typography.headlineMedium
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = onLaunchFloatingMixer,
                            modifier = Modifier.testTag("topbar_quick_mixer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Open Quick Mixer",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(AppDestination.MIXER.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_tab_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(AppDestination.MIXER.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_tab_${dest.route}")
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = AppDestination.MIXER.route,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                    ) {
                        composable(AppDestination.MIXER.route) {
                            MixerScreen(
                                state = state,
                                onRequestShizuku = viewModel::requestShizukuPermission,
                                onOpenShizuku = viewModel::openShizukuApp,
                                onOpenOverlaySettings = viewModel::openOverlayPermissionSettings,
                                onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
                                onRefresh = viewModel::refreshAll,
                                onOpenQuickMixer = onLaunchFloatingMixer,
                                onSetMasterVolume = viewModel::setMasterVolume,
                                onSetAppVolume = viewModel::setAppVolume,
                                onResetAppVolume = viewModel::resetAppVolume,
                                onRemoveApp = viewModel::removeSavedApp,
                                onAddApp = { pkg -> viewModel.addAppToMixer(pkg) },
                                onSetMultiSound = viewModel::setMultiSoundEnabled,
                                onSetAppOutputDevice = viewModel::setAppOutputDevice,
                                onApplyProfile = viewModel::applyProfile,
                                onSaveProfile = viewModel::saveCurrentMixAsProfile,
                                onDeleteProfile = viewModel::deleteProfile
                            )
                        }
                        composable(AppDestination.ROUTING.route) {
                            RoutingScreen(
                                state = state,
                                onAddApp = { pkg -> viewModel.addAppToMixer(pkg, 1.0f) },
                                onSetAppOutputDevice = viewModel::setAppOutputDevice,
                                onSetDefaultCallBluetoothDevice = viewModel::setDefaultCallBluetoothDevice
                            )
                        }
                        composable(AppDestination.SCHEDULES.route) {
                            SchedulesScreen(
                                state = state,
                                onSaveRule = viewModel::saveRule,
                                onToggleRule = viewModel::toggleRule,
                                onDeleteRule = viewModel::deleteRule,
                                onRunRuleNow = viewModel::runRuleNow,
                                onCheckLocationRules = viewModel::evaluateLocationRulesIfEnabled,
                                onRequestCurrentCoordinates = viewModel::getCurrentCoordinates,
                                onRefreshPermissions = viewModel::refreshAll
                            )
                        }
                        composable(AppDestination.SETTINGS.route) {
                            SettingsScreen(
                                state = state,
                                onSetPanelSide = viewModel::setPanelSide,
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetPerOutputCategory = viewModel::setPerOutputCategoryEnabled,
                                onSetInAppVolumeIntercept = viewModel::setInAppVolumeIntercept,
                                onSetRebootReminder = viewModel::setRebootReminderEnabled,
                                onSetLocationAutoCheck = viewModel::setLocationAutoCheckEnabled,
                                onSetDynamicColor = viewModel::setDynamicColorEnabled,
                                onSetCrashlyticsEnabled = viewModel::setCrashlyticsEnabled,
                                onExportBackup = viewModel::exportBackupToUri,
                                onImportBackup = viewModel::importBackupFromUri,
                                onClearBackupMessage = viewModel::clearBackupMessage,
                                onRefreshPermissions = viewModel::refreshAll
                            )
                        }
                    }
                }
            }
        }
    }
}
