package com.mukutobi233.island.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mukutobi233.island.prefs.CapsuleDensity
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.QrTarget
import com.mukutobi233.island.prefs.TransitConfig
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class ChipTone { SUCCESS, WARNING, INFO, NEUTRAL }

internal data class StatusChipData(
    val label: String,
    val detail: String,
    val tone: ChipTone,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatusChipRow(chips: List<StatusChipData>) {
    val surface = MiuixTheme.colorScheme.surface
    val dark = 0.2126f * surface.red + 0.7152f * surface.green + 0.0722f * surface.blue < 0.5f

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chips.forEach { chip ->
            val (bg, fg, dot) = when (chip.tone) {
                ChipTone.SUCCESS -> Triple(
                    if (dark) Color(0x2610B981) else Color(0x1810B981),
                    if (dark) Color(0xFF6EE7B7) else Color(0xFF047857),
                    Color(0xFF10B981),
                )

                ChipTone.WARNING -> Triple(
                    if (dark) Color(0x26F59E0B) else Color(0x18D97706),
                    if (dark) Color(0xFFFCD34D) else Color(0xFFB45309),
                    Color(0xFFF59E0B),
                )

                ChipTone.INFO -> Triple(
                    if (dark) Color(0x283B82F6) else Color(0x182563EB),
                    if (dark) Color(0xFF93C5FD) else Color(0xFF1D4ED8),
                    Color(0xFF3B82F6),
                )

                ChipTone.NEUTRAL -> Triple(
                    if (dark) Color(0x1F94A3B8) else Color(0x14475569),
                    if (dark) Color(0xFFCBD5E1) else Color(0xFF475569),
                    Color(0xFF94A3B8),
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dot),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${chip.label}·${chip.detail}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                )
            }
        }
    }
}

/**
 * 二级页 A：卡片外观与胶囊定制。
 * - 支持对仅自定义毛玻璃生效的 3 项特性进行平滑条件折叠；
 * - 彻底解除「一键乘车码」及其跳转目标对自定义卡片的硬绑定，免 Root 官方模板下同样可用。
 */
@Composable
internal fun CardAppearanceSubPage(
    cfg: TransitConfig,
    customAllowed: Boolean,
    scopeActive: Boolean,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onBack: () -> Unit,
) {
    val customChosen = cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER
    val rootlessAutoDowngrade = customChosen && !customAllowed

    GlassPageScaffold(title = "卡片外观与胶囊定制", onBack = onBack) {
        item(key = "capsule_group") {
            SmallTitle(text = "胶囊态与提醒", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    GlassSelectPreference(
                        title = "胶囊信息密度",
                        summary = "调整状态栏挖孔两侧灵动胶囊展示字数与紧凑度",
                        items = listOf("简洁（仅线路色标与站名/时间）", "标准（附带下一站或转向短提示）"),
                        selectedIndex = if (cfg.capsuleDensity == CapsuleDensity.COMPACT) 0 else 1,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            onSave {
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
                        onSelectedIndexChange = { idx ->
                            onSave { it.copy(nearStopHighlight = idx) }
                        },
                    )
                }
            }
        }

        item(key = "card_render_group") {
            SmallTitle(text = "展开卡片渲染样式", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    val renderSummary = when {
                        !customChosen -> "已选择官方标准焦点模板（param_v2）"
                        rootlessAutoDowngrade -> "当前免 Root 尚未激活 SystemUI Hook，下发时自动降级为官方标准模板"
                        else -> "已启用 HyperOS 4 定制毛玻璃卡片与 4 套 RemoteViews"
                    }
                    GlassSelectPreference(
                        title = "卡片渲染引擎",
                        summary = renderSummary,
                        items = listOf("HyperOS 4 定制毛玻璃卡片", "系统原生焦点模板（template_v2）"),
                        selectedIndex = if (customChosen) 0 else 1,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            onSave {
                                it.copy(
                                    cardRenderMode = if (idx == 0) CardRenderMode.CUSTOM_HYPER else CardRenderMode.SYSTEM_TEMPLATE,
                                )
                            }
                        },
                    )

                    AnimatedVisibility(
                        visible = customChosen && customAllowed,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column {
                            SwitchPreference(
                                title = "静态城市地标插画（省电版）",
                                summary = "在 HyperOS 通透玻璃右上角融合 807×378 静态地标或日夜车站插画",
                                checked = cfg.landmarkEnabled,
                                enabled = cfg.enabled,
                                onCheckedChange = { on -> onSave { it.copy(landmarkEnabled = on) } },
                            )
                            SwitchPreference(
                                title = "站点分段进度条",
                                summary = "展示 16dp 极简纯白几何轨道与 1 对 1 站点节点圆点",
                                checked = cfg.showProgressNodes,
                                enabled = cfg.enabled,
                                onCheckedChange = { on -> onSave { it.copy(showProgressNodes = on) } },
                            )
                            SwitchPreference(
                                title = "大号出口与换乘徽章",
                                summary = "非乘车码展示时机下在右侧放大提示出站口或换乘线路芯片",
                                checked = cfg.showExitBadge,
                                enabled = cfg.enabled,
                                onCheckedChange = { on -> onSave { it.copy(showExitBadge = on) } },
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = !customAllowed,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        val hintTitle = if (rootlessAutoDowngrade) {
                            "免 Root 模式下已自动收起定制专属项"
                        } else {
                            "当前使用系统原生焦点模板"
                        }
                        val hintSummary = if (!scopeActive || cfg.engineMode == EngineMode.NOTIFICATION_ONLY) {
                            "3D 城市地标、分段几何进度条与大号出口徽章仅在 LSPosed SystemUI Hook 激活时生效，您的偏好已保留。"
                        } else {
                            "已收起仅对定制毛玻璃卡片生效的图层选项。"
                        }
                        BasicComponent(title = hintTitle, summary = hintSummary)
                    }
                }
            }
        }

        item(key = "actions_group") {
            SmallTitle(text = "卡片快捷按钮", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "动态「一键乘车码」按钮",
                        summary = "候车与临近出站时露出快捷扫码入口（定制卡片展示圆形浮钮，官方标准模板自动注入 Action）",
                        checked = cfg.showQrShortcut,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> onSave { it.copy(showQrShortcut = on) } },
                    )
                    AnimatedVisibility(
                        visible = cfg.showQrShortcut,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        GlassSelectPreference(
                            title = "乘车码点击跳转目标",
                            summary = "选择点击乘车码按钮时优先拉起的扫码页",
                            items = listOf(
                                "支付宝乘车码（优先直达，未装回退高德）",
                                "高德地图内置乘车码",
                                "小米钱包 / 智能交通卡",
                            ),
                            selectedIndex = cfg.qrTarget.value.coerceIn(0, 2),
                            enabled = cfg.enabled,
                            onSelectedIndexChange = { idx ->
                                onSave { it.copy(qrTarget = QrTarget.fromValue(idx)) }
                            },
                        )
                    }
                    SwitchPreference(
                        title = "步行期「步行导航」按钮",
                        summary = "接驳步行未开启导航时展示快捷调起按钮",
                        checked = cfg.showWalkButton,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> onSave { it.copy(showWalkButton = on) } },
                    )
                }
            }
        }
    }
}

/**
 * 二级页 B：行程联动与 NFC 消卡。
 */
@Composable
internal fun TripAndNfcSubPage(
    cfg: TransitConfig,
    lspAmapActive: Boolean,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onBack: () -> Unit,
) {
    val walkMergeEffective = cfg.enabled && lspAmapActive
    val timeoutOptions = listOf(60, 180, 300)
    val timeoutIdx = timeoutOptions.indexOf(cfg.subwayExitTimeoutSec).takeIf { it >= 0 } ?: 2

    GlassPageScaffold(title = "行程联动与 NFC 消卡", onBack = onBack) {
        item(key = "walk_merge") {
            SmallTitle(text = "联程接驳", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "联程步行合入单岛",
                        summary = if (lspAmapActive) {
                            "开启高德联程步行导航时截取转向图标合入公交岛并压制 1236，避免双岛并存"
                        } else {
                            "仅 LSPosed 模式生效（免 Root 下无法跨进程压制高德 1236 原生步行岛）"
                        },
                        checked = cfg.unifyWalkIsland,
                        enabled = walkMergeEffective,
                        onCheckedChange = { on -> onSave { it.copy(unifyWalkIsland = on) } },
                    )
                }
            }
        }

        item(key = "nfc_exit") {
            SmallTitle(text = "NFC 出站与消卡兜底", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "NFC 刷卡出站自动秒消",
                        summary = "捕获小米智能卡扣费通知后立即结束地铁出站提示卡（支持免 Root 与 LSPosed）",
                        checked = cfg.nfcAutoDismiss,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> onSave { it.copy(nfcAutoDismiss = on) } },
                    )
                    GlassSelectPreference(
                        title = "无扣费通知兜底保留时长",
                        summary = "未检测到刷卡扣费通知时，地铁出站卡最多保留多久后自动收起",
                        items = listOf("60 秒", "180 秒（3 分钟）", "300 秒（5 分钟，对齐 ColorOS）"),
                        selectedIndex = timeoutIdx,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            onSave { it.copy(subwayExitTimeoutSec = timeoutOptions[idx]) }
                        },
                    )
                }
            }
        }
    }
}

internal fun buildOverviewCardSummary(cfg: TransitConfig, customAllowed: Boolean): String {
    val renderLabel = when {
        cfg.cardRenderMode == CardRenderMode.SYSTEM_TEMPLATE -> "官方标准模板"
        !customAllowed -> "官方标准模板（免 Root 自动）"
        else -> "定制毛玻璃"
    }
    val densityLabel = if (cfg.capsuleDensity == CapsuleDensity.COMPACT) "简洁胶囊" else "标准胶囊"
    val qrLabel = if (cfg.showQrShortcut) "含乘车码" else "无乘车码"
    return "$renderLabel · $densityLabel · $qrLabel"
}

internal fun buildTripSummary(cfg: TransitConfig): String {
    val nfcLabel = if (cfg.nfcAutoDismiss) "NFC 秒消已开启" else "NFC 秒消已关闭"
    return "$nfcLabel · 兜底 ${cfg.subwayExitTimeoutSec}s"
}

internal val OverviewNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Overview",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4f, 6.5f)
            curveTo(4f, 5.12f, 5.12f, 4f, 6.5f, 4f)
            horizontalLineTo(17.5f)
            curveTo(18.88f, 4f, 20f, 5.12f, 20f, 6.5f)
            verticalLineTo(12.5f)
            curveTo(20f, 13.88f, 18.88f, 15f, 17.5f, 15f)
            horizontalLineTo(6.5f)
            curveTo(5.12f, 15f, 4f, 13.88f, 4f, 12.5f)
            close()
            moveTo(6.5f, 19f)
            horizontalLineTo(17.5f)
            moveTo(8f, 9.5f)
            horizontalLineTo(16f)
        }
    }.build()
}

internal val SettingsNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Settings",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4f, 7f)
            horizontalLineTo(10f)
            moveTo(14f, 7f)
            horizontalLineTo(20f)
            moveTo(12f, 4.75f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 12f, 9.25f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 12f, 4.75f)
            moveTo(4f, 17f)
            horizontalLineTo(13f)
            moveTo(17f, 17f)
            horizontalLineTo(20f)
            moveTo(15f, 14.75f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 15f, 19.25f)
            arcTo(2.25f, 2.25f, 0f, isMoreThanHalf = true, isPositiveArc = false, 15f, 14.75f)
        }
    }.build()
}
