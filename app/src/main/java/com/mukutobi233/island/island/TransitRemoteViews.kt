package com.mukutobi233.island.island

import android.app.PendingIntent
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.mukutobi233.island.BuildConfig
import com.mukutobi233.island.R
import com.mukutobi233.island.amap.AmapTransitCard
import com.mukutobi233.island.amap.TransitCodes
import com.mukutobi233.island.prefs.TransitConfig

/**
 * 构建 HyperOS 4 自定义焦点通知的四套 `RemoteViews`（日间 / 夜间 / AOD / 超级岛展开态）。
 */
internal object TransitRemoteViews {

    // 纯透明底交给 HyperOS 原生实时流光玻璃绘制，仅 AOD 息屏保底用纯黑
    private const val TEXT_DAY_PRIMARY = 0xFF0B1220.toInt()
    private const val TEXT_DAY_SECONDARY = 0xBD0F172A.toInt()
    private const val TEXT_NIGHT_PRIMARY = 0xFFFFFFFF.toInt()
    private const val TEXT_NIGHT_SECONDARY = 0xB8FFFFFF.toInt()

    fun buildVariants(
        ctx: Context,
        trip: AmapTransitCard.Trip,
        card: AmapTransitCard.Card,
        cfg: TransitConfig,
        turnIcon: Icon?,
        landmarkRaw: Bitmap?,
        cardTap: PendingIntent,
        walkTap: PendingIntent?,
        qrTap: PendingIntent?,
    ): Variants {
        val day = buildOne(ctx, trip, card, cfg, turnIcon, landmarkRaw, cardTap, walkTap, qrTap, night = false, aod = false)
        val night = buildOne(ctx, trip, card, cfg, turnIcon, landmarkRaw, cardTap, walkTap, qrTap, night = true, aod = false)
        val aod = buildOne(ctx, trip, card, cfg, turnIcon, landmarkRaw, cardTap, walkTap, qrTap, night = true, aod = true)
        // 桌面点开超级岛胶囊弹出的浮窗在 HyperOS 上始终为深色毛玻璃底，固定下发夜间高对比度白字版本
        return Variants(day = day, night = night, fullAod = aod, expand = night)
    }

    data class Variants(
        val day: RemoteViews,
        val night: RemoteViews,
        val fullAod: RemoteViews,
        val expand: RemoteViews,
    )

    private fun buildOne(
        ctx: Context,
        trip: AmapTransitCard.Trip,
        c: AmapTransitCard.Card,
        cfg: TransitConfig,
        turnIcon: Icon?,
        landmarkRaw: Bitmap?,
        cardTap: PendingIntent,
        walkTap: PendingIntent?,
        qrTap: PendingIntent?,
        night: Boolean,
        aod: Boolean,
    ): RemoteViews {
        val rv = RemoteViews(BuildConfig.APPLICATION_ID, R.layout.ns_transit_card)
        val dp = Resources.getSystem().displayMetrics.density
        val walk = c.kind == AmapTransitCard.Card.KIND_WALK
        val walkNavi = c.kind == AmapTransitCard.Card.KIND_WALK_NAVI

        // 始终保留 HyperOS 原生实时流光通透玻璃材质，仅按系统日夜模式切换文字明暗对比度
        val forceDarkSurface = night
        rv.setInt(R.id.ns_card_root, "setBackgroundColor", if (aod) Color.BLACK else Color.TRANSPARENT)
        rv.setOnClickPendingIntent(R.id.ns_card_root, cardTap)

        if (!aod) {
            rv.setImageViewIcon(R.id.ns_right_scrim, Icon.createWithBitmap(TransitDrawables.rightEdgeScrim(dp, forceDarkSurface)))
            rv.setViewVisibility(R.id.ns_right_scrim, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.ns_right_scrim, View.GONE)
        }

        val primaryColor = if (forceDarkSurface) TEXT_NIGHT_PRIMARY else TEXT_DAY_PRIMARY
        val secondaryColor = if (forceDarkSurface) TEXT_NIGHT_SECONDARY else TEXT_DAY_SECONDARY

        // 地标插画层（仅开启地标且非纯黑 AOD 时挂载静态羽化 PNG）
        if (cfg.landmarkEnabled && !aod && landmarkRaw != null) {
            val feathered = TransitDrawables.featherLandmark(landmarkRaw, c.lineBg)
            rv.setImageViewIcon(R.id.ns_card_landmark, Icon.createWithBitmap(feathered))
            rv.setViewVisibility(R.id.ns_card_landmark, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.ns_card_landmark, View.GONE)
        }

        // 顶行：图标 + 方向（顶部芯片已展示完整线号，彻底去除「地铁2 + 地铁2号线」重复文案） + 右侧提示
        val headerChipText = AmapTransitCard.compactHeaderChip(c.line, c.type).ifEmpty { c.line }
        val chipIcon: Icon = when {
            c.weakSignal -> Icon.createWithBitmap(TransitDrawables.weakSignalBadge())
            walkNavi -> turnIcon ?: Icon.createWithBitmap(TransitDrawables.walkerBadge())
            walk -> Icon.createWithBitmap(TransitDrawables.walkerBadge())
            c.line.isNotEmpty() -> Icon.createWithBitmap(
                TransitDrawables.capsuleChip(headerChipText, c.lineBg, dp),
            )
            else -> Icon.createWithBitmap(TransitDrawables.appIconBitmap(ctx))
        }
        rv.setImageViewIcon(R.id.ns_header_chip, chipIcon)

        val headerLine = when {
            walk -> c.lockSubtitle
            walkNavi -> c.progressFrom
            c.waiting?.isNotEmpty() == true -> {
                val w = c.waiting!!.first()
                w.direction.ifEmpty { c.primary }
            }
            c.kind == AmapTransitCard.Card.KIND_ARRIVAL -> c.primary
            else -> c.direction.ifEmpty { c.rightWhite.takeIf { it != c.line } ?: c.primary }
        }
        rv.setTextViewText(R.id.ns_header_line, headerLine.ifEmpty { "高德公交地铁" })
        rv.setTextColor(R.id.ns_header_line, secondaryColor)

        val nearHighlight = cfg.nearStopHighlight > 0 &&
            c.remainStops in 1..cfg.nearStopHighlight &&
            (c.kind == AmapTransitCard.Card.KIND_RIDING || c.kind == AmapTransitCard.Card.KIND_TRANSFER)

        val etaText = when {
            c.waiting?.isNotEmpty() == true -> c.waiting!!.first().realtime1
            c.remainStops > 0 && c.etaTimeText.isNotEmpty() -> "余 ${c.remainStops} 站 · ${c.etaTimeText}"
            c.remainStops > 0 -> "余 ${c.remainStops} 站"
            c.kind == AmapTransitCard.Card.KIND_TRANSFER -> "换乘站"
            c.kind == AmapTransitCard.Card.KIND_ARRIVAL -> "已到站"
            (walk || walkNavi) && c.secondaryLine.isNotEmpty() -> c.secondaryLine
            walkNavi && c.rightWhite.isNotEmpty() -> c.rightWhite
            else -> ""
        }
        val busComingSoon = c.kind == AmapTransitCard.Card.KIND_WAITING && !c.isSubway && (
            etaText.contains("进站") ||
                etaText.contains("即将") ||
                etaText == "1分钟" ||
                etaText == "2分钟" ||
                etaText == "3分钟" ||
                c.waiting?.firstOrNull()?.realtime2?.contains("距1站") == true
            )
        if (etaText.isNotEmpty()) {
            rv.setTextViewText(R.id.ns_header_eta, etaText)
            val etaColor = when {
                nearHighlight -> if (forceDarkSurface) 0xFFF59E0B.toInt() else 0xFFD97706.toInt()
                busComingSoon -> if (forceDarkSurface) 0xFF34D399.toInt() else 0xFF059669.toInt()
                else -> primaryColor
            }
            rv.setTextColor(R.id.ns_header_eta, etaColor)
            rv.setViewVisibility(R.id.ns_header_eta, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.ns_header_eta, View.GONE)
        }

        // 中行：主标题 + 引导句 + 右侧焦点徽章
        val primaryText = when {
            walk -> c.lockTitle
            walkNavi -> c.primary.ifEmpty { c.secondary }
            else -> c.primary.ifEmpty { c.lockTitle }
        }
        val nextTransfer = if (c.kind == AmapTransitCard.Card.KIND_RIDING && !TransitIslandManager.isFinalTransitLeg(trip)) {
            TransitIslandManager.resolveNextTransferBadge(trip)
        } else {
            null
        }
        val rawBadgeText = when {
            !cfg.showExitBadge -> ""
            c.kind == AmapTransitCard.Card.KIND_ARRIVAL && trip.exitName.isNotBlank() -> trip.exitName.trim()
            c.kind == AmapTransitCard.Card.KIND_TRANSFER && c.rightLine.isNotEmpty() -> "换 ${c.rightLine}"
            c.kind == AmapTransitCard.Card.KIND_RIDING &&
                nextTransfer != null &&
                c.remainStops in 1..maxOf(2, cfg.nearStopHighlight) -> "换 ${nextTransfer.first}"
            c.kind == AmapTransitCard.Card.KIND_RIDING &&
                trip.exitName.isNotBlank() &&
                c.remainStops in 1..2 &&
                TransitIslandManager.isFinalTransitLeg(trip) -> trip.exitName.trim()
            else -> ""
        }

        // 右侧焦点控件互斥：开启并命中「一键乘车码」时机时优先展现乘车码按钮，并将出口提示融入引导文本，防止并排挤压主标题
        val showQr = cfg.showQrShortcut && !aod && qrTap != null && TransitIslandManager.isQrShortcutEligible(trip, c)
        val rightBadgeText = if (showQr) "" else rawBadgeText

        val baseSecondaryText = when {
            walk -> "${c.primary} → ${c.secondary}"
            walkNavi -> if (c.primary.isEmpty()) c.rightWhite else c.secondary
            c.waiting?.isNotEmpty() == true -> c.waiting!!.first().realtime2.ifEmpty { c.lockSubtitle }
            c.kind == AmapTransitCard.Card.KIND_TRANSFER -> c.secondaryLine.ifEmpty { c.secondary }
            c.kind == AmapTransitCard.Card.KIND_ARRIVAL && rawBadgeText.isNotEmpty() -> {
                val dest = trip.destStation.trim()
                if (dest.isNotEmpty() && dest != primaryText) "请从 ${rawBadgeText} 出站前往 $dest" else "请留意 ${rawBadgeText} 出站方向"
            }
            else -> c.secondary.ifEmpty { c.secondaryLine }
        }
        val secondaryText = if (showQr && rawBadgeText.isNotEmpty() && !baseSecondaryText.contains(rawBadgeText)) {
            if (baseSecondaryText.isEmpty()) "建议 $rawBadgeText 出站" else "$baseSecondaryText · $rawBadgeText"
        } else {
            baseSecondaryText
        }

        rv.setTextViewText(R.id.ns_primary, primaryText)
        rv.setTextViewTextSize(
            R.id.ns_primary,
            TypedValue.COMPLEX_UNIT_SP,
            if (primaryText.length > 10) 19f else 22f,
        )
        rv.setTextColor(R.id.ns_primary, primaryColor)

        rv.setTextViewText(R.id.ns_secondary, secondaryText)
        rv.setTextColor(R.id.ns_secondary, secondaryColor)

        if (showQr) {
            rv.setImageViewIcon(
                R.id.ns_qr_btn,
                Icon.createWithBitmap(TransitDrawables.qrShortcutButton(forceDarkSurface, dp)),
            )
            rv.setOnClickPendingIntent(R.id.ns_qr_btn, qrTap)
            rv.setViewVisibility(R.id.ns_qr_btn, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.ns_qr_btn, View.GONE)
        }

        if (rightBadgeText.isNotEmpty()) {
            val badgeBg = when {
                c.kind == AmapTransitCard.Card.KIND_TRANSFER -> c.rightLineColor.takeIf { it != 0 } ?: c.lineBg
                nextTransfer != null && rightBadgeText.startsWith("换 ") -> nextTransfer.second.takeIf { it != 0 } ?: c.lineBg
                else -> c.lineBg
            }
            rv.setImageViewIcon(
                R.id.ns_right_badge,
                Icon.createWithBitmap(TransitDrawables.focalBadge(rightBadgeText, badgeBg, dp)),
            )
            rv.setViewVisibility(R.id.ns_right_badge, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.ns_right_badge, View.GONE)
        }

        // 节点进度轨道 + 站名标签（覆盖地铁/公交乘车、公交候车来车、联程步行）
        val stations = c.stations
        val isBusWaitTrack = c.kind == AmapTransitCard.Card.KIND_WAITING && !c.isSubway && c.waitBusRatio >= 0f && stations?.size == 2
        val hasWalkBar = (walkNavi || walk) && c.progress >= 0
        if (cfg.showProgressNodes && (stations?.isNotEmpty() == true || hasWalkBar)) {
            rv.setViewVisibility(R.id.ns_progress_group, View.VISIBLE)
            if (hasWalkBar) {
                val track = TransitDrawables.progressTrackGraphic(
                    nodeCount = 2,
                    activeNodeIdx = 0,
                    betweenNodes = false,
                    fillRatio = c.progress.coerceIn(0, 100) / 100f,
                    isNearHighlight = false,
                    darkSurface = forceDarkSurface,
                    dp = dp,
                    lineColor = 0xFF34D399.toInt(),
                )
                rv.setImageViewIcon(R.id.ns_progress_bar, Icon.createWithBitmap(track))
                rv.setViewVisibility(R.id.ns_progress_labels, View.VISIBLE)
                rv.setTextViewText(R.id.ns_node_1, c.progressFrom)
                rv.setTextColor(R.id.ns_node_1, secondaryColor)
                rv.setViewVisibility(R.id.ns_node_1, View.VISIBLE)
                rv.setViewVisibility(R.id.ns_node_2_wrap, View.GONE)
                rv.setTextViewText(R.id.ns_node_3, c.progressTo)
                rv.setTextColor(R.id.ns_node_3, secondaryColor)
                rv.setViewVisibility(R.id.ns_node_3_badge, View.GONE)
                rv.setViewVisibility(R.id.ns_node_3_wrap, View.VISIBLE)
            } else if (isBusWaitTrack) {
                val track = TransitDrawables.progressTrackGraphic(
                    nodeCount = 2,
                    activeNodeIdx = 0,
                    betweenNodes = false,
                    fillRatio = c.waitBusRatio,
                    isNearHighlight = false,
                    darkSurface = forceDarkSurface,
                    dp = dp,
                    lineColor = c.lineBg,
                )
                rv.setImageViewIcon(R.id.ns_progress_bar, Icon.createWithBitmap(track))
                rv.setViewVisibility(R.id.ns_progress_labels, View.VISIBLE)
                bindStationNodes(rv, stations, primaryColor, secondaryColor, activeIdx = 1, hideMiddleLabel = true, dp = dp)
            } else if (stations != null) {
                val count = stations.size.coerceIn(1, 3)
                val ridePercent = TransitIslandManager.resolveRideProgressPercent(trip, c, count)
                val track = TransitDrawables.progressTrackGraphic(
                    nodeCount = count,
                    activeNodeIdx = if (c.kind == AmapTransitCard.Card.KIND_TRANSFER) (count - 1) else 1,
                    betweenNodes = false,
                    fillRatio = ridePercent / 100f,
                    isNearHighlight = nearHighlight,
                    darkSurface = forceDarkSurface,
                    dp = dp,
                    lineColor = c.lineBg,
                )
                rv.setImageViewIcon(R.id.ns_progress_bar, Icon.createWithBitmap(track))
                // 乘车/换乘采用原生模版 20 同款纯净分段轨道，隐藏三栏站名避免与动态游标错位
                rv.setViewVisibility(R.id.ns_progress_labels, View.GONE)
            }
        } else {
            rv.setViewVisibility(R.id.ns_progress_group, View.GONE)
        }

        // 被动步行期快捷按钮（仅此一粒动作胶囊，绝不放置 QR/NFC 按钮）
        if (cfg.showWalkButton && c.button.isNotEmpty() && walkTap != null && !aod) {
            val pillColor = if (forceDarkSurface) 0x29FFFFFF else 0xFF2563EB.toInt()
            rv.setImageViewIcon(
                R.id.ns_walk_btn_bg,
                Icon.createWithBitmap(TransitDrawables.pillBackground(pillColor, 96f, 34f, dp)),
            )
            rv.setTextViewText(R.id.ns_walk_btn_text, c.button)
            rv.setTextColor(R.id.ns_walk_btn_text, Color.WHITE)
            rv.setOnClickPendingIntent(R.id.ns_walk_btn, walkTap)
            rv.setViewVisibility(R.id.ns_row_action, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.ns_row_action, View.GONE)
        }

        return rv
    }

    private fun bindStationNodes(
        rv: RemoteViews,
        nodes: List<AmapTransitCard.Node>,
        primaryColor: Int,
        secondaryColor: Int,
        activeIdx: Int,
        hideMiddleLabel: Boolean,
        dp: Float,
    ) {
        when (nodes.size) {
            1 -> {
                rv.setTextViewText(R.id.ns_node_1, nodes[0].name)
                rv.setTextColor(R.id.ns_node_1, primaryColor)
                rv.setViewVisibility(R.id.ns_node_1, View.VISIBLE)
                rv.setViewVisibility(R.id.ns_node_2_wrap, View.GONE)
                rv.setViewVisibility(R.id.ns_node_3_wrap, View.GONE)
            }

            2 -> {
                rv.setTextViewText(R.id.ns_node_1, formatNodeText(nodes[0]))
                rv.setTextColor(R.id.ns_node_1, if (activeIdx == 0) primaryColor else secondaryColor)
                rv.setViewVisibility(R.id.ns_node_1, View.VISIBLE)
                rv.setViewVisibility(R.id.ns_node_2_wrap, View.GONE)
                bindTransferSlot(rv, R.id.ns_node_3, R.id.ns_node_3_badge, nodes[1], activeIdx == 1, primaryColor, secondaryColor, dp)
                rv.setViewVisibility(R.id.ns_node_3_wrap, View.VISIBLE)
            }

            else -> {
                rv.setTextViewText(R.id.ns_node_1, formatNodeText(nodes[0]))
                rv.setTextColor(R.id.ns_node_1, if (activeIdx == 0) primaryColor else secondaryColor)
                rv.setViewVisibility(R.id.ns_node_1, View.VISIBLE)

                if (hideMiddleLabel) {
                    rv.setViewVisibility(R.id.ns_node_2_wrap, View.GONE)
                } else {
                    bindTransferSlot(rv, R.id.ns_node_2, R.id.ns_node_2_badge, nodes[1], activeIdx == 1, primaryColor, secondaryColor, dp)
                    rv.setViewVisibility(R.id.ns_node_2_wrap, View.VISIBLE)
                }

                bindTransferSlot(rv, R.id.ns_node_3, R.id.ns_node_3_badge, nodes[2], activeIdx == 2, primaryColor, secondaryColor, dp)
                rv.setViewVisibility(R.id.ns_node_3_wrap, View.VISIBLE)
            }
        }
    }

    private fun bindTransferSlot(
        rv: RemoteViews,
        textId: Int,
        badgeId: Int,
        node: AmapTransitCard.Node,
        active: Boolean,
        primaryColor: Int,
        secondaryColor: Int,
        dp: Float,
    ) {
        val color = if (active) primaryColor else secondaryColor
        rv.setTextColor(textId, color)
        if (node.transfer && node.badge.isNotEmpty()) {
            rv.setTextViewText(textId, "${node.name}·换")
            rv.setImageViewIcon(
                badgeId,
                Icon.createWithBitmap(TransitDrawables.miniTransferBadge(node.badge, node.badgeColor, dp)),
            )
            rv.setViewVisibility(badgeId, View.VISIBLE)
        } else {
            rv.setTextViewText(textId, node.name)
            rv.setViewVisibility(badgeId, View.GONE)
        }
    }

    private fun formatNodeText(node: AmapTransitCard.Node): String {
        if (!node.transfer || node.badge.isEmpty()) return node.name
        val label = if (node.badge.startsWith("地铁")) {
            "${node.badge.removePrefix("地铁")}号线"
        } else {
            node.badge
        }
        return "${node.name}·换$label"
    }
}
