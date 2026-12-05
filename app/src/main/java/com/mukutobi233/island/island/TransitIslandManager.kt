package com.mukutobi233.island.island

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import com.mukutobi233.island.amap.AmapTransitCard
import com.mukutobi233.island.amap.AmapTransitShare
import com.mukutobi233.island.amap.TransitCodes
import com.mukutobi233.island.prefs.CapsuleDensity
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.QrTarget
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.sysui.FocusPermissionHelper
import com.mukutobi233.island.ui.LsposedBridge
import com.mukutobi233.island.xposed.IpcContract
import com.mukutobi233.island.xposed.Xp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 统一发布高德超级岛焦点通知（`ID = 1239`），负责：
 * - 捕获并按需压制高德原生步行岛 `1236`（抽取转向图标融进 `1239`）与 `1237`；
 * - 生成胶囊参数 `param_island`、正确的未包裹 `miui.focus.param.custom` 与 4 套 HyperOS 4 `RemoteViews`；
 * - 响应「步行导航」回前台事件触发高德 `IFootNaviService`。
 */
internal object TransitIslandManager {
    private const val TAG = "Island: "
    const val NOTIFICATION_ID = 1239
    private const val AMAP_WALK_ID = 1236
    private const val AMAP_UA_ID = 1237
    private const val CHANNEL_ID = "mukuisland_transit"

    private const val PIC_MAIN = "miui.focus.pic_mi_main"
    private const val PIC_LEFT = "miui.focus.pic_mi_left"
    private const val PIC_RIGHT = "miui.focus.pic_mi_right"
    private const val PIC_VEHICLE = "miui.focus.pic_mi_vehicle"
    private const val PIC_PIN = "miui.focus.pic_mi_pin"
    private const val PIC_FLAG = "miui.focus.pic_mi_flag"
    private const val PIC_WALKER = "miui.focus.pic_mi_walker"
    private const val AMAP_TURN_KEY = "miui.focus.pic_forward_v2"
    private const val AMAP_TURN_LARGE = "miui.focus.pic_large"

    private const val EXTRA_WALK = "mukuisland_transit_walk"
    private const val ACTION_WALK_KEY = "miui.focus.action_mi_walk"
    private const val ACTION_QR_KEY = "miui.focus.action_qr"

    private val FLOAT_AT = setOf(
        TransitCodes.ARRIVE_TRANSFER_STATION,
        TransitCodes.ARRIVE_LINE_DESTINATION,
    )

    @Volatile
    private var posted = false

    @Volatile
    private var naviShown = false

    @Volatile
    private var lastStatus: String? = null

    @Volatile
    private var lastError: String? = null

    @Volatile
    private var held1236 = 0

    @Volatile
    private var held1237 = 0

    @Volatile
    private var turnIcon: Icon? = null

    @Volatile
    private var walkAsked = false

    fun installHooks() {
        runCatching {
            Xp.hookAll("amap.island.notify", NotificationManager::class.java, "notify") { chain ->
                val args = chain.args
                val id = args.firstOrNull { it is Int } as? Int
                if (id == AMAP_WALK_ID) {
                    AmapTransitShare.onWalkIslandState(true)
                    (args.firstOrNull { it is Notification } as? Notification)?.let { captureTurnIcon(it) }
                    if (posted && naviShown && Xp.config.unifyWalkIsland) {
                        if (held1236++ == 0) Xp.log("${TAG}已压制高德原生 $AMAP_WALK_ID 并并入 $NOTIFICATION_ID")
                        return@hookAll null
                    }
                }
                if (posted && id == AMAP_UA_ID) {
                    if (held1237++ == 0) Xp.log("${TAG}已压制高德连接通知 $AMAP_UA_ID")
                    return@hookAll null
                }
                chain.proceed()
            }
            Xp.hookAll("amap.island.cancel", NotificationManager::class.java, "cancel") { chain ->
                val id = chain.args.firstOrNull { it is Int } as? Int
                if (id == AMAP_WALK_ID) AmapTransitShare.onWalkIslandState(false)
                chain.proceed()
            }
        }.onFailure { t ->
            Xp.w("${TAG}挂载 NotificationManager Hook 失败: $t")
        }

        runCatching {
            val instr = Instrumentation::class.java
            Xp.hookAll("amap.island.new_intent", instr, "callActivityOnNewIntent") { chain ->
                (chain.args.firstOrNull { it is Intent } as? Intent)?.let { consumeWalkExtra(it) }
                chain.proceed()
            }
            Xp.hookAll("amap.island.resume", instr, "callActivityOnResume") { chain ->
                val out = chain.proceed()
                (chain.args.firstOrNull() as? Activity)?.intent?.let { consumeWalkExtra(it) }
                if (walkAsked) {
                    walkAsked = false
                    AmapTransitShare.startWalkNavigation()
                }
                out
            }
        }.onFailure { t ->
            Xp.w("${TAG}挂载步行按钮前台回跳失败: $t")
        }
    }

    private fun consumeWalkExtra(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_WALK, false)) return
        intent.removeExtra(EXTRA_WALK)
        walkAsked = true
    }

    @Suppress("DEPRECATION")
    private fun captureTurnIcon(n: Notification) {
        val pics = n.extras?.getBundle("miui.focus.pics") ?: return
        (pics.getParcelable(AMAP_TURN_KEY) as? Icon ?: pics.getParcelable(AMAP_TURN_LARGE) as? Icon)
            ?.let { turnIcon = it }
    }

    fun update(
        ctx: Context,
        entityJson: String?,
        configOverride: TransitConfig = Xp.config,
        onLandmarkReady: () -> Unit = { AmapTransitShare.onLandmarkBitmapReady() },
    ): String {
        return try {
            val trip = entityJson?.let { AmapTransitCard.Trip.parse(JSONObject(it)) }
            val card = AmapTransitCard.of(trip)
            if (trip == null || card == null) {
                cancel(ctx)
                return ""
            }
            val cfg = configOverride
            if (card.kind == AmapTransitCard.Card.KIND_WALK && AmapTransitShare.walkIslandUp() && cfg.unifyWalkIsland) {
                cancel(ctx)
                return "${card.kind}(amap_walk_active)"
            }
            val isWalkNavi = card.kind == AmapTransitCard.Card.KIND_WALK_NAVI
            postNotification(ctx, trip, card, cfg, onLandmarkReady)
            if (isWalkNavi && !naviShown && cfg.unifyWalkIsland) {
                ctx.getSystemService(NotificationManager::class.java)?.cancel(AMAP_WALK_ID)
            }
            naviShown = isWalkNavi
            lastError = null
            card.kind
        } catch (t: Throwable) {
            lastError = t.toString()
            Xp.w("${TAG}更新超级岛失败: $t")
            "error"
        }
    }

    fun cancel(ctx: Context) {
        if (!posted) return
        posted = false
        naviShown = false
        lastStatus = null
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        Xp.log("${TAG}已取消超级岛通知")
    }

    @SuppressLint("NotificationPermission")
    private fun postNotification(
        ctx: Context,
        trip: AmapTransitCard.Trip,
        c: AmapTransitCard.Card,
        cfg: TransitConfig,
        onLandmarkReady: () -> Unit,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "公交地铁超级岛", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
        }

        val walk = c.kind == AmapTransitCard.Card.KIND_WALK
        val walkNavi = c.kind == AmapTransitCard.Card.KIND_WALK_NAVI
        val wait = c.waiting?.firstOrNull()

        val title = when {
            walk -> c.lockTitle
            walkNavi -> c.primary.ifEmpty { c.secondary }
            else -> c.primary.ifEmpty { c.lockTitle }
        }
        val content = when {
            walk -> c.lockSubtitle
            walkNavi -> if (c.primary.isEmpty()) c.rightWhite else c.secondary
            wait != null -> wait.realtime1
            else -> listOf(c.secondaryLine, c.secondary).map { it.trim() }
                .filter { it.isNotEmpty() }.joinToString(" ")
        }
        val lineRow = when {
            walk -> ""
            walkNavi -> c.progressFrom
            wait != null -> wait.direction.ifEmpty { wait.name }
            else -> listOf(c.line, c.direction).filter { it.isNotEmpty() }.joinToString(" ")
        }

        val statusKey = "${c.status}|${c.kind}"
        val isMilestoneChange = statusKey != lastStatus
        lastStatus = statusKey
        val busLastStopFloat = !c.isSubway && c.status == TransitCodes.NEXT_DESTINATION
        val shouldFloat = isMilestoneChange && (c.status in FLOAT_AT || busLastStopFloat)

        val dp = Resources.getSystem().displayMetrics.density
        val badgeBmp = when {
            c.line.isNotEmpty() -> TransitDrawables.lineCircleBadge(c.line, c.lineBg, c.lineText)
            walk || walkNavi -> TransitDrawables.walkerBadge()
            else -> TransitDrawables.appIconBitmap(ctx)
        }
        val mainIcon = when {
            c.weakSignal -> Icon.createWithBitmap(TransitDrawables.weakSignalBadge())
            walkNavi -> turnIcon ?: Icon.createWithBitmap(badgeBmp)
            else -> Icon.createWithBitmap(badgeBmp)
        }

        val busWaitPercent = if (c.kind == AmapTransitCard.Card.KIND_WAITING && !c.isSubway) {
            resolveBusWaitProgressPercent(c)
        } else -1

        val pics = Bundle().apply {
            putParcelable(PIC_MAIN, mainIcon)
            putParcelable(AMAP_TURN_LARGE, mainIcon)
            putParcelable(
                PIC_LEFT,
                when {
                    c.leftLine.isNotEmpty() -> Icon.createWithBitmap(
                        TransitDrawables.capsuleChip(c.leftLine, c.leftLineColor, dp),
                    )
                    walkNavi -> mainIcon
                    else -> Icon.createWithBitmap(badgeBmp)
                },
            )
            if (c.progress >= 0) {
                putParcelable(PIC_WALKER, Icon.createWithBitmap(TransitDrawables.walkerBadge()))
            }
            if (c.rightLine.isNotEmpty()) {
                putParcelable(
                    PIC_RIGHT,
                    Icon.createWithBitmap(TransitDrawables.capsuleChip(c.rightLine, c.rightLineColor, dp)),
                )
            }
            if (c.stations != null || busWaitPercent >= 0) {
                putParcelable(PIC_VEHICLE, Icon.createWithBitmap(TransitDrawables.templateVehicle(c.isSubway, c.lineBg, dp)))
                putParcelable(PIC_PIN, Icon.createWithBitmap(TransitDrawables.templatePin(c.lineBg, dp)))
                putParcelable(PIC_FLAG, Icon.createWithBitmap(TransitDrawables.templateFlag(dp)))
            }
        }

        val openIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(trip.deepLink.ifEmpty { "amapuri://amap?clearStack=0&keepStack=1" }),
        ).setPackage(IpcContract.PKG_AMAP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val cardTap = PendingIntent.getActivity(
            ctx,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val walkTap = if (c.button.isNotEmpty() && cfg.showWalkButton) {
            val launch = (ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent().setPackage(ctx.packageName))
                .putExtra(EXTRA_WALK, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            PendingIntent.getActivity(
                ctx,
                NOTIFICATION_ID + 1,
                launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else null

        val qrTap = if (cfg.showQrShortcut) {
            PendingIntent.getActivity(
                ctx,
                NOTIFICATION_ID + 2,
                buildQrShortcutIntent(ctx, cfg.qrTarget, trip.deepLink),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else null

        val showWalkAction = c.button.isNotEmpty() && cfg.showWalkButton && walkTap != null
        val showQrAction = !showWalkAction && cfg.showQrShortcut && qrTap != null && isQrShortcutEligible(trip, c)

        val param = buildFocusParamJson(
            trip = trip,
            c = c,
            cfg = cfg,
            title = title,
            content = content,
            lineRow = lineRow,
            milestone = isMilestoneChange,
            shouldFloat = shouldFloat,
            includeWalkAction = showWalkAction,
            includeQrAction = showQrAction,
        )
        val extras = Bundle().apply {
            putBundle("miui.focus.pics", pics)
            putString("miui.focus.param", JSONObject().put("param_v2", param).toString())
            if (showWalkAction) {
                putBundle(
                    "miui.focus.actions",
                    Bundle().apply {
                        putParcelable(
                            ACTION_WALK_KEY,
                            Notification.Action.Builder(mainIcon, c.button, walkTap).build(),
                        )
                    },
                )
            } else if (showQrAction) {
                putBundle(
                    "miui.focus.actions",
                    Bundle().apply {
                        putParcelable(
                            ACTION_QR_KEY,
                            Notification.Action.Builder(
                                Icon.createWithBitmap(TransitDrawables.qrActionIcon(dp)),
                                "乘车码",
                                qrTap,
                            ).build(),
                        )
                    },
                )
            }
        }

        val effectiveMode = resolveEffectiveRenderMode(cfg.cardRenderMode, isCustomCardAllowed(ctx, cfg))

        // 仅当使用 HyperOS 4 定制卡片且 LSPosed/SystemUI Hook 已放行时，才加载地标与写入 4 套 RemoteViews；
        // 免 Root 模式下自动降级，只下发纯净的 miui.focus.param（param_v2），避免系统拒显。
        var landmarkBmp: Bitmap? = null
        if (effectiveMode == CardRenderMode.CUSTOM_HYPER && cfg.landmarkEnabled) {
            val pick = LandmarkCatalog.pickFor(trip, c, System.currentTimeMillis())
            landmarkBmp = LandmarkCache.getOrFetch(ctx, pick, onLandmarkReady)
        }

        val n = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(resolveSmallIcon(ctx))
            .setContentTitle(title)
            .setContentText(content.ifEmpty { lineRow })
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(!isMilestoneChange)
            .setShowWhen(false)
            .setTimeoutAfter(timeoutFor(c.status))
            .setContentIntent(cardTap)
            .addExtras(extras)
            .build()

        if (effectiveMode == CardRenderMode.CUSTOM_HYPER) {
            runCatching {
                TransitRemoteViews.buildVariants(
                    ctx = ctx,
                    trip = trip,
                    card = c,
                    cfg = cfg,
                    turnIcon = turnIcon,
                    landmarkRaw = landmarkBmp,
                    cardTap = cardTap,
                    walkTap = walkTap,
                    qrTap = qrTap,
                )
            }.onSuccess { rv ->
                // 关键规则：挂载自定义 RemoteViews 时必须写入“无 param_v2 外壳”的 miui.focus.param.custom
                n.extras.putString("miui.focus.param.custom", param.toString())
                n.extras.putParcelable("miui.focus.rv", rv.day)
                n.extras.putParcelable("miui.focus.rvNight", rv.night)
                n.extras.putParcelable("miui.focus.rv.fullAod", rv.fullAod)
                n.extras.putParcelable("miui.focus.rv.island.expand", rv.expand)
            }.onFailure { t ->
                Xp.w("${TAG}构建自定义 RemoteViews 失败，自动回退原生模板: $t")
            }
        }

        nm.notify(NOTIFICATION_ID, n)
        posted = true
    }

    private fun resolveSmallIcon(ctx: Context): Int {
        val id = ctx.resources.getIdentifier("notification_amap", "drawable", ctx.packageName)
        return if (id != 0) id else ctx.applicationInfo.icon
    }

    private fun buildQrShortcutIntent(ctx: Context, target: QrTarget, amapFallbackDeepLink: String): Intent {
        val pm = ctx.packageManager
        val alipay = Intent(Intent.ACTION_VIEW, Uri.parse("alipays://platformapi/startapp?appId=200011235"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val amapCode = Intent(Intent.ACTION_VIEW, Uri.parse("amapuri://bus/buscode"))
            .setPackage(IpcContract.PKG_AMAP)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val miWallet = (pm.getLaunchIntentForPackage("com.mipay.wallet")
            ?: pm.getLaunchIntentForPackage("com.miui.tsmclient"))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallbackAmap = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(amapFallbackDeepLink.ifEmpty { "amapuri://amap?clearStack=0&keepStack=1" }),
        ).setPackage(IpcContract.PKG_AMAP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val candidates = when (target) {
            QrTarget.ALIPAY -> listOfNotNull(alipay, amapCode, miWallet, fallbackAmap)
            QrTarget.AMAP -> listOfNotNull(amapCode, alipay, fallbackAmap)
            QrTarget.MI_WALLET -> listOfNotNull(miWallet, alipay, amapCode, fallbackAmap)
        }
        return candidates.firstOrNull { intent ->
            runCatching { pm.resolveActivity(intent, 0) != null }.getOrDefault(false)
        } ?: fallbackAmap
    }

    private fun timeoutFor(status: String): Long = when (status) {
        TransitCodes.ARRIVE_FINAL_DESTINATION -> 30_000L
        TransitCodes.ARRIVE_LINE_DESTINATION -> 15 * 60_000L
        else -> 30 * 60_000L
    }

    internal fun resolveEffectiveRenderMode(
        configured: CardRenderMode,
        customHookActive: Boolean,
    ): CardRenderMode = if (configured == CardRenderMode.CUSTOM_HYPER && customHookActive) {
        CardRenderMode.CUSTOM_HYPER
    } else {
        CardRenderMode.SYSTEM_TEMPLATE
    }

    fun isCustomCardAllowed(ctx: Context, cfg: TransitConfig): Boolean {
        if (cfg.cardRenderMode != CardRenderMode.CUSTOM_HYPER) return false
        if (cfg.engineMode == EngineMode.NOTIFICATION_ONLY) return false
        val canCustom = FocusPermissionHelper.canCustomFocus(ctx)
        if (Xp.isAttached()) {
            // 运行在 LSPosed 宿主进程内：仅当 SystemUI 明确返回未放行时降级
            return canCustom != false
        }
        return canCustom == true || LsposedBridge.isSystemUiFocusHookActive()
    }

    internal fun isFinalTransitLeg(trip: AmapTransitCard.Trip): Boolean {
        val idx = trip.currentIndex()
        if (idx < 0) return true
        return (idx + 1 until trip.navi.size).none { TransitCodes.isBusOrSubway(trip.navi[it].type) }
    }

    internal fun isQrShortcutEligible(trip: AmapTransitCard.Trip, c: AmapTransitCard.Card): Boolean =
        c.kind == AmapTransitCard.Card.KIND_WAITING ||
            c.kind == AmapTransitCard.Card.KIND_ARRIVAL ||
            (c.kind == AmapTransitCard.Card.KIND_RIDING && c.status == TransitCodes.NEXT_DESTINATION && isFinalTransitLeg(trip))

    internal fun resolveBusWaitProgressPercent(c: AmapTransitCard.Card): Int {
        if (c.kind != AmapTransitCard.Card.KIND_WAITING || c.isSubway) return -1
        if (c.waitBusRatio >= 0f) {
            return (c.waitBusRatio * 100f).roundToInt().coerceIn(5, 95)
        }
        val wait = c.waiting?.firstOrNull()
        val combined = listOfNotNull(
            wait?.realtime1,
            wait?.realtime2,
            c.rightGray,
            c.rightWhite,
        ).joinToString(" ")
        if (combined.contains("不在运营") || combined.contains("已过末班")) return -1
        if (combined.contains("即将进站") || combined.contains("进站中") || combined.contains("已进站")) {
            return 90
        }
        val stops = Regex("(\\d+)\\s*站").find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (stops != null) {
            return when {
                stops <= 1 -> 78
                stops == 2 -> 60
                stops in 3..4 -> 42
                else -> 25
            }
        }
        val mins = Regex("(\\d+)\\s*分钟").find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (mins != null) {
            return when {
                mins <= 1 -> 85
                mins == 2 -> 75
                mins in 3..4 -> 58
                mins in 5..8 -> 40
                else -> 22
            }
        }
        return -1
    }

    internal fun buildFocusParamJson(
        trip: AmapTransitCard.Trip,
        c: AmapTransitCard.Card,
        cfg: TransitConfig,
        title: String,
        content: String,
        lineRow: String,
        milestone: Boolean,
        shouldFloat: Boolean,
        includeWalkAction: Boolean = c.button.isNotEmpty() && cfg.showWalkButton,
        includeQrAction: Boolean = !includeWalkAction && cfg.showQrShortcut && isQrShortcutEligible(trip, c),
    ): JSONObject {
        val compact = cfg.capsuleDensity == CapsuleDensity.COMPACT
        val leftTitle = if (compact && c.leftLine.isNotEmpty()) "" else c.leftWhite
        val rightTitle = if (compact) {
            c.rightWhite
        } else {
            listOf(c.rightWhite, c.rightGray).filter { it.isNotEmpty() }.joinToString(" ")
        }
        val highlightNear = cfg.nearStopHighlight > 0 && c.remainStops in 1..cfg.nearStopHighlight
        val business = if (c.kind == AmapTransitCard.Card.KIND_WALK || c.kind == AmapTransitCard.Card.KIND_WALK_NAVI) {
            "navigation"
        } else {
            "transit"
        }

        val island = JSONObject()
            .put("islandProperty", 1)
            .put(
                "bigIslandArea",
                JSONObject()
                    .put(
                        "imageTextInfoLeft",
                        JSONObject()
                            .put("type", 1)
                            .put("picInfo", JSONObject().put("type", 1).put("pic", PIC_LEFT))
                            .put(
                                "textInfo",
                                JSONObject()
                                    .put("title", leftTitle)
                                    .put("showHighlightColor", false),
                            ),
                    )
                    .put(
                        "imageTextInfoRight",
                        JSONObject()
                            .put("type", 2)
                            .apply {
                                if (c.rightLine.isNotEmpty()) {
                                    put("picInfo", JSONObject().put("type", 1).put("pic", PIC_RIGHT))
                                }
                            }
                            .put(
                                "textInfo",
                                JSONObject()
                                    .put("title", rightTitle)
                                    .put("showHighlightColor", highlightNear),
                            ),
                    ),
            )
            .put(
                "smallIslandArea",
                JSONObject().put("picInfo", JSONObject().put("type", 1).put("pic", PIC_MAIN)),
            )

        val o = JSONObject()
            .put("protocol", 1)
            .put("scene", "template_v2")
            .put("business", business)
            .put("ticker", c.lockTitle)
            .put("tickerPic", PIC_MAIN)
            .put("aodTitle", c.lockTitle)
            .put("aodPic", PIC_MAIN)
            .put("enableFloat", shouldFloat)
            .put("islandFirstFloat", shouldFloat)
            .put("reopen", if (milestone) "reopen" else "close")
            .put("updatable", true)
            .put("param_island", island)
            .put("title", title)
            .put("content", content)
            .put("showSmallIcon", false)
            .put("padding", true)
            .put(
                "baseInfo",
                JSONObject()
                    .put("type", 2)
                    .put("title", title)
                    .put("content", content)
                    .put("subContent", lineRow),
            )
            .put("picInfo", JSONObject().put("type", 1).put("pic", PIC_MAIN))

        if (highlightNear) {
            island.put("highlightColor", "#F59E0B")
        }

        // 动作按钮严格控制最多 1 项：步行期优先步行导航，候车/临近出站场景提供一键乘车码
        when {
            includeWalkAction && c.button.isNotEmpty() -> {
                o.put(
                    "actions",
                    JSONArray().put(
                        JSONObject()
                            .put("action", ACTION_WALK_KEY)
                            .put("actionTitle", c.button)
                            .put("type", 2)
                            .put("actionTitleColor", "#FFFFFF")
                            .put("actionBgColor", "#1AFFFFFF"),
                    ),
                )
            }

            includeQrAction -> {
                o.put(
                    "actions",
                    JSONArray().put(
                        JSONObject()
                            .put("action", ACTION_QR_KEY)
                            .put("actionTitle", "乘车码")
                            .put("type", 2)
                            .put("actionTitleColor", "#FFFFFF")
                            .put("actionBgColor", "#1AFFFFFF"),
                    ),
                )
            }
        }

        val busWaitPercent = resolveBusWaitProgressPercent(c)
        if (c.progress >= 0) {
            o.put(
                "progressInfo",
                JSONObject()
                    .put("progress", c.progress.coerceIn(0, 100))
                    .put("colorProgress", "#4A86FF")
                    .put("colorProgressEnd", TransitCodes.toHex(TransitCodes.blendColor(0xFF4A86FF.toInt(), 0xFF000000.toInt(), 0.25f)))
                    .put("picForward", PIC_WALKER),
            )
        } else if (busWaitPercent >= 0) {
            o.put(
                "progressInfo",
                JSONObject()
                    .put("progress", busWaitPercent)
                    .put("colorProgress", TransitCodes.toHex(c.lineBg))
                    .put("colorProgressEnd", TransitCodes.toHex(TransitCodes.blendColor(c.lineBg, 0xFF000000.toInt(), 0.25f)))
                    .put("picForward", PIC_VEHICLE)
                    .put("picMiddle", PIC_PIN)
                    .put("picEnd", PIC_FLAG),
            )
        } else if (c.stations != null && trip.current != null) {
            val leg = trip.current
            val total = leg.via.size + 1
            val done = (total - (leg.remain ?: total)).coerceIn(0, total)
            val rawPercent = if (trip.legPercent in 0.0..1.0) {
                (trip.legPercent * 100).toInt()
            } else {
                done * 100 / total.coerceAtLeast(1)
            }
            val percent = if (rawPercent in 1..4) 5 else rawPercent.coerceIn(0, 100)
            o.put(
                "progressInfo",
                JSONObject()
                    .put("progress", percent)
                    .put("colorProgress", TransitCodes.toHex(c.lineBg))
                    .put("colorProgressEnd", TransitCodes.toHex(TransitCodes.blendColor(c.lineBg, 0xFF000000.toInt(), 0.25f)))
                    .put("picForward", PIC_VEHICLE)
                    .put("picMiddle", PIC_PIN)
                    .put("picEnd", PIC_FLAG),
            )
        }
        return o
    }

    fun describe(): String = buildString {
        append("island(posted=").append(posted)
        append(", navi=").append(naviShown)
        append(", held1236=").append(held1236)
        append(", held1237=").append(held1237)
        lastError?.let { append(", err=").append(it) }
        append(")")
    }
}
