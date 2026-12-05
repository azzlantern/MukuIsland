package com.mukutobi233.island.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mukutobi233.island.BuildConfig
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.sysui.FocusPermissionHelper
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 极简「主页」目录页：顶部状态 Hero 卡 + 总开关 + 四个核心二级入口。
 */
@Composable
internal fun HomeTabPage(
    cfg: TransitConfig,
    bottomSpacer: Dp,
    scopeActive: Boolean,
    sysuiOk: Boolean,
    notifGranted: Boolean,
    a11yEnabled: Boolean,
    focusState: FocusPermissionHelper.FocusPermissionState,
    onRefresh: () -> Unit,
    onSave: (((TransitConfig) -> TransitConfig) -> Unit),
    onOpenCardStyle: () -> Unit,
    onOpenTripNfc: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    val focusReady = focusState.canShowFocus || sysuiOk || (focusState.shizukuReady && cfg.shizukuXmsfBypass)
    val moduleReady = scopeActive && cfg.engineMode != EngineMode.NOTIFICATION_ONLY
    val rootlessReady = notifGranted && a11yEnabled && focusState.postNotificationsGranted && focusReady
    val heroReady = moduleReady || rootlessReady
    val heroTitle = when {
        moduleReady -> "模块已激活"
        rootlessReady -> "免 Root 已就绪"
        else -> "需授予权限"
    }

    GlassPageScaffold(
        title = "MukuIsland",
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
        item(key = "home_hero") {
            StatusHeroCard(
                title = heroTitle,
                version = "v${BuildConfig.VERSION_NAME}",
                ready = heroReady,
                onClick = onOpenPermissions,
            )
        }

        item(key = "home_master_switch") {
            GlassCard {
                SwitchPreference(
                    title = "启用超级岛",
                    summary = "接管高德公交地铁导航",
                    checked = cfg.enabled,
                    onCheckedChange = { on -> onSave { it.copy(enabled = on) } },
                )
            }
        }

        item(key = "home_features") {
            GlassCard {
                Column {
                    ArrowPreference(
                        title = "超级岛与卡片",
                        summary = "效果预览、胶囊、地标与乘车码",
                        onClick = onOpenCardStyle,
                    )
                    ArrowPreference(
                        title = "行程与 NFC 联动",
                        summary = "步行融合、临站高亮与出站秒消",
                        onClick = onOpenTripNfc,
                    )
                    ArrowPreference(
                        title = "免 Root 与权限",
                        summary = "Shizuku、通知使用权与无障碍",
                        onClick = onOpenPermissions,
                    )
                }
            }
        }

        item(key = "home_debug") {
            GlassCard {
                ArrowPreference(
                    title = "实车调试",
                    summary = "推送测试岛与查看运行日志",
                    onClick = onOpenDebug,
                )
            }
        }
    }
}

@Composable
private fun StatusHeroCard(
    title: String,
    version: String,
    ready: Boolean,
    onClick: () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val accent = if (ready) MiuixTheme.colorScheme.primary else Color(0xFFD97706)
    val bgTint = if (ready) {
        accent.copy(alpha = if (isDark) 0.22f else 0.12f)
    } else {
        Color(0xFFF59E0B).copy(alpha = if (isDark) 0.20f else 0.13f)
    }
    val watermarkTint = accent.copy(alpha = if (isDark) 0.20f else 0.15f)
    val subColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.68f)

    GlassCard {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgTint)
                .clickable(onClick = onClick),
        ) {
            // 右下角大号半透明水印图标（就绪勾号 ✓ / 缺权限感叹号 !）
            Canvas(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 10.dp)
                    .size(84.dp),
            ) {
                val strokePx = 7.dp.toPx()
                drawCircle(
                    color = watermarkTint,
                    radius = size.minDimension * 0.44f,
                    style = Stroke(width = strokePx * 0.72f),
                )
                if (ready) {
                    val path = Path().apply {
                        moveTo(size.width * 0.28f, size.height * 0.52f)
                        lineTo(size.width * 0.44f, size.height * 0.67f)
                        lineTo(size.width * 0.73f, size.height * 0.35f)
                    }
                    drawPath(
                        path = path,
                        color = watermarkTint,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                } else {
                    drawLine(
                        color = watermarkTint,
                        start = Offset(size.width * 0.50f, size.height * 0.28f),
                        end = Offset(size.width * 0.50f, size.height * 0.56f),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(
                        color = watermarkTint,
                        radius = strokePx * 0.58f,
                        center = Offset(size.width * 0.50f, size.height * 0.71f),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = version,
                    fontSize = 13.sp,
                    color = subColor,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "MukuIsland",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                )
            }
        }
    }
}
