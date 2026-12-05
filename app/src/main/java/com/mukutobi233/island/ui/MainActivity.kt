package com.mukutobi233.island.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.mukutobi233.island.island.LandmarkCache
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.nohook.MukuAccessibilityService
import com.mukutobi233.island.nohook.MukuNotificationListener
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.sysui.FocusPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.LocalNavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class AppRoute { MAIN, CARD_STYLE, TRIP_NFC, PERMISSIONS, ABOUT }

private const val REQ_SHIZUKU_FOCUS = 1004

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        setContent {
            MukuIslandTheme {
                MukuIslandAppShell(
                    onOpenDebug = {
                        startActivity(Intent(this, DebugActivity::class.java))
                    },
                )
            }
        }
    }
}

@Composable
private fun MukuIslandAppShell(onOpenDebug: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg by LsposedBridge.config.collectAsState()
    val service by LsposedBridge.service.collectAsState()
    val listenerConnected by MukuNotificationListener.connected.collectAsState()
    val a11yConnected by MukuAccessibilityService.connected.collectAsState()

    var route by remember { mutableStateOf(AppRoute.MAIN) }
    var sysuiReply by remember { mutableStateOf<String?>(null) }
    var amapReply by remember { mutableStateOf<String?>(null) }
    var notifGranted by remember { mutableStateOf(MukuNotificationListener.isPermissionGranted(ctx)) }
    var a11yEnabled by remember { mutableStateOf(MukuAccessibilityService.isPermissionEnabled(ctx)) }
    var focusState by remember { mutableStateOf(FocusPermissionHelper.inspect(ctx)) }
    var shizukuFeedback by remember { mutableStateOf<String?>(null) }
    var shizukuWorking by remember { mutableStateOf(false) }
    var xmsfRestoreFeedback by remember { mutableStateOf<String?>(null) }
    var xmsfRestoring by remember { mutableStateOf(false) }
    var landmarkCacheBytes by remember { mutableLongStateOf(0L) }

    fun refreshLocalPermissions() {
        notifGranted = MukuNotificationListener.isPermissionGranted(ctx)
        a11yEnabled = MukuAccessibilityService.isPermissionEnabled(ctx)
        focusState = FocusPermissionHelper.inspect(ctx)
    }

    fun refreshAllStatus() {
        refreshLocalPermissions()
        scope.launch {
            landmarkCacheBytes = withContext(Dispatchers.IO) { LandmarkCache.cacheSizeBytes(ctx) }
            sysuiReply = LsposedBridge.querySystemUi(ctx)
            amapReply = LsposedBridge.queryAmap(ctx)
            refreshLocalPermissions()
        }
    }

    fun triggerShizukuGrant() {
        if (shizukuWorking) return
        shizukuWorking = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                FocusPermissionHelper.grantFocusWhitelistViaShizuku(ctx, REQ_SHIZUKU_FOCUS)
            }
            focusState = result.state
            shizukuFeedback = if (result.detail.isNotEmpty() && !result.granted) {
                "${result.message}\n明细：${result.detail}"
            } else {
                result.message
            }
            shizukuWorking = false
        }
    }

    fun triggerRestoreXmsf() {
        if (xmsfRestoring) return
        xmsfRestoring = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                FocusPermissionHelper.restoreXmsfNetworking(ctx)
            }
            xmsfRestoreFeedback = result.message
            xmsfRestoring = false
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        refreshLocalPermissions()
    }

    fun handlePostNotifClick() {
        if (FocusPermissionHelper.hasPostNotificationsPermission(ctx)) {
            openAppNotificationSettings(ctx)
        } else {
            runCatching {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }.onFailure {
                openAppNotificationSettings(ctx)
            }
        }
    }

    DisposableEffect(ctx) {
        val owner = ctx as? LifecycleOwner
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshLocalPermissions()
            }
        }
        owner?.lifecycle?.addObserver(obs)

        val shizukuListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQ_SHIZUKU_FOCUS) {
                refreshLocalPermissions()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    triggerShizukuGrant()
                } else {
                    shizukuFeedback = "Shizuku 授权被拒绝，无法检测云控绕过通道"
                }
            }
        }
        FocusPermissionHelper.addPermissionListener(shizukuListener)

        onDispose {
            owner?.lifecycle?.removeObserver(obs)
            FocusPermissionHelper.removePermissionListener(shizukuListener)
        }
    }

    LaunchedEffect(Unit) {
        refreshAllStatus()
        // 防失联保底：若此前意外隐藏了桌面图标且当前无 LSPosed 激活，自动恢复桌面入口
        if (cfg.hideLauncherIcon && !LsposedBridge.isAnyLspActive()) {
            LsposedBridge.updateConfig(ctx) { it.copy(hideLauncherIcon = false) }
        }
    }

    val scopeActive = service != null || sysuiReply != null || amapReply != null
    val sysuiOk = sysuiReply?.contains("focusHook=true") == true || focusState.canCustomFocus == true
    val lspAmapActive = LsposedBridge.isAmapHookKnownActive() && cfg.engineMode != EngineMode.NOTIFICATION_ONLY
    val customAllowed = remember(cfg, sysuiOk, focusState, scopeActive) {
        TransitIslandManager.isCustomCardAllowed(ctx, cfg)
    }

    val save: ((TransitConfig) -> TransitConfig) -> Unit = { fn ->
        LsposedBridge.updateConfig(ctx, fn)
    }

    BackHandler(enabled = route != AppRoute.MAIN) {
        route = AppRoute.MAIN
    }

    AnimatedContent(
        targetState = route,
        transitionSpec = {
            if (targetState == AppRoute.MAIN) {
                (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
            } else {
                (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
            }
        },
        label = "app_route",
    ) { currentRoute ->
        when (currentRoute) {
            AppRoute.MAIN -> MainPagerScreen(
                cfg = cfg,
                scopeActive = scopeActive,
                sysuiOk = sysuiOk,
                notifGranted = notifGranted,
                a11yEnabled = a11yEnabled,
                focusState = focusState,
                landmarkCacheBytes = landmarkCacheBytes,
                onRefresh = ::refreshAllStatus,
                onSave = save,
                onClearCache = {
                    LandmarkCache.clearAll(ctx)
                    landmarkCacheBytes = 0L
                },
                onOpenCardStyle = { route = AppRoute.CARD_STYLE },
                onOpenTripNfc = { route = AppRoute.TRIP_NFC },
                onOpenPermissions = { route = AppRoute.PERMISSIONS },
                onOpenAbout = { route = AppRoute.ABOUT },
                onOpenDebug = onOpenDebug,
            )

            AppRoute.CARD_STYLE -> CardAppearanceSubPage(
                cfg = cfg,
                customAllowed = customAllowed,
                scopeActive = scopeActive,
                onSave = save,
                onBack = { route = AppRoute.MAIN },
            )

            AppRoute.TRIP_NFC -> TripAndNfcSubPage(
                cfg = cfg,
                lspAmapActive = lspAmapActive,
                onSave = save,
                onBack = { route = AppRoute.MAIN },
            )

            AppRoute.PERMISSIONS -> PermissionsSubPage(
                cfg = cfg,
                scopeActive = scopeActive,
                sysuiOk = sysuiOk,
                listenerConnected = listenerConnected,
                a11yConnected = a11yConnected,
                notifGranted = notifGranted,
                a11yEnabled = a11yEnabled,
                focusState = focusState,
                shizukuFeedback = shizukuFeedback,
                shizukuWorking = shizukuWorking,
                xmsfRestoreFeedback = xmsfRestoreFeedback,
                xmsfRestoring = xmsfRestoring,
                onRefresh = ::refreshAllStatus,
                onSave = save,
                onRequestPostNotif = ::handlePostNotifClick,
                onOpenNotifListener = { openSystemSettings(ctx, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                onOpenA11y = { openSystemSettings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                onTriggerShizuku = ::triggerShizukuGrant,
                onRestoreXmsf = ::triggerRestoreXmsf,
                onOpenShizukuApp = { FocusPermissionHelper.openShizukuApp(ctx) },
                onBack = { route = AppRoute.MAIN },
            )

            AppRoute.ABOUT -> AboutSubPage(onBack = { route = AppRoute.MAIN })
        }
    }
}

@Composable
private fun MainPagerScreen(
    cfg: TransitConfig,
    scopeActive: Boolean,
    sysuiOk: Boolean,
    notifGranted: Boolean,
    a11yEnabled: Boolean,
    focusState: FocusPermissionHelper.FocusPermissionState,
    landmarkCacheBytes: Long,
    onRefresh: () -> Unit,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onClearCache: () -> Unit,
    onOpenCardStyle: () -> Unit,
    onOpenTripNfc: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    val blurEnabled = LocalTopBarBlurEnabled.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val surfaceColor = MiuixTheme.colorScheme.surface
    val navBackdrop: LayerBackdrop? = if (blurEnabled) {
        rememberLayerBackdrop {
            drawRect(surfaceColor)
            drawContent()
        }
    } else null

    BackHandler(enabled = pagerState.currentPage != 0) {
        coroutineScope.launch { pagerState.animateScrollToPage(0) }
    }

    val insets = WindowInsets.systemBars
        .add(WindowInsets.displayCutout)
        .add(WindowInsets.captionBar)
        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)

    Scaffold(
        contentWindowInsets = insets,
        bottomBar = {
            val barColor = if (blurEnabled && navBackdrop != null) {
                Color.Transparent
            } else {
                MiuixTheme.colorScheme.surfaceContainer
            }
            val barShape = RoundedCornerShape(FloatingToolbarDefaults.CornerRadius)
            CompositionLocalProvider(
                LocalNavigationBarDisplayMode provides NavigationBarDisplayMode.IconAndText,
            ) {
                FloatingNavigationBar(
                    modifier = if (blurEnabled && navBackdrop != null) {
                        Modifier.textureBlur(
                            backdrop = navBackdrop,
                            shape = barShape,
                            blurRadius = 28f,
                            colors = BlurDefaults.blurColors(
                                blendColors = listOf(
                                    BlendColorEntry(color = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f)),
                                ),
                            ),
                        )
                    } else {
                        Modifier
                    },
                    color = barColor,
                ) {
                    FloatingNavigationBarItem(
                        selected = pagerState.currentPage == 0,
                        onClick = { coroutineScope.launch { pagerState.animateScrollToPage(0) } },
                        icon = OverviewNavIcon,
                        label = "主页",
                    )
                    FloatingNavigationBarItem(
                        selected = pagerState.currentPage == 1,
                        onClick = { coroutineScope.launch { pagerState.animateScrollToPage(1) } },
                        icon = SettingsNavIcon,
                        label = "设置",
                    )
                }
            }
        },
    ) { globalPadding ->
        val navBarPadding = globalPadding.calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (navBackdrop != null) Modifier.layerBackdrop(navBackdrop) else Modifier)
                .background(surfaceColor),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                overscrollEffect = null,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (page) {
                    0 -> HomeTabPage(
                        cfg = cfg,
                        bottomSpacer = navBarPadding,
                        scopeActive = scopeActive,
                        sysuiOk = sysuiOk,
                        notifGranted = notifGranted,
                        a11yEnabled = a11yEnabled,
                        focusState = focusState,
                        onRefresh = onRefresh,
                        onSave = onSave,
                        onOpenCardStyle = onOpenCardStyle,
                        onOpenTripNfc = onOpenTripNfc,
                        onOpenPermissions = onOpenPermissions,
                        onOpenDebug = onOpenDebug,
                    )

                    1 -> SettingsTabPage(
                        cfg = cfg,
                        bottomSpacer = navBarPadding,
                        scopeActive = scopeActive,
                        landmarkCacheBytes = landmarkCacheBytes,
                        onRefresh = onRefresh,
                        onSave = onSave,
                        onClearCache = onClearCache,
                        onOpenAbout = onOpenAbout,
                    )
                }
            }
        }
    }
}

private fun openSystemSettings(context: Context, action: String) {
    runCatching {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
