package com.mukutobi233.island.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mukutobi233.island.island.TransitDrawables
import com.mukutobi233.island.prefs.CapsuleDensity
import com.mukutobi233.island.prefs.TransitConfig
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class PreviewStage(
    val tab: String,
    val lineBadge: String,
    val headerChip: String,
    val lineColor: Color,
    val capsuleLeft: String,
    val capsuleRight: String,
    val capsuleGray: String,
    val headerLine: String,
    val headerEta: String,
    val primary: String,
    val secondary: String,
    val rightBadge: String,
    val nodes: List<String>,
    val activeNode: Int,
    val remainStops: Int,
    val betweenNodes: Boolean = false,
    val trackFillRatio: Float = -1f,
    val transferBadgeNodeIdx: Int = -1,
    val transferBadgeText: String = "",
    val transferBadgeColor: Color = Color.Transparent,
    val showQrEligible: Boolean = false,
    val walkButton: String = "",
)

private val PREVIEW_STAGES = listOf(
    PreviewStage(
        tab = "公交候车",
        lineBadge = "56",
        headerChip = "56路",
        lineColor = Color(0xFF4A86FF),
        capsuleLeft = "往南湖汽车站",
        capsuleRight = "3分钟",
        capsuleGray = "2站",
        headerLine = "往南湖汽车站",
        headerEta = "3分钟",
        primary = "芙蓉桥",
        secondary = "距2站 · 下班 距5站 8分钟",
        rightBadge = "",
        nodes = listOf("来车·距2站", "芙蓉桥"),
        activeNode = 1,
        remainStops = -1,
        trackFillRatio = 0.60f,
        showQrEligible = true,
    ),
    PreviewStage(
        tab = "乘车",
        lineBadge = "2",
        headerChip = "2号线",
        lineColor = Color(0xFF004B87),
        capsuleLeft = "下一站",
        capsuleRight = "复兴门",
        capsuleGray = "",
        headerLine = "往积水潭",
        headerEta = "余 1 站 · 约3分",
        primary = "下一站 复兴门",
        secondary = "1站 复兴门换乘 · 13:45到达",
        rightBadge = "换 1",
        nodes = listOf("阜成门", "复兴门·换", "西单"),
        activeNode = 1,
        remainStops = 1,
        betweenNodes = true,
        transferBadgeNodeIdx = 1,
        transferBadgeText = "1",
        transferBadgeColor = Color(0xFFA4343A),
    ),
    PreviewStage(
        tab = "换乘",
        lineBadge = "1",
        headerChip = "1号线",
        lineColor = Color(0xFFA4343A),
        capsuleLeft = "换乘",
        capsuleRight = "往环球度假区",
        capsuleGray = "",
        headerLine = "往环球度假区",
        headerEta = "换乘站",
        primary = "准备换乘",
        secondary = "地铁1号线(往环球度假区)",
        rightBadge = "换 1",
        nodes = listOf("阜成门", "复兴门·换", "西单"),
        activeNode = 1,
        remainStops = 0,
        transferBadgeNodeIdx = 1,
        transferBadgeText = "1",
        transferBadgeColor = Color(0xFFA4343A),
    ),
    PreviewStage(
        tab = "出站(NFC)",
        lineBadge = "B口",
        headerChip = "1号线",
        lineColor = Color(0xFFA4343A),
        capsuleLeft = "",
        capsuleRight = "天安门东",
        capsuleGray = "",
        headerLine = "天安门东",
        headerEta = "已到站",
        primary = "天安门东",
        secondary = "碰 NFC 刷卡出站后将自动秒消",
        rightBadge = "B口",
        nodes = emptyList(),
        activeNode = 0,
        remainStops = 0,
        showQrEligible = true,
    ),
    PreviewStage(
        tab = "步行",
        lineBadge = "步",
        headerChip = "步行",
        lineColor = Color(0xFF4A86FF),
        capsuleLeft = "步行至",
        capsuleRight = "天安门东",
        capsuleGray = "",
        headerLine = "共步行 420 米，6 分钟",
        headerEta = "",
        primary = "步行至 天安门东",
        secondary = "我的位置 → 天安门东(B口)",
        rightBadge = "",
        nodes = listOf("我的位置", "天安门东(B口)"),
        activeNode = 0,
        remainStops = -1,
        trackFillRatio = 0.25f,
        walkButton = "步行导航",
    ),
)

@Composable
fun IslandPreviewCard(
    config: TransitConfig,
    effectiveStandardTemplate: Boolean = false,
    downgradeNotice: String? = null,
) {
    var selected by remember { mutableIntStateOf(1) }
    val stage = PREVIEW_STAGES[selected]

    val systemDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val cardDark = systemDark
    val cardBg = if (systemDark) Color(0xFF1E222A) else Color(0xFFF6F8FC)
    val primaryText = if (cardDark) Color.White else Color(0xFF0F172A)
    val secondaryText = if (cardDark) Color(0xB8FFFFFF) else Color(0x990F172A)
    val nearHighlight = config.nearStopHighlight > 0 && stage.remainStops in 1..config.nearStopHighlight
    val etaColor = if (nearHighlight) Color(0xFFF59E0B) else primaryText

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
    ) {
        // 状态切换胶囊条
        if (!downgradeNotice.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (systemDark) Color(0x1FF59E0B) else Color(0x18D97706))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(
                    text = downgradeNotice,
                    fontSize = 11.sp,
                    color = if (systemDark) Color(0xFFFCD34D) else Color(0xFFB45309),
                    lineHeight = 15.sp,
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PREVIEW_STAGES.forEachIndexed { idx, item ->
                val active = idx == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (active) MiuixTheme.colorScheme.primary
                            else if (systemDark) Color(0x1FFFFFFF) else Color(0x140F172A),
                        )
                        .clickable { selected = idx }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = item.tab,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) Color.White else MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 1. 状态栏胶囊态预览（围绕手机挖孔）
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF090B0E))
                    .border(
                        width = if (nearHighlight) 1.dp else 0.5.dp,
                        color = if (nearHighlight) Color(0xFFF59E0B) else Color(0x33FFFFFF),
                        shape = RoundedCornerShape(22.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(stage.lineColor)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stage.lineBadge,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
                if (config.capsuleDensity == CapsuleDensity.STANDARD && stage.capsuleLeft.isNotEmpty()) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stage.capsuleLeft,
                        fontSize = 11.sp,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(12.dp))
                // 前摄挖孔示意
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F242D)),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stage.capsuleRight,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (nearHighlight) Color(0xFFFBBF24) else Color.White,
                    maxLines = 1,
                )
                if (config.capsuleDensity == CapsuleDensity.STANDARD && stage.capsuleGray.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stage.capsuleGray,
                        fontSize = 11.sp,
                        color = Color(0x99FFFFFF),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 2. HyperOS 4 展开卡实时预览
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(cardBg)
                .border(
                    width = 0.8.dp,
                    color = if (cardDark) Color(0x26FFFFFF) else Color(0x14000000),
                    shape = RoundedCornerShape(22.dp),
                ),
        ) {
            // 静态城市地标插画模拟背景层（当开启地标插画时显现）
            if (config.landmarkEnabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .width(170.dp)
                        .height(82.dp)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, stage.lineColor.copy(alpha = 0.25f)),
                            ),
                        ),
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val base = Color(0x38FFFFFF)
                        drawRect(base, topLeft = Offset(size.width * 0.45f, size.height * 0.45f), size = androidx.compose.ui.geometry.Size(18f, size.height * 0.5f))
                        drawRect(base, topLeft = Offset(size.width * 0.62f, size.height * 0.22f), size = androidx.compose.ui.geometry.Size(26f, size.height * 0.72f))
                        drawRect(base, topLeft = Offset(size.width * 0.82f, size.height * 0.35f), size = androidx.compose.ui.geometry.Size(20f, size.height * 0.60f))
                    }
                }
            }

            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(stage.lineColor)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(stage.headerChip, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stage.headerLine,
                        fontSize = 12.sp,
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (stage.headerEta.isNotEmpty()) {
                        Text(
                            text = stage.headerEta,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = etaColor,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stage.primary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stage.secondary,
                            fontSize = 12.sp,
                            color = secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val showQrPreview = config.showQrShortcut && stage.showQrEligible
                    val showBadgePreview = !showQrPreview && config.showExitBadge && stage.rightBadge.isNotEmpty()
                    if (showQrPreview) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (cardDark) Color(0x38FFFFFF) else Color(0x180F172A))
                                .border(
                                    width = 0.8.dp,
                                    color = if (cardDark) Color(0x55FFFFFF) else Color(0x2A0F172A),
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "码",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = primaryText,
                            )
                        }
                    }
                    if (showBadgePreview) {
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(stage.lineColor)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(stage.rightBadge, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }

                if (config.showProgressNodes && stage.nodes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val density = LocalDensity.current.density
                    val trackBmp = remember(stage, cardDark, nearHighlight, density) {
                        TransitDrawables.progressTrackGraphic(
                            nodeCount = stage.nodes.size,
                            activeNodeIdx = stage.activeNode,
                            betweenNodes = stage.betweenNodes,
                            fillRatio = stage.trackFillRatio,
                            isNearHighlight = nearHighlight,
                            darkSurface = cardDark,
                            dp = density,
                        ).asImageBitmap()
                    }
                    Image(
                        bitmap = trackBmp,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stage.nodes[0],
                            fontSize = 11.sp,
                            color = secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (stage.nodes.size >= 3) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stage.nodes[1],
                                    fontSize = 11.sp,
                                    color = primaryText,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (stage.transferBadgeNodeIdx == 1 && stage.transferBadgeText.isNotEmpty()) {
                                    Spacer(Modifier.width(3.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(stage.transferBadgeColor)
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        Text(stage.transferBadgeText, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }
                        }
                        Text(
                            stage.nodes.last(),
                            fontSize = 11.sp,
                            color = if (stage.nodes.size == 2) primaryText else secondaryText,
                            fontWeight = if (stage.nodes.size == 2) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        )
                    }
                }

                if (config.showWalkButton && stage.walkButton.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (cardDark) Color(0x28FFFFFF) else Color(0xFF2563EB))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(stage.walkButton, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            }
        }

        if (effectiveStandardTemplate && downgradeNotice.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "当前为官方标准焦点模板模式，实际卡片由系统托管样式呈现",
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
