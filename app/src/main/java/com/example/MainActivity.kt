package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VoicesScreen
import com.example.ui.theme.SadaArabiTheme
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TealPrimary

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            SadaArabiTheme {
                SadaArabiApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun SadaArabiApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val previewingVoiceId by viewModel.previewingVoiceId.collectAsStateWithLifecycle()
    val loadingVoiceId by viewModel.loadingVoiceId.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val connectionMessage by viewModel.connectionMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Refresh overlay & runtime permission states whenever returning from OS Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Return to Home tab on back press from Voices or Settings
    BackHandler(enabled = selectedTab != AppTab.HOME) {
        viewModel.selectTab(AppTab.HOME)
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startCaptureService(result.resultCode, data)
        } else {
            viewModel.emitMessage(context.getString(R.string.toast_capture_denied))
        }
    }

    val launchMediaProjectionPrompt: () -> Unit = {
        val projectionManager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissions()
        if (!granted) {
            viewModel.emitMessage(context.getString(R.string.toast_mic_perm_needed))
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissions()
    }

    val openOverlaySettings: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(intent) }
    }

    val handleStartOrStop: () -> Unit = {
        if (sessionState.isRunning) {
            viewModel.stopCaptureService()
        } else {
            viewModel.refreshPermissions()
            when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> {
                    viewModel.emitMessage(context.getString(R.string.status_unsupported))
                }
                !settings.hasApiKey -> {
                    viewModel.selectTab(AppTab.SETTINGS)
                    viewModel.emitMessage(context.getString(R.string.status_needs_key))
                }
                settings.subtitleEnabled && !Settings.canDrawOverlays(context) -> {
                    viewModel.emitMessage(context.getString(R.string.toast_overlay_permission_needed))
                    openOverlaySettings()
                }
                !permissions.hasAudioCapturePermission -> {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                else -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.hasNotificationPermission) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    launchMediaProjectionPrompt()
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    SadaBottomBar(
                        selectedTab = selectedTab,
                        onSelectTab = viewModel::selectTab,
                    )
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    SadaNavigationRail(
                        selectedTab = selectedTab,
                        onSelectTab = viewModel::selectTab,
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                        when (tab) {
                            AppTab.HOME -> HomeScreen(
                                settings = settings,
                                sessionState = sessionState,
                                permissions = permissions,
                                onStartOrStopClick = handleStartOrStop,
                                onToggleSubtitle = viewModel::setSubtitleEnabled,
                                onToggleDubbing = viewModel::setDubbingEnabled,
                                onToggleTransparency = viewModel::toggleOverlayTransparent,
                                onRequestApiKeySetup = { viewModel.selectTab(AppTab.SETTINGS) },
                                onRequestOverlayPermission = openOverlaySettings,
                                onRequestAudioPermission = {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                onToggleDemoOverlay = { sample ->
                                    if (!viewModel.toggleDemoOverlay(sample)) {
                                        openOverlaySettings()
                                    }
                                },
                                onPushDemoLine = viewModel::pushDemoLineToOverlay,
                            )

                            AppTab.VOICES -> VoicesScreen(
                                selectedVoiceId = settings.selectedVoiceId,
                                previewingVoiceId = previewingVoiceId,
                                loadingVoiceId = loadingVoiceId,
                                onSelectVoice = viewModel::selectVoice,
                                onPreviewVoice = viewModel::toggleVoicePreview,
                            )

                            AppTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                connectionState = connectionState,
                                connectionMessage = connectionMessage,
                                onSaveApiKey = viewModel::saveApiKey,
                                onTestApiKey = viewModel::testApiKey,
                                onSetOverlayTransparent = viewModel::setOverlayTransparent,
                                onSetFontSize = viewModel::setSubtitleFontSize,
                                onResetOverlayPosition = viewModel::resetOverlayPosition,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SadaBottomBar(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
) {
    NavigationBar(
        containerColor = StudioSurface,
        windowInsets = WindowInsets.navigationBars,
    ) {
        AppTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            val (labelRes, selectedIcon, unselectedIcon, tag) = tabMeta(tab)
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = {
                    Icon(
                        imageVector = if (selected) selectedIcon else unselectedIcon,
                        contentDescription = stringResource(labelRes),
                    )
                },
                label = {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = TealPrimary,
                    selectedTextColor = TealPrimary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.testTag(tag),
            )
        }
    }
}

@Composable
private fun SadaNavigationRail(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
) {
    NavigationRail(
        containerColor = StudioSurface,
        modifier = Modifier.padding(top = 8.dp),
    ) {
        AppTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            val (labelRes, selectedIcon, unselectedIcon, tag) = tabMeta(tab)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = {
                    Icon(
                        imageVector = if (selected) selectedIcon else unselectedIcon,
                        contentDescription = stringResource(labelRes),
                    )
                },
                label = {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = TealPrimary,
                    selectedTextColor = TealPrimary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.testTag(tag),
            )
        }
    }
}

private data class TabMeta(
    val labelRes: Int,
    val selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val testTag: String,
)

private fun tabMeta(tab: AppTab): TabMeta = when (tab) {
    AppTab.HOME -> TabMeta(
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_home",
    )
    AppTab.VOICES -> TabMeta(
        labelRes = R.string.nav_voices,
        selectedIcon = Icons.Rounded.RecordVoiceOver,
        unselectedIcon = Icons.Outlined.RecordVoiceOver,
        testTag = "nav_voices",
    )
    AppTab.SETTINGS -> TabMeta(
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    )
}
