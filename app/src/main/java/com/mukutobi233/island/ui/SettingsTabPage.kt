package com.mukutobi233.island.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.TransitConfig
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 轻量「设置」Tab：对标系统设置的极简四分组清单。
 */
@Composable
internal fun SettingsTabPage(
    cfg: TransitConfig,
    bottomSpacer: Dp,
    scopeActive: Boolean,
    landmarkCacheBytes: Long,
    onRefresh: () -> Unit,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onClearCache: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    GlassPageScaffold(
        title = "设置",
        extraBottomPadding = bottomSpacer,
        includeBottomInsets = false,
        actions = {
            IconButton(onClick = onRefresh) {
                Icon(
                    painter = rememberVectorPainter(RefreshNavIcon),
                    contentDescription = "刷新状态",
                    tint = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier.size(21.dp),
                )
            }
        },
    ) {
        item(key = "settings_engine") {
            SmallTitle(text = "引擎", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    GlassSelectPreference(
                        title = "出行数据采集",
                        summary = "选择行程数据读取来源",
                        items = listOf("自动切换", "仅高德模块", "仅通知监听"),
                        selectedIndex = cfg.engineMode.value.coerceIn(0, 2),
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            onSave { it.copy(engineMode = EngineMode.fromValue(idx)) }
                        },
                    )
                    GlassSelectPreference(
                        title = "卡片渲染方式",
                        summary = "选择超级岛展开视觉样式",
                        items = listOf("定制毛玻璃卡片", "系统标准模板"),
                        selectedIndex = if (cfg.cardRenderMode == CardRenderMode.CUSTOM_HYPER) 0 else 1,
                        enabled = cfg.enabled,
                        onSelectedIndexChange = { idx ->
                            onSave {
                                it.copy(
                                    cardRenderMode = if (idx == 0) {
                                        CardRenderMode.CUSTOM_HYPER
                                    } else {
                                        CardRenderMode.SYSTEM_TEMPLATE
                                    },
                                )
                            }
                        },
                    )
                }
            }
        }

        item(key = "settings_app") {
            SmallTitle(text = "应用", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    if (scopeActive) {
                        SwitchPreference(
                            title = "隐藏桌面图标",
                            summary = "可在模块管理器中打开",
                            checked = cfg.hideLauncherIcon,
                            onCheckedChange = { on -> onSave { it.copy(hideLauncherIcon = on) } },
                        )
                    }
                    BasicComponent(
                        title = "清理地标缓存",
                        summary = if (landmarkCacheBytes > 0L) {
                            "当前缓存 ${landmarkCacheBytes / 1024} KB"
                        } else {
                            "暂无本地地标缓存"
                        },
                        onClick = onClearCache,
                    )
                }
            }
        }

        item(key = "settings_debug") {
            SmallTitle(text = "调试", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                SwitchPreference(
                    title = "详细运行日志",
                    summary = "记录状态流转便于排查问题",
                    checked = cfg.verboseLog,
                    onCheckedChange = { on -> onSave { it.copy(verboseLog = on) } },
                )
            }
        }

        item(key = "settings_about") {
            SmallTitle(text = "关于", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                ArrowPreference(
                    title = "关于 MukuIsland",
                    summary = "版本信息、设备环境与开源致谢",
                    onClick = onOpenAbout,
                )
            }
        }
    }
}
