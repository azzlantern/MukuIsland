package com.mukutobi233.island.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.sysui.FocusPermissionHelper
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 二级子页：「免 Root 与权限」。
 * 主界面列表保持极简单行文案，底层诊断明细放入弹窗查看。
 */
@Composable
internal fun PermissionsSubPage(
    cfg: TransitConfig,
    scopeActive: Boolean,
    sysuiOk: Boolean,
    listenerConnected: Boolean,
    a11yConnected: Boolean,
    notifGranted: Boolean,
    a11yEnabled: Boolean,
    focusState: FocusPermissionHelper.FocusPermissionState,
    shizukuFeedback: String?,
    shizukuWorking: Boolean,
    xmsfRestoreFeedback: String?,
    xmsfRestoring: Boolean,
    onRefresh: () -> Unit,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onRequestPostNotif: () -> Unit,
    onOpenNotifListener: () -> Unit,
    onOpenA11y: () -> Unit,
    onTriggerShizuku: () -> Unit,
    onRestoreXmsf: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onBack: () -> Unit,
) {
    var detailTitle by remember { mutableStateOf<String?>(null) }
    var detailMessage by remember { mutableStateOf<String?>(null) }

    GlassPageScaffold(
        title = "免 Root 与权限",
        onBack = onBack,
        actions = {
            IconButton(onClick = onRefresh) {
                Icon(
                    painter = rememberVectorPainter(RefreshNavIcon),
                    contentDescription = "刷新权限",
                    tint = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier.size(21.dp),
                )
            }
        },
    ) {
        item(key = "perm_base") {
            SmallTitle(text = "基础权限", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    BasicComponent(
                        title = "通知发送",
                        summary = if (focusState.postNotificationsGranted) "已授权（点击调整设置）" else "未授权（点击立即授权）",
                        onClick = onRequestPostNotif,
                    )
                    BasicComponent(
                        title = "通知使用权",
                        summary = when {
                            listenerConnected -> "运行中（点击查看设置）"
                            notifGranted -> "已授权（点击复查设置）"
                            else -> "未开启（点击授予权限）"
                        },
                        onClick = onOpenNotifListener,
                    )
                    BasicComponent(
                        title = "无障碍感知",
                        summary = when {
                            a11yConnected -> "运行中（点击查看设置）"
                            a11yEnabled -> "已开启（点击复查设置）"
                            else -> "未开启（点击授予权限）"
                        },
                        onClick = onOpenA11y,
                    )
                }
            }
        }

        item(key = "perm_focus_shizuku") {
            SmallTitle(text = "超级岛与 Shizuku", modifier = Modifier.padding(horizontal = 4.dp))
            GlassCard {
                Column {
                    BasicComponent(
                        title = "模块状态",
                        summary = when {
                            sysuiOk -> "系统界面与高德已激活"
                            scopeActive -> "已激活部分模块作用域"
                            else -> "免 Root 模式运行中"
                        },
                        onClick = {
                            detailTitle = "模块与系统状态"
                            detailMessage = buildString {
                                append("LSPosed 作用域：").append(if (scopeActive) "已激活" else "未启用").append("\n")
                                append("SystemUI 自定义放行：").append(if (sysuiOk) "已放行" else "未放行").append("\n")
                                append("焦点协议版本：v").append(focusState.focusProtocol).append("\n")
                                append("标准焦点（canShowFocus）：").append(focusState.canShowFocus)
                                focusState.canCustomFocus?.let { append("\n定制焦点（canCustomFocus）：").append(it) }
                            }
                        },
                    )
                    BasicComponent(
                        title = "焦点通知权限",
                        summary = when {
                            shizukuWorking -> "正在通过 Shizuku 检测…"
                            sysuiOk || focusState.canShowFocus -> "已放行（点击复查状态）"
                            focusState.shizukuReady -> "Shizuku 就绪（点击测试）"
                            focusState.shizukuRunning -> "点击请求 Shizuku 授权"
                            focusState.shizukuInstalled -> "请先启动 Shizuku 服务"
                            else -> "未安装 Shizuku（点击查看）"
                        },
                        onClick = {
                            if (!focusState.shizukuInstalled && !shizukuFeedback.isNullOrBlank()) {
                                detailTitle = "焦点权限诊断"
                                detailMessage = shizukuFeedback
                            } else {
                                onTriggerShizuku()
                            }
                        },
                    )
                    if (!shizukuFeedback.isNullOrBlank()) {
                        BasicComponent(
                            title = "查看检测结果",
                            summary = "点击查看最近一次 Shizuku 明细",
                            onClick = {
                                detailTitle = "Shizuku 通道检测明细"
                                detailMessage = shizukuFeedback
                            },
                        )
                    }
                    if (focusState.shizukuInstalled && (!focusState.shizukuRunning || !focusState.shizukuGranted)) {
                        BasicComponent(
                            title = "打开 Shizuku",
                            summary = "前往启动或授权当前应用",
                            onClick = onOpenShizukuApp,
                        )
                    }
                    SwitchPreference(
                        title = "云控临时绕过",
                        summary = "标准模式发岛时短暂阻断云控",
                        checked = cfg.shizukuXmsfBypass,
                        onCheckedChange = { on -> onSave { it.copy(shizukuXmsfBypass = on) } },
                    )
                    BasicComponent(
                        title = "恢复系统框架网",
                        summary = if (xmsfRestoring) "正在执行联网恢复…" else "手动恢复小米服务框架联网",
                        onClick = {
                            onRestoreXmsf()
                            xmsfRestoreFeedback?.let { msg ->
                                detailTitle = "联网恢复状态"
                                detailMessage = msg
                            }
                        },
                    )
                    if (!xmsfRestoreFeedback.isNullOrBlank()) {
                        BasicComponent(
                            title = "上次恢复结果",
                            summary = "点击查看联网恢复明细",
                            onClick = {
                                detailTitle = "联网恢复明细"
                                detailMessage = xmsfRestoreFeedback
                            },
                        )
                    }
                }
            }
        }
    }

    val dlgTitle = detailTitle
    val dlgBody = detailMessage
    if (dlgTitle != null && dlgBody != null) {
        Dialog(onDismissRequest = { detailTitle = null }) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = dlgTitle,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = dlgBody,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "关闭",
                            onClick = { detailTitle = null },
                        )
                    }
                }
            }
        }
    }
}
