package com.mukutobi233.island.ui

import android.Manifest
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.mukutobi233.island.BuildConfig
import com.mukutobi233.island.island.LandmarkCache
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.nohook.MukuAccessibilityService
import com.mukutobi233.island.nohook.MukuNotificationListener
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.sysui.FocusPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.LocalNavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class AppRoute { MAIN, CARD_STYLE, TRIP_NFC }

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
    var landmarkCacheBytes by remember { mutableLongStateOf(0L) }

    fun refreshPermissions() {
        notifGranted = MukuNotificationListener.isPermissionGranted(ctx)
        a11yEnabled = MukuAccessibilityService.isPermissionEnabled(ctx)
        focusState = FocusPermissionHelper.inspect(ctx)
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

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        refreshPermissions()
    }

    fun requestPostNotifications() {
        if (FocusPermissionHelper.hasPostNotificationsPermission(ctx)) {
            refreshPermissions()
            return
        }
        val act = ctx as? ComponentActivity
        val canAsk = act == null ||
            ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.POST_NOTIFICATIONS) ||
            !FocusPermissionHelper.hasPostNotificationsPermission(ctx)
        if (canAsk) {
            runCatching {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }.onFailure {
                openAppNotificationSettings(ctx)
            }
        } else {
            openAppNotificationSettings(ctx)
        }
    }

    DisposableEffect(ctx) {
        val owner = ctx as? LifecycleOwner
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        owner?.lifecycle?.addObserver(obs)

        val shizukuListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQ_SHIZUKU_FOCUS) {
                refreshPermissions()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    triggerShizukuGrant()
                } else {
                    shizukuFeedback = "Shizuku 授权被拒绝，无法执行免 Root 白名单放行"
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
        refreshPermissions()
        landmarkCacheBytes = withContext(Dispatchers.IO) { LandmarkCache.cacheSizeBytes(ctx) }
        sysuiReply = LsposedBridge.querySystemUi(ctx)
        amapReply = LsposedBridge.queryAmap(ctx)
        refreshPermissions()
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
                lspAmapActive = lspAmapActive,
                customAllowed = customAllowed,
                listenerConnected = listenerConnected,
                a11yConnected = a11yConnected,
                notifGranted = notifGranted,
                a11yEnabled = a11yEnabled,
                focusState = focusState,
                shizukuFeedback = shizukuFeedback,
                shizukuWorking = shizukuWorking,
                landmarkCacheBytes = landmarkCacheBytes,
                onSave = save,
                onRequestPostNotif = ::requestPostNotifications,
                onOpenNotifListener = { openSystemSettings(ctx, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                onOpenA11y = { openSystemSettings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                onTriggerShizuku = ::triggerShizukuGrant,
                onOpenShizukuApp = { FocusPermissionHelper.openShizukuApp(ctx) },
                onClearCache = {
                    LandmarkCache.clearAll(ctx)
                    landmarkCacheBytes = 0L
                },
                onOpenCardStyle = { route = AppRoute.CARD_STYLE },
                onOpenTripNfc = { route = AppRoute.TRIP_NFC },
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
        }
    }
}

@Composable
private fun MainPagerScreen(
    cfg: TransitConfig,
    scopeActive: Boolean,
    sysuiOk: Boolean,
    lspAmapActive: Boolean,
    customAllowed: Boolean,
    listenerConnected: Boolean,
    a11yConnected: Boolean,
    notifGranted: Boolean,
    a11yEnabled: Boolean,
    focusState: FocusPermissionHelper.FocusPermissionState,
    shizukuFeedback: String?,
    shizukuWorking: Boolean,
    landmarkCacheBytes: Long,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onRequestPostNotif: () -> Unit,
    onOpenNotifListener: () -> Unit,
    onOpenA11y: () -> Unit,
    onTriggerShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onClearCache: () -> Unit,
    onOpenCardStyle: () -> Unit,
    onOpenTripNfc: () -> Unit,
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

    val focusReady = focusState.canShowFocus || sysuiOk
    val needGuide = !focusState.postNotificationsGranted ||
        (!scopeActive && (!notifGranted || !a11yEnabled)) ||
        !focusReady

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
                        label = "概览",
                    )
                    FloatingNavigationBarItem(
                        selected = pagerState.currentPage == 1,
                        onClick = { coroutineScope.launch { pagerState.animateScrollToPage(1) } },
                        icon = SettingsNavIcon,
                        label = "设置",
                        badge = if (needGuide) {
                            {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF4444)),
                                )
                            }
                        } else null,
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
                    0 -> OverviewTabPage(
                        cfg = cfg,
                        bottomSpacer = navBarPadding,
                        scopeActive = scopeActive,
                        sysuiOk = sysuiOk,
                        customAllowed = customAllowed,
                        listenerConnected = listenerConnected,
                        a11yConnected = a11yConnected,
                        notifGranted = notifGranted,
                        a11yEnabled = a11yEnabled,
                        focusState = focusState,
                        needGuide = needGuide,
                        shizukuWorking = shizukuWorking,
                        onSave = onSave,
                        onRequestPostNotif = onRequestPostNotif,
                        onOpenNotifListener = onOpenNotifListener,
                        onOpenA11y = onOpenA11y,
                        onTriggerShizuku = onTriggerShizuku,
                        onOpenCardStyle = onOpenCardStyle,
                        onOpenTripNfc = onOpenTripNfc,
                    )

                    1 -> SettingsTabPage(
                        cfg = cfg,
                        bottomSpacer = navBarPadding,
                        scopeActive = scopeActive,
                        sysuiOk = sysuiOk,
                        listenerConnected = listenerConnected,
                        a11yConnected = a11yConnected,
                        notifGranted = notifGranted,
                        a11yEnabled = a11yEnabled,
                        focusState = focusState,
                        shizukuFeedback = shizukuFeedback,
                        shizukuWorking = shizukuWorking,
                        landmarkCacheBytes = landmarkCacheBytes,
                        onSave = onSave,
                        onRequestPostNotif = onRequestPostNotif,
                        onOpenNotifListener = onOpenNotifListener,
                        onOpenA11y = onOpenA11y,
                        onTriggerShizuku = onTriggerShizuku,
                        onOpenShizukuApp = onOpenShizukuApp,
                        onClearCache = onClearCache,
                        onOpenDebug = onOpenDebug,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewTabPage(
    cfg: TransitConfig,
    bottomSpacer: Dp,
    scopeActive: Boolean,
    sysuiOk: Boolean,
    customAllowed: Boolean,
    listenerConnected: Boolean,
    a11yConnected: Boolean,
    notifGranted: Boolean,
    a11yEnabled: Boolean,
    focusState: FocusPermissionHelper.FocusPermissionState,
    needGuide: Boolean,
    shizukuWorking: Boolean,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onRequestPostNotif: () -> Unit,
    onOpenNotifListener: () -> Unit,
    onOpenA11y: () -> Unit,
    onTriggerShizuku: () -> Unit,
    onOpenCardStyle: () -> Unit,
    onOpenTripNfc: () -> Unit,
) {
    val focusReady = focusState.canShowFocus || sysuiOk
    val chips = listOf(
        StatusChipData(
            label = "LSPosed",
            detail = if (scopeActive) "已激活" else "未启用",
            tone = if (scopeActive) ChipTone.INFO else ChipTone.NEUTRAL,
        ),
        StatusChipData(
            label = "通知监听",
            detail = when {
                listenerConnected -> "运行中"
                notifGranted -> "已授权"
                else -> "未授权"
            },
            tone = if (notifGranted) ChipTone.SUCCESS else ChipTone.WARNING,
        ),
        StatusChipData(
            label = "无障碍",
            detail = when {
                a11yConnected -> "运行中"
                a11yEnabled -> "已开启"
                else -> "未开启"
            },
            tone = if (a11yEnabled) ChipTone.SUCCESS else if (scopeActive) ChipTone.NEUTRAL else ChipTone.WARNING,
        ),
        StatusChipData(
            label = "发通知",
            detail = if (focusState.postNotificationsGranted) "已授权" else "未授权",
            tone = if (focusState.postNotificationsGranted) ChipTone.SUCCESS else ChipTone.WARNING,
        ),
        StatusChipData(
            label = "焦点权限",
            detail = if (focusReady) "已放行" else "待放行",
            tone = if (focusReady) ChipTone.SUCCESS else ChipTone.WARNING,
        ),
    )

    val modeTitle = when {
        scopeActive && cfg.engineMode != EngineMode.NOTIFICATION_ONLY ->
            "LSPosed 全量引擎激活中 · v${BuildConfig.VERSION_NAME}"
        notifGranted && a11yEnabled && focusReady ->
            "免 Root + 焦点引擎就绪 · v${BuildConfig.VERSION_NAME}"
        notifGranted && a11yEnabled ->
            "免 Root 双引擎就绪（瞬出岛 + 通知）· v${BuildConfig.VERSION_NAME}"
        notifGranted ->
            "免 Root 通知引擎就绪（建议开无障碍）· v${BuildConfig.VERSION_NAME}"
        else ->
            "待激活授权（支持免 Root / LSPosed）· v${BuildConfig.VERSION_NAME}"
    }

    val previewDowngradeNotice = when {
        cfg.cardRenderMode == CardRenderMode.SYSTEM_TEMPLATE ->
            "已选择「官方标准焦点模板（template_v2）」，实际通知将交由小米系统原生样式渲染"
        !customAllowed ->
            "当前免 Root 模式未激活 SystemUI Hook，实际通知将自动降级为小米官方标准焦点模板（下方仅预览定制样式）"
        else -> null
    }

    GlassPageScaffold(
        title = "MukuIsland",
        extraBottomPadding = bottomSpacer,
        includeBottomInsets = false,
    ) {
        item(key = "overview_status") {
            GlassCard {
                Column {
                    BasicComponent(
                        title = modeTitle,
                        summary = if (!needGuide) {
                            "核心权限与焦点通道已就绪，在高德开启公交/地铁导航即可自动出岛"
                        } else {
                            "下方有未完成的授权项，补齐后可完整体验免 Root 出岛或定制卡片"
                        },
                    )
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                        StatusChipRow(chips = chips)
                    }

                    AnimatedVisibility(
                        visible = needGuide,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column {
                            if (!focusState.postNotificationsGranted) {
                                BasicComponent(
                                    title = "授予「通知发送权限」",
                                    summary = "点击立即弹出系统权限确认框（发送超级岛通知必开）",
                                    onClick = onRequestPostNotif,
                                )
                            }
                            if (!scopeActive && !notifGranted) {
                                BasicComponent(
                                    title = "开启「通知使用权」",
                                    summary = "接收高德到站通知与小米智能卡 NFC 扣费消卡",
                                    onClick = onOpenNotifListener,
                                )
                            }
                            if (!scopeActive && !a11yEnabled) {
                                BasicComponent(
                                    title = "开启「无障碍瞬时感知」",
                                    summary = "仅监听高德导航窗口，点击开始导航即刻弹岛",
                                    onClick = onOpenA11y,
                                )
                            }
                            if (!focusReady) {
                                val focusGuideSummary = when {
                                    !focusState.shizukuInstalled -> "未检测到 Shizuku，点击可在「设置」复查或安装 Shizuku 后一键放行"
                                    !focusState.shizukuRunning -> "检测到 Shizuku 尚未运行，请先启动 Shizuku 服务后再点击一键放行"
                                    shizukuWorking -> "正在通过 Shizuku 申请并检测焦点白名单…"
                                    else -> "点击请求 Shizuku 授权并尝试免 Root 放行焦点通知权限（canShowFocus）"
                                }
                                BasicComponent(
                                    title = if (shizukuWorking) "正在请求 Shizuku 放行焦点权限…" else "Shizuku 一键放行焦点通知权限",
                                    summary = focusGuideSummary,
                                    onClick = onTriggerShizuku,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "overview_preview") {
            SmallTitle(text = "超级岛与卡片实时预览", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                IslandPreviewCard(
                    config = cfg,
                    effectiveStandardTemplate = !customAllowed,
                    downgradeNotice = previewDowngradeNotice,
                )
            }
        }

        item(key = "overview_entries") {
            SmallTitle(text = "核心控制与快捷定制", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "启用 MukuIsland 公交地铁超级岛",
                        summary = "接管高德公交/地铁行程并统一合成为单个超级岛（ID 1239）",
                        checked = cfg.enabled,
                        onCheckedChange = { on -> onSave { it.copy(enabled = on) } },
                    )
                    ArrowPreference(
                        title = "卡片外观与胶囊定制",
                        summary = buildOverviewCardSummary(cfg, customAllowed),
                        onClick = onOpenCardStyle,
                    )
                    ArrowPreference(
                        title = "行程联动与 NFC 消卡",
                        summary = buildTripSummary(cfg),
                        onClick = onOpenTripNfc,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTabPage(
    cfg: TransitConfig,
    bottomSpacer: Dp,
    scopeActive: Boolean,
    sysuiOk: Boolean,
    listenerConnected: Boolean,
    a11yConnected: Boolean,
    notifGranted: Boolean,
    a11yEnabled: Boolean,
    focusState: FocusPermissionHelper.FocusPermissionState,
    shizukuFeedback: String?,
    shizukuWorking: Boolean,
    landmarkCacheBytes: Long,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onRequestPostNotif: () -> Unit,
    onOpenNotifListener: () -> Unit,
    onOpenA11y: () -> Unit,
    onTriggerShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onClearCache: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    val ctx = LocalContext.current

    GlassPageScaffold(
        title = "设置",
        extraBottomPadding = bottomSpacer,
        includeBottomInsets = false,
    ) {
        item(key = "settings_engine_perms") {
            SmallTitle(text = "引擎与权限自检", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    GlassSelectPreference(
                        title = "出行数据采集方式",
                        summary = "自动模式在未挂钩高德时平滑切换至免 Root 通知与无障碍监听",
                        items = listOf(
                            "自动（优先 LSPosed，无 Hook 走方案 A）",
                            "仅 LSPosed 高德 Hook",
                            "仅方案 A 通知监听（免 Root 实测用）",
                        ),
                        selectedIndex = cfg.engineMode.value.coerceIn(0, 2),
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            onSave { it.copy(engineMode = EngineMode.fromValue(idx)) }
                        },
                    )
                    BasicComponent(
                        title = if (focusState.postNotificationsGranted) "通知发送权限：已授权" else "通知发送权限：未授权（点击授权）",
                        summary = "Android 13+ 发送焦点超级岛通知必备（POST_NOTIFICATIONS）",
                        onClick = {
                            if (focusState.postNotificationsGranted) {
                                openAppNotificationSettings(ctx)
                            } else {
                                onRequestPostNotif()
                            }
                        },
                    )
                    BasicComponent(
                        title = when {
                            listenerConnected -> "通知使用权：运行中"
                            notifGranted -> "通知使用权：已授权（点击复查）"
                            else -> "通知使用权：未授权（点击开启）"
                        },
                        summary = "接收高德到站播报及小米智能卡 NFC 扣费消卡通知",
                        onClick = onOpenNotifListener,
                    )
                    BasicComponent(
                        title = when {
                            a11yConnected -> "无障碍瞬时感知：运行中"
                            a11yEnabled -> "无障碍瞬时感知：已开启（点击复查）"
                            else -> "无障碍瞬时感知：未开启（点击开启）"
                        },
                        summary = "仅监听高德地图窗口；点击「开始导航」瞬间即可解析弹岛",
                        onClick = onOpenA11y,
                    )

                    val focusPermTitle = when {
                        sysuiOk -> "系统焦点权限：LSPosed SystemUI 已放行自定义布局"
                        focusState.canShowFocus -> "系统焦点权限：已放行标准超级岛（canShowFocus=true）"
                        shizukuWorking -> "系统焦点权限：正在通过 Shizuku 授权检测…"
                        else -> "系统焦点权限：未放行（点击 Shizuku 一键授权）"
                    }
                    val shizukuStatusText = when {
                        !focusState.shizukuInstalled -> "Shizuku 未安装"
                        !focusState.shizukuRunning -> "Shizuku 未启动"
                        !focusState.shizukuGranted -> "Shizuku 运行中（未授权本应用）"
                        else -> "Shizuku 已授权"
                    }
                    val focusDetail = buildString {
                        append("协议 v").append(focusState.focusProtocol)
                        append(" · canShowFocus=").append(focusState.canShowFocus)
                        focusState.canCustomFocus?.let { append(" · canCustomFocus=").append(it) }
                        append("\n").append(shizukuStatusText)
                        if (!shizukuFeedback.isNullOrBlank()) {
                            append("\n").append(shizukuFeedback)
                        }
                    }
                    BasicComponent(
                        title = focusPermTitle,
                        summary = focusDetail,
                        onClick = onTriggerShizuku,
                    )
                    if (focusState.shizukuInstalled && (!focusState.shizukuRunning || !focusState.shizukuGranted)) {
                        BasicComponent(
                            title = "打开 Shizuku 管理器",
                            summary = "前往开启 Shizuku 服务或管理已授权应用",
                            onClick = onOpenShizukuApp,
                        )
                    }
                }
            }
        }

        item(key = "settings_app_storage") {
            SmallTitle(text = "应用与存储", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "隐藏桌面图标",
                        summary = if (scopeActive) {
                            "隐藏后仍可在 LSPosed 管理器模块列表中打开 MukuIsland"
                        } else {
                            "仅在检测到 LSPosed 激活时允许开启（免 Root 模式下禁用以防找不到入口）"
                        },
                        checked = scopeActive && cfg.hideLauncherIcon,
                        enabled = scopeActive,
                        onCheckedChange = { on -> onSave { it.copy(hideLauncherIcon = on) } },
                    )
                    BasicComponent(
                        title = "清理地标图片缓存",
                        summary = if (landmarkCacheBytes > 0L) {
                            "当前设置端缓存约 ${landmarkCacheBytes / 1024} KB（点击清理）"
                        } else {
                            "当前无本地地标缓存"
                        },
                        onClick = onClearCache,
                    )
                }
            }
        }

        item(key = "settings_debug_about") {
            SmallTitle(text = "调试与关于", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    ArrowPreference(
                        title = "实车调试与载荷抓包面板",
                        summary = "推送真机测试岛、模拟方案 A 通知、模拟 NFC 出站与查看抓包日志",
                        onClick = onOpenDebug,
                    )
                    SwitchPreference(
                        title = "详细运行日志",
                        summary = "仅在排查高德字段变化或状态机流转时开启",
                        checked = cfg.verboseLog,
                        onCheckedChange = { on -> onSave { it.copy(verboseLog = on) } },
                    )
                    BasicComponent(
                        title = "关于 MukuIsland · v${BuildConfig.VERSION_NAME}",
                        summary = "基于 GNU AGPL-3.0 协议开源。\n致谢灵感来源：HyperTransitIsland（作者：酷安@往不忆）、" +
                            "zyl6932/HyperMusicCover 与 ColorOS 17 流体云。",
                    )
                }
            }
        }
    }
}

private fun openSystemSettings(context: android.content.Context, action: String) {
    runCatching {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openAppNotificationSettings(context: android.content.Context) {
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
