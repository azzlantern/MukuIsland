package com.mukutobi233.island.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.mukutobi233.island.BuildConfig
import com.mukutobi233.island.island.LandmarkCache
import com.mukutobi233.island.nohook.MukuAccessibilityService
import com.mukutobi233.island.nohook.MukuNotificationListener
import com.mukutobi233.island.prefs.CapsuleDensity
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.QrTarget
import com.mukutobi233.island.prefs.TransitConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MukuIslandTheme {
                HomeScreen(onOpenDebug = {
                    startActivity(Intent(this, DebugActivity::class.java))
                })
            }
        }
    }
}

@Composable
private fun HomeScreen(onOpenDebug: () -> Unit) {
    val ctx = LocalContext.current
    val cfg by LsposedBridge.config.collectAsState()
    val service by LsposedBridge.service.collectAsState()
    val listenerConnected by MukuNotificationListener.connected.collectAsState()
    val a11yConnected by MukuAccessibilityService.connected.collectAsState()

    var sysuiReply by remember { mutableStateOf<String?>(null) }
    var amapReply by remember { mutableStateOf<String?>(null) }
    var notifGranted by remember { mutableStateOf(MukuNotificationListener.isPermissionGranted(ctx)) }
    var a11yEnabled by remember { mutableStateOf(MukuAccessibilityService.isPermissionEnabled(ctx)) }
    var landmarkCacheBytes by remember { mutableLongStateOf(0L) }

    DisposableEffect(ctx) {
        val owner = ctx as? LifecycleOwner
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = MukuNotificationListener.isPermissionGranted(ctx)
                a11yEnabled = MukuAccessibilityService.isPermissionEnabled(ctx)
            }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        notifGranted = MukuNotificationListener.isPermissionGranted(ctx)
        a11yEnabled = MukuAccessibilityService.isPermissionEnabled(ctx)
        landmarkCacheBytes = withContext(Dispatchers.IO) { LandmarkCache.cacheSizeBytes(ctx) }
        sysuiReply = LsposedBridge.querySystemUi(ctx)
        amapReply = LsposedBridge.queryAmap(ctx)
    }

    val save: ((TransitConfig) -> TransitConfig) -> Unit = { fn ->
        LsposedBridge.updateConfig(ctx, fn)
    }

    GlassPageScaffold(title = "MukuIsland") {
        // 1. 双模式（LSPosed / 免 Root 通知方案 A）运行状态卡片
        item(key = "status") {
            val scopeActive = service != null || sysuiReply != null || amapReply != null
            val targets = remember(service) {
                runCatching { service?.runningTargets }.getOrNull().orEmpty()
            }
            val sysuiOk = sysuiReply?.contains("focusHook=true") == true
            val title = when {
                scopeActive && cfg.engineMode != EngineMode.NOTIFICATION_ONLY ->
                    "LSPosed 全量引擎激活中 · v${BuildConfig.VERSION_NAME}"
                notifGranted && a11yEnabled ->
                    "免 Root 双引擎就绪（瞬出岛 + 通知）· v${BuildConfig.VERSION_NAME}"
                notifGranted ->
                    "免 Root 通知引擎就绪（建议开启无障碍）· v${BuildConfig.VERSION_NAME}"
                else ->
                    "待激活（免 Root 请开启通知使用权）· v${BuildConfig.VERSION_NAME}"
            }
            val summary = buildString {
                append("LSPosed：").append(if (scopeActive) "已连接" else "未启用或未勾选作用域")
                if (targets.isNotEmpty()) append("（作用域进程数 ${targets.size}）")
                if (scopeActive) {
                    append("\nSystemUI 权限: ").append(if (sysuiOk) "已放行" else sysuiReply ?: "待检测")
                    append(" · 高德桥接: ").append(if (amapReply != null) "运行中" else "未启动或未勾选")
                }
                append("\n通知使用权（到站/NFC）：").append(
                    when {
                        listenerConnected -> "已授权 · 监听运行中"
                        notifGranted -> "已授权 · 待系统唤醒"
                        else -> "未授权（点下方一键开启）"
                    },
                )
                append("\n无障碍感知（开导航即出岛）：").append(
                    when {
                        a11yConnected -> "已授权 · 运行中"
                        a11yEnabled -> "已授权 · 待系统唤醒"
                        else -> "未开启（否则高德仅到站才发通知）"
                    },
                )
            }
            GlassCard {
                Column {
                    BasicComponent(
                        title = title,
                        summary = summary,
                    )
                    BasicComponent(
                        title = if (notifGranted) "通知使用权已就绪（点击可复查）" else "1. 点击授予「通知使用权」（方案 A 必开）",
                        summary = "接收高德到站播报、步骑行接驳与小米智能卡 NFC 出站扣费通知",
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                    BasicComponent(
                        title = if (a11yEnabled) "无障碍瞬时感知已就绪（点击可复查）" else "2. 点击开启「无障碍服务」（开高德导航即刻弹岛）",
                        summary = "仅监听高德地图窗口；点击「开始导航」瞬间即可读取线路与实时到站并弹岛",
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                }
            }
        }

        // 2. 实时胶囊与 HyperOS 4 展开卡片预览
        item(key = "preview") {
            SmallTitle(text = "超级岛与卡片效果预览", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                IslandPreviewCard(config = cfg)
            }
        }

        // 3. 胶囊态自定义
        item(key = "capsule") {
            SmallTitle(text = "总开关与胶囊态", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "启用 MukuIsland 公交地铁超级岛",
                        summary = "接管高德数据并统一合成为单个超级岛（ID 1239）",
                        checked = cfg.enabled,
                        onCheckedChange = { on -> save { it.copy(enabled = on) } },
                    )
                    GlassSelectPreference(
                        title = "出行数据采集方式",
                        summary = "自动模式会在无 Hook 时平滑切换至通知监听（方案 A）",
                        items = listOf(
                            "自动（优先 LSPosed，无 Hook 走方案 A）",
                            "仅 LSPosed 高德 Hook",
                            "仅方案 A 通知监听（免 Root 实测用）",
                        ),
                        selectedIndex = cfg.engineMode.value.coerceIn(0, 2),
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            save { it.copy(engineMode = EngineMode.fromValue(idx)) }
                        },
                    )
                    GlassSelectPreference(
                        title = "胶囊信息密度",
                        summary = "调整挖孔两侧灵动胶囊展示字数与紧致程度",
                        items = listOf("简洁（仅线路色标与站名/时间）", "标准（附带下一站或转向短提示）"),
                        selectedIndex = if (cfg.capsuleDensity == CapsuleDensity.COMPACT) 0 else 1,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            save {
                                it.copy(
                                    capsuleDensity = if (idx == 0) CapsuleDensity.COMPACT else CapsuleDensity.STANDARD,
                                )
                            }
                        },
                    )
                    GlassSelectPreference(
                        title = "临站高亮提醒",
                        summary = "接近换乘站或目的下车站时以琥珀色强调提醒",
                        items = listOf("关闭", "剩余 1 站时高亮", "剩余 2 站内高亮"),
                        selectedIndex = cfg.nearStopHighlight.coerceIn(0, 2),
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx -> save { it.copy(nearStopHighlight = idx) } },
                    )
                }
            }
        }

        // 4. 展开卡片与地标定制
        item(key = "card_style") {
            SmallTitle(text = "展开卡片与城市地标", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    GlassSelectPreference(
                        title = "卡片渲染引擎",
                        summary = "HyperOS 4 定制卡片可自由增减元素并融合城市地标",
                        items = listOf("HyperOS 4 定制毛玻璃卡片", "系统原生焦点模板（template_v2）"),
                        selectedIndex = if (cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER) 0 else 1,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            save {
                                it.copy(
                                    cardRenderMode = if (idx == 0) CardRenderMode.CUSTOM_HYPER else CardRenderMode.SYSTEM_TEMPLATE,
                                )
                            }
                        },
                    )
                    SwitchPreference(
                        title = "静态城市地标插画（省电版）",
                        summary = "在 HyperOS 原生通透玻璃上柔和悬浮 807×378 静态 PNG 地标；关闭则仅保留纯文字与站点进度条",
                        checked = cfg.landmarkEnabled,
                        enabled = cfg.enabled && cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER,
                        onCheckedChange = { on -> save { it.copy(landmarkEnabled = on) } },
                    )
                    SwitchPreference(
                        title = "站点分段进度条",
                        summary = "展示上车站/当前站/换乘或终点站节点轨道",
                        checked = cfg.showProgressNodes,
                        enabled = cfg.enabled && cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER,
                        onCheckedChange = { on -> save { it.copy(showProgressNodes = on) } },
                    )
                    SwitchPreference(
                        title = "大号出口与换乘徽章",
                        summary = "临近下车/出站时右侧放大展示 B 口或换乘线路芯片",
                        checked = cfg.showExitBadge,
                        enabled = cfg.enabled && cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER,
                        onCheckedChange = { on -> save { it.copy(showExitBadge = on) } },
                    )
                    SwitchPreference(
                        title = "动态「一键乘车码」按钮",
                        summary = "仅在进站前与临近下车/出站口时露出圆形扫码入口，乘车途中隐藏不挡插画",
                        checked = cfg.showQrShortcut,
                        enabled = cfg.enabled && cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER,
                        onCheckedChange = { on -> save { it.copy(showQrShortcut = on) } },
                    )
                    GlassSelectPreference(
                        title = "乘车码点击跳转目标",
                        summary = "选择点击乘车码按钮时优先拉起的扫码页",
                        items = listOf(
                            "支付宝乘车码（优先直达，未装回退高德）",
                            "高德地图内置乘车码",
                            "小米钱包 / 智能交通卡",
                        ),
                        selectedIndex = cfg.qrTarget.value.coerceIn(0, 2),
                        enabled = cfg.enabled && cfg.showQrShortcut && cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER,
                        onSelectedIndexChange = { idx ->
                            save { it.copy(qrTarget = QrTarget.fromValue(idx)) }
                        },
                    )
                    SwitchPreference(
                        title = "步行期「步行导航」按钮",
                        summary = "接驳步行未开启导航时在右下角显示快捷调起胶囊",
                        checked = cfg.showWalkButton,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> save { it.copy(showWalkButton = on) } },
                    )
                }
            }
        }

        // 5. 行程联动与 NFC
        item(key = "behavior") {
            SmallTitle(text = "步行融合与 NFC 联动", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "联程步行合入单岛",
                        summary = "开启高德联程步行导航时截取转向图标合入公交岛并压制 1236，防双岛打架",
                        checked = cfg.unifyWalkIsland,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> save { it.copy(unifyWalkIsland = on) } },
                    )
                    SwitchPreference(
                        title = "NFC 刷卡出站自动秒消",
                        summary = "捕获小米智能卡扣费通知后立即结束地铁出站提示卡（不额外加刷卡按钮）",
                        checked = cfg.nfcAutoDismiss,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> save { it.copy(nfcAutoDismiss = on) } },
                    )
                    val timeoutOptions = listOf(60, 180, 300)
                    val timeoutIdx = timeoutOptions.indexOf(cfg.subwayExitTimeoutSec).takeIf { it >= 0 } ?: 2
                    GlassSelectPreference(
                        title = "无扣费通知兜底保留时长",
                        summary = "未检测到刷卡扣费时，地铁出站卡最多保留多久后自动收起",
                        items = listOf("60 秒", "180 秒（3 分钟）", "300 秒（5 分钟，对齐 ColorOS）"),
                        selectedIndex = timeoutIdx,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            save { it.copy(subwayExitTimeoutSec = timeoutOptions[idx]) }
                        },
                    )
                }
            }
        }

        // 6. 高级与排障
        item(key = "advanced") {
            SmallTitle(text = "高级与诊断", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "隐藏桌面图标",
                        summary = "隐藏后仍可在 LSPosed 管理器模块列表点击设置进入 MukuIsland",
                        checked = cfg.hideLauncherIcon,
                        onCheckedChange = { on -> save { it.copy(hideLauncherIcon = on) } },
                    )
                    SwitchPreference(
                        title = "详细运行日志",
                        summary = "仅在排查高德字段变化或实车状态机异常时开启",
                        checked = cfg.verboseLog,
                        onCheckedChange = { on -> save { it.copy(verboseLog = on) } },
                    )
                    BasicComponent(
                        title = "清理地标图片缓存",
                        summary = if (landmarkCacheBytes > 0L) {
                            "当前设置端缓存约 ${landmarkCacheBytes / 1024} KB（点击清理）"
                        } else {
                            "当前无本地地标缓存"
                        },
                        onClick = {
                            LandmarkCache.clearAll(ctx)
                            landmarkCacheBytes = 0L
                        },
                    )
                    ArrowPreference(
                        title = "实车调试与载荷抓包面板",
                        summary = "推送真机超级岛测试卡、模拟 NFC 出站消卡与查看高德/SystemUI 实时日志",
                        onClick = onOpenDebug,
                    )
                }
            }
        }
    }
}
