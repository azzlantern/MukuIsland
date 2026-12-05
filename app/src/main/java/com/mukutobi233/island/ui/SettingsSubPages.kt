package com.mukutobi233.island.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mukutobi233.island.prefs.CapsuleDensity
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.QrTarget
import com.mukutobi233.island.prefs.TransitConfig
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 二级页 A：「超级岛与卡片」。
 * 顶部展示实时效果预览，下方配置胶囊、定制图层与快捷按钮。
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
    val previewNotice = when {
        !customChosen -> "当前使用系统标准样式（此处预览定制效果）"
        !customAllowed -> "免 Root 自动降级为系统样式（此处预览定制）"
        else -> null
    }

    GlassPageScaffold(title = "超级岛与卡片", onBack = onBack) {
        item(key = "card_preview") {
            SmallTitle(text = "效果预览", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                IslandPreviewCard(
                    config = cfg,
                    effectiveStandardTemplate = !customAllowed,
                    downgradeNotice = previewNotice,
                )
            }
        }

        item(key = "capsule_group") {
            SmallTitle(text = "胶囊与提醒", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    GlassSelectPreference(
                        title = "胶囊信息密度",
                        summary = "控制挖孔两侧文字紧凑度",
                        items = listOf("简洁", "标准"),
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
                        summary = "临近下车或换乘时高亮提示",
                        items = listOf("关闭", "余 1 站", "余 2 站"),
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
            SmallTitle(text = "卡片外观", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    AnimatedVisibility(
                        visible = customChosen && customAllowed,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column {
                            SwitchPreference(
                                title = "城市地标插画",
                                summary = "卡片右上角融合城市地标",
                                checked = cfg.landmarkEnabled,
                                enabled = cfg.enabled,
                                onCheckedChange = { on -> onSave { it.copy(landmarkEnabled = on) } },
                            )
                            SwitchPreference(
                                title = "站点分段进度",
                                summary = "展示几何轨道与站点圆点",
                                checked = cfg.showProgressNodes,
                                enabled = cfg.enabled,
                                onCheckedChange = { on -> onSave { it.copy(showProgressNodes = on) } },
                            )
                            SwitchPreference(
                                title = "出口与换乘标",
                                summary = "卡片右侧突出提示出口换乘",
                                checked = cfg.showExitBadge,
                                enabled = cfg.enabled,
                                onCheckedChange = { on -> onSave { it.copy(showExitBadge = on) } },
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = !customAllowed || !customChosen,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        BasicComponent(
                            title = "定制图层已收起",
                            summary = if (!scopeActive) {
                                "定制图层仅在激活模块后生效"
                            } else {
                                "切换到定制样式可调整专属图层"
                            },
                        )
                    }
                }
            }
        }

        item(key = "actions_group") {
            SmallTitle(text = "快捷按钮", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "一键乘车码",
                        summary = "候车与出站时显示扫码入口",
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
                            title = "乘车码跳转",
                            summary = "选择点击乘车码打开的应用",
                            items = listOf("支付宝", "高德地图", "小米钱包"),
                            selectedIndex = cfg.qrTarget.value.coerceIn(0, 2),
                            enabled = cfg.enabled,
                            onSelectedIndexChange = { idx ->
                                onSave { it.copy(qrTarget = QrTarget.fromValue(idx)) }
                            },
                        )
                    }
                    SwitchPreference(
                        title = "步行导航按钮",
                        summary = "步行接驳时显示导航入口",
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
 * 二级页 B：「行程与 NFC 联动」。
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

    GlassPageScaffold(title = "行程与 NFC 联动", onBack = onBack) {
        item(key = "walk_merge") {
            SmallTitle(text = "联程接驳", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                SwitchPreference(
                    title = "联程步行合入",
                    summary = if (lspAmapActive) {
                        "压制原步行岛并合入主卡"
                    } else {
                        "仅高德模块激活时生效"
                    },
                    checked = cfg.unifyWalkIsland,
                    enabled = walkMergeEffective,
                    onCheckedChange = { on -> onSave { it.copy(unifyWalkIsland = on) } },
                )
            }
        }

        item(key = "nfc_exit") {
            SmallTitle(text = "NFC 出站消卡", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    SwitchPreference(
                        title = "NFC 出站秒消",
                        summary = "刷卡扣费后自动收起出站岛",
                        checked = cfg.nfcAutoDismiss,
                        enabled = cfg.enabled,
                        onCheckedChange = { on -> onSave { it.copy(nfcAutoDismiss = on) } },
                    )
                    GlassSelectPreference(
                        title = "出站兜底时长",
                        summary = "未刷卡时出站卡最长保留时长",
                        items = listOf("60 秒", "180 秒", "300 秒"),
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
