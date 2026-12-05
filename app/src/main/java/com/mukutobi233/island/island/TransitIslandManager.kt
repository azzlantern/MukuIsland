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
import com.mukutobi233.island.R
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
    private const val CHANNEL_ID = "mukuisland_transit_v2"

    private const val PIC_MAIN = "miui.focus.pic_mi_main"
    private const val PIC_LEFT = "miui.focus.pic_mi_left"
    private const val PIC_RIGHT = "miui.focus.pic_mi_right"
    private const val AMAP_TURN_KEY = "miui.focus.pic_forward_v2"
    private const val AMAP_TURN_LARGE = "miui.focus.pic_large"

    private const val EXTRA_WALK = "mukuisland_transit_walk"
    private const val ACTION_WALK_KEY = "miui.focus.action_mi_walk"
    private const val ACTION_QR_KEY = "miui.focus.action_qr"

    private val TRAILING_ARRIVAL_RE = Regex("(?:\\s*[·•]\\s*)?\\d{1,2}:\\d{2}到达$")
    private val STOPS_RE = Regex("(\\d+)\\s*站")
    private val MINS_RE = Regex("(\\d+)\\s*分钟?")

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

    @Volatile
    private var localRefreshCtx: Context? = null

    @Volatile
    private var localEntityJson: String? = null

    @Volatile
    private var localConfig: TransitConfig? = null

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
        onLandmarkReady: () -> Unit = ::onDefaultLandmarkReady,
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
            localRefreshCtx = ctx.applicationContext
            localEntityJson = entityJson
            localConfig = cfg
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

    private fun onDefaultLandmarkReady() {
        if (AmapTransitShare.onLandmarkBitmapReady()) return
        val appCtx = localRefreshCtx ?: return
        val json = localEntityJson ?: return
        val cfg = localConfig ?: return
        if (posted && cfg.enabled) {
            update(appCtx, json, cfg)
        }
    }

    fun cancel(ctx: Context) {
        if (!posted) return
        posted = false
        naviShown = false
        lastStatus = null
        localEntityJson = null
        localConfig = null
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        FocusPermissionHelper.ensureXmsfRestoredOnCancel(ctx)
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
                NotificationChannel(CHANNEL_ID, "公交地铁超级岛", NotificationManager.IMPORTANCE_HIGH).apply {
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
        val isFirstPost = !posted
        lastStatus = statusKey
        val busLastStopFloat = !c.isSubway && c.status == TransitCodes.NEXT_DESTINATION
        val shouldFloat = isFirstPost || (isMilestoneChange && (c.status in FLOAT_AT || busLastStopFloat))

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
            if (c.rightLine.isNotEmpty()) {
                putParcelable(
                    PIC_RIGHT,
                    Icon.createWithBitmap(TransitDrawables.capsuleChip(c.rightLine, c.rightLineColor, dp)),
                )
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

        val template20Mode = isTemplate20RidingStage(c)
        val showWalkAction = !template20Mode && c.button.isNotEmpty() && cfg.showWalkButton && walkTap != null
        val showQrAction = !template20Mode && !showWalkAction && cfg.showQrShortcut && qrTap != null && isQrShortcutEligible(trip, c)

        val param = buildFocusParamJson(
            trip = trip,
            c = c,
            cfg = cfg,
            title = title,
            content = content,
            lineRow = lineRow,
            milestone = isMilestoneChange,
            shouldFloat = shouldFloat,
            protocolVersion = FocusPermissionHelper.focusProtocolVersion(ctx).coerceAtLeast(1),
            includeWalkAction = showWalkAction,
            includeQrAction = showQrAction,
        )
        val extras = Bundle().apply {
            putBundle("miui.focus.pics", pics)
            putParcelable("miui.appIcon", mainIcon)
            putString("miui.focus.param.channeltype", "travel01")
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
            .setSmallIcon(R.drawable.ic_stat_transit)
            .setContentTitle(title)
            .setContentText(content.ifEmpty { lineRow })
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(!shouldFloat)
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

        // 免 Root 降级标准模板且启用 Shizuku 云控绕过时，在 com.xiaomi.xmsf 临时断网窗口内发布并自动恢复联网
        if (effectiveMode == CardRenderMode.SYSTEM_TEMPLATE &&
            cfg.shizukuXmsfBypass &&
            FocusPermissionHelper.isShizukuAuthorized()
        ) {
            FocusPermissionHelper.runWithXmsfBypassAsync(ctx) {
                nm.notify(NOTIFICATION_ID, n)
            }
        } else {
            nm.notify(NOTIFICATION_ID, n)
        }
        posted = true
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

    internal fun isTemplate20RidingStage(c: AmapTransitCard.Card): Boolean =
        c.kind == AmapTransitCard.Card.KIND_RIDING || c.kind == AmapTransitCard.Card.KIND_TRANSFER

    internal fun isWaitArrivingSoon(c: AmapTransitCard.Card): Boolean {
        if (c.kind != AmapTransitCard.Card.KIND_WAITING) return false
        val wait = c.waiting?.firstOrNull()
        val combined = listOfNotNull(
            wait?.realtime1,
            wait?.realtime2,
            c.rightGray,
            c.rightWhite,
        ).joinToString(" ")
        if (combined.contains("即将进站") || combined.contains("进站中") || combined.contains("已进站")) {
            return true
        }
        if (c.rightGray.trim() == "进站") return true
        val stops = STOPS_RE.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (stops != null && stops <= 1) return true
        val mins = MINS_RE.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return mins != null && mins in 1..3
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
        protocolVersion: Int = 3,
        includeWalkAction: Boolean = !isTemplate20RidingStage(c) && c.button.isNotEmpty() && cfg.showWalkButton,
        includeQrAction: Boolean = !isTemplate20RidingStage(c) && !includeWalkAction && cfg.showQrShortcut && isQrShortcutEligible(trip, c),
    ): JSONObject {
        val compact = cfg.capsuleDensity == CapsuleDensity.COMPACT
        val leftTitle = if (compact && c.leftLine.isNotEmpty()) "" else c.leftWhite
        val rightTitle = if (compact) {
            c.rightWhite
        } else {
            listOf(c.rightWhite, c.rightGray).filter { it.isNotEmpty() }.joinToString(" ")
        }
        val highlightNear = cfg.nearStopHighlight > 0 && c.remainStops in 1..cfg.nearStopHighlight
        val template20Mode = isTemplate20RidingStage(c)
        val waitSoon = isWaitArrivingSoon(c)
        val business = if (c.kind == AmapTransitCard.Card.KIND_WALK || c.kind == AmapTransitCard.Card.KIND_WALK_NAVI) {
            "navigation"
        } else {
            "transit"
        }

        val baseTitle = resolveBaseTitle(c, title)
        val baseContent = resolveBaseContent(trip, c, content, lineRow)
        val baseSpecial = resolveBaseSpecialTitle(trip, c)
        val smallIslandTitle = rightTitle.ifEmpty { baseTitle }

        val island = JSONObject()
            .put("islandProperty", 1)
            .put("islandOrder", false)
            .put("dismissIsland", false)
            .put("needCloseAnimation", true)
            .put("islandTimeout", 7200)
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
                                    .put("content", "")
                                    .put("showHighlightColor", false)
                                    // 关闭窄体压缩，沿用系统默认 MiSans 字体以保持胶囊与展开态字形统一
                                    .put("narrowFont", false),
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
                                    .put("title", smallIslandTitle)
                                    .put("content", "")
                                    .put("showHighlightColor", highlightNear || waitSoon)
                                    .put("narrowFont", false),
                            ),
                    ),
            )
            .put(
                "smallIslandArea",
                JSONObject().put(
                    "imageTextInfoRight",
                    JSONObject()
                        .put("type", 6)
                        .put(
                            "textInfo",
                            JSONObject()
                                .put("title", smallIslandTitle)
                                .put("showHighlightColor", highlightNear || waitSoon)
                                .put("narrowFont", false),
                        )
                        .put("picInfo", JSONObject().put("type", 4).put("pic", PIC_MAIN)),
                ),
            )

        if (highlightNear) {
            island.put("highlightColor", "#F59E0B")
        } else if (waitSoon) {
            island.put("highlightColor", "#34D399")
        }

        val baseTitleColor = when {
            template20Mode && (highlightNear || c.status == TransitCodes.NEXT_DESTINATION || c.kind == AmapTransitCard.Card.KIND_TRANSFER) ->
                "#F59E0B"
            !template20Mode && waitSoon -> "#34D399"
            c.kind == AmapTransitCard.Card.KIND_OFF_ROUTE -> "#F59E0B"
            else -> null
        }

        val baseInfo = JSONObject()
            .put("type", 2)
            .put("title", baseTitle)
            .put("content", baseContent)
            .apply {
                if (baseTitleColor != null) {
                    put("colorTitle", baseTitleColor)
                    put("colorTitleDark", baseTitleColor)
                }
                if (baseSpecial.isNotEmpty()) {
                    put("specialTitle", baseSpecial)
                }
            }

        val o = JSONObject()
            .put("protocol", protocolVersion.coerceAtLeast(1))
            .put("scene", "template_v2")
            .put("business", business)
            .put("ticker", c.lockTitle.ifEmpty { baseTitle })
            .put("tickerPic", PIC_MAIN)
            .put("aodTitle", c.lockTitle.ifEmpty { baseTitle })
            .put("aodPic", PIC_MAIN)
            .put("enableFloat", shouldFloat)
            .put("islandFirstFloat", shouldFloat)
            .put("isShowNotification", true)
            .put("reopen", "reopen")
            .put("updatable", true)
            .put("param_island", island)
            .put("title", baseTitle)
            .put("content", baseContent)
            .put("showSmallIcon", false)
            .put("padding", true)
            .put("baseInfo", baseInfo)
            .put("picInfo", JSONObject().put("type", 1).put("pic", PIC_MAIN))

        if (template20Mode) {
            // 模版 20（乘车中 / 换乘）：文本组件 2 + 识别图形组件 1 + 进度组件 3（multiProgressInfo），绝对禁止下发按钮组件
            val nodeCount = if (cfg.showProgressNodes) {
                (c.stations?.size ?: ((trip.current?.via?.size ?: 0) + 2)).coerceIn(1, 4)
            } else {
                0
            }
            val percent = resolveRideProgressPercent(trip, c, nodeCount)
            val colorHex = resolveProgressColorHex(c.lineBg)
            o.put(
                "multiProgressInfo",
                JSONObject()
                    .put("title", buildRideProgressTitle(c))
                    .put("progress", percent)
                    .put("color", colorHex)
                    .put("points", nodeCount),
            )
        } else {
            // 模版 10（候车 / 出站 / 步行）：文本组件 2 + 识别图形组件 1 + 按钮组件 3（仅用 hintInfo.actionInfo，避免与顶层 actions 上下重复）
            val hintTitle = buildTemplate10HintTitle(c)
            val actionKey: String?
            val actionLabel: String?
            when {
                includeWalkAction && c.button.isNotEmpty() -> {
                    actionKey = ACTION_WALK_KEY
                    actionLabel = c.button
                }
                includeQrAction -> {
                    actionKey = ACTION_QR_KEY
                    actionLabel = "乘车码"
                }
                else -> {
                    actionKey = null
                    actionLabel = null
                }
            }

            val hintObj = JSONObject()
                .put("type", 1)
                .put("title", hintTitle)
            if (actionKey != null && actionLabel != null) {
                hintObj.put(
                    "actionInfo",
                    JSONObject()
                        .put("action", actionKey)
                        .put("actionTitle", actionLabel)
                        .put("type", 2)
                        .put("actionTitleColor", "#FFFFFF")
                        .put("actionBgColor", "#1AFFFFFF"),
                )
            }
            o.put("hintInfo", hintObj)
        }
        return o
    }

    private fun resolveBaseTitle(c: AmapTransitCard.Card, fallbackTitle: String): String = when (c.kind) {
        AmapTransitCard.Card.KIND_TRANSFER -> {
            val nextLine = c.rightLine.trim()
            if (nextLine.isNotEmpty()) "即将换乘 $nextLine" else "准备换乘"
        }
        AmapTransitCard.Card.KIND_ARRIVAL -> {
            val stop = c.primary.trim()
            if (stop.isNotEmpty()) "已到站 $stop" else fallbackTitle
        }
        else -> fallbackTitle.ifEmpty { c.primary }.ifEmpty { c.lockTitle }
    }

    private fun resolveBaseContent(
        trip: AmapTransitCard.Trip,
        c: AmapTransitCard.Card,
        fallbackContent: String,
        lineRow: String,
    ): String {
        if (isTemplate20RidingStage(c)) {
            val dirRaw = c.direction.trim()
            val dir = when {
                dirRaw.isEmpty() -> ""
                dirRaw.startsWith("往") -> dirRaw
                dirRaw.endsWith("方向") -> "往${dirRaw.removeSuffix("方向")}"
                else -> dirRaw
            }
            val cleanSecondary = c.secondary
                .replace(TRAILING_ARRIVAL_RE, "")
                .trim()
            val transferInfo = when {
                c.kind == AmapTransitCard.Card.KIND_TRANSFER ->
                    c.secondaryLine.trim().ifEmpty { c.rightWhite.trim() }
                cleanSecondary.isNotEmpty() -> {
                    val nextLine = findNextTransitShortLine(trip)
                    val offName = trip.current?.offName?.trim().orEmpty()
                    var enriched = if (offName.isNotEmpty() && cleanSecondary.contains("换乘") && !cleanSecondary.contains(offName)) {
                        cleanSecondary.replaceFirst("换乘", " ${offName}换乘").replace("  ", " ").trim()
                    } else {
                        cleanSecondary
                    }
                    if (enriched.endsWith("换乘") && nextLine.isNotEmpty()) {
                        enriched = "$enriched$nextLine"
                    }
                    enriched
                }
                else -> ""
            }
            return listOf(dir, transferInfo)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
                .ifEmpty { lineRow }
                .ifEmpty { fallbackContent }
        }
        return when (c.kind) {
            AmapTransitCard.Card.KIND_WAITING -> {
                lineRow.ifEmpty { c.lockSubtitle }.ifEmpty { fallbackContent }
            }
            AmapTransitCard.Card.KIND_ARRIVAL -> {
                val exit = c.secondaryLine.trim()
                val raw = c.lockSubtitle.trim()
                if (exit.isNotEmpty()) {
                    "请前往${exit}出站"
                } else {
                    raw.ifEmpty { "请准备下车" }
                }
            }
            AmapTransitCard.Card.KIND_WALK -> {
                val dest = c.secondary.trim()
                val next = c.secondaryLine.trim()
                listOfNotNull(
                    dest.takeIf { it.isNotEmpty() }?.let { "前往 $it" },
                    next.takeIf { it.isNotEmpty() },
                ).joinToString(" · ").ifEmpty { c.lockTitle }
            }
            else -> fallbackContent.ifEmpty { lineRow }
        }
    }

    private fun findNextTransitShortLine(trip: AmapTransitCard.Trip): String {
        val idx = trip.currentIndex()
        if (idx < 0) return ""
        val next = trip.navi.drop(idx + 1).firstOrNull { TransitCodes.isBusOrSubway(it.type) } ?: return ""
        return AmapTransitCard.compactHeaderChip(next.lineName, next.type)
    }

    private fun resolveBaseSpecialTitle(trip: AmapTransitCard.Trip, c: AmapTransitCard.Card): String = when (c.kind) {
        AmapTransitCard.Card.KIND_WAITING -> {
            val lineName = c.waiting?.firstOrNull()?.name?.takeIf { it.isNotEmpty() }
                ?: trip.current?.lineName?.takeIf { it.isNotEmpty() }
                ?: c.line
            AmapTransitCard.compactHeaderChip(lineName, trip.current?.type ?: c.type)
                .ifEmpty { c.leftLine.trim() }
        }
        AmapTransitCard.Card.KIND_TRANSFER -> findNextTransitShortLine(trip).ifEmpty { c.rightLine.trim() }
        AmapTransitCard.Card.KIND_ARRIVAL -> c.leftLine.trim()
        AmapTransitCard.Card.KIND_WALK, AmapTransitCard.Card.KIND_WALK_NAVI ->
            if (trip.current?.type?.trim() == TransitCodes.BIKE) "骑行" else "步行"
        else -> {
            val lineName = c.line.takeIf { it.isNotEmpty() } ?: trip.current?.lineName.orEmpty()
            AmapTransitCard.compactHeaderChip(lineName, trip.current?.type ?: c.type)
        }
    }

    private fun buildRideProgressTitle(c: AmapTransitCard.Card): String {
        val parts = ArrayList<String>(2)
        if (c.kind == AmapTransitCard.Card.KIND_TRANSFER) {
            parts += "即将到达换乘站"
        } else if (c.remainStops > 0) {
            parts += "余 ${c.remainStops} 站"
        } else if (c.status == TransitCodes.ARRIVE_COMMON_STATION) {
            parts += "正在停靠"
        }
        val arrival = c.arrivalClockText.trim()
        if (arrival.isNotEmpty()) {
            parts += "${arrival}到达"
        } else if (c.etaTimeText.isNotEmpty()) {
            parts += c.etaTimeText.trim()
        }
        return parts.joinToString(" · ").ifEmpty { "乘车行程进行中" }
    }

    private fun buildTemplate10HintTitle(c: AmapTransitCard.Card): String = when (c.kind) {
        AmapTransitCard.Card.KIND_WAITING -> {
            val wait = c.waiting?.firstOrNull()
            val stopRaw = c.rightGray.trim()
            val minRaw = wait?.realtime1?.trim().orEmpty().ifEmpty { c.rightWhite.trim() }
            if (minRaw.contains("不在运营") || minRaw.contains("已过末班")) {
                minRaw
            } else {
                val stopText = formatCompactStops(stopRaw)
                val minText = formatCompactMinutes(minRaw).takeIf { it != "候车中" }.orEmpty()
                val primaryMeta = listOf(stopText, minText).filter { it.isNotEmpty() }.distinct()
                if (primaryMeta.isNotEmpty()) {
                    primaryMeta.joinToString(" · ")
                } else {
                    wait?.realtime2?.trim()
                        ?.takeIf { it.isNotEmpty() && !it.contains("详情关注站台信息") }
                        ?: c.lockSubtitle.trim().ifEmpty { "正在候车 · ${c.primary}" }
                }
            }
        }
        AmapTransitCard.Card.KIND_ARRIVAL -> {
            val exit = c.secondaryLine.trim()
            if (exit.isNotEmpty()) "${exit}出站" else c.lockSubtitle.trim().ifEmpty { "已到站" }
        }
        AmapTransitCard.Card.KIND_WALK -> {
            c.lockSubtitle.trim().ifEmpty { "请沿导航路线前往" }
        }
        AmapTransitCard.Card.KIND_WALK_NAVI -> {
            c.progressFrom.trim()
                .takeIf { it.isNotEmpty() && it != "当前位置" }
                ?: c.lockSubtitle.trim().ifEmpty { "正在步行导航" }
        }
        else -> c.lockSubtitle.trim().ifEmpty { c.secondary.trim() }.ifEmpty { c.primary }
    }

    private fun formatCompactStops(raw: String): String {
        if (raw.isEmpty()) return ""
        val num = STOPS_RE.find(raw)?.groupValues?.getOrNull(1)
        return when {
            num != null -> "距 $num 站"
            raw == "进站" -> "即将进站"
            else -> raw
        }
    }

    private fun formatCompactMinutes(raw: String): String {
        if (raw.isEmpty()) return ""
        val num = MINS_RE.find(raw)?.groupValues?.getOrNull(1)
        return when {
            num != null -> "约 $num 分钟"
            raw == "进站中" || raw == "已进站" -> raw
            else -> raw
        }
    }

    /**
     * 让 `multiProgressInfo.progress` 贴合 HyperOS 3 SystemUI 对 `points` 节点的实际落点，
     * 避免出现蓝色实线滞后于高亮当前节点双环、中间留出灰底空轨的视觉割裂。
     */
    /**
     * 解析乘车/换乘阶段下一程换乘线短码（如 `1` / `56路`）与线路色，供定制卡片及焦点胶囊共用。
     */
    internal fun resolveNextTransferBadge(trip: AmapTransitCard.Trip): Pair<String, Int>? {
        val idx = trip.currentIndex()
        if (idx < 0) return null
        val next = trip.navi.drop(idx + 1).firstOrNull { TransitCodes.isBusOrSubway(it.type) } ?: return null
        val short = AmapTransitCard.shortLineCode(next.lineName, next.type).removePrefix("地铁").trim()
        if (short.isEmpty()) return null
        return short to TransitCodes.parseColor(next.lineBg)
    }

    internal fun resolveRideProgressPercent(trip: AmapTransitCard.Trip, c: AmapTransitCard.Card, points: Int): Int {
        val leg = trip.current
        val totalStops = (leg?.via?.size ?: 0) + 1
        val doneStops = (totalStops - (leg?.remain ?: totalStops)).coerceIn(0, totalStops)
        val rawPercent = when {
            c.kind == AmapTransitCard.Card.KIND_TRANSFER -> 100
            trip.legPercent in 0.0..1.0 -> (trip.legPercent * 100).toInt()
            else -> doneStops * 100 / totalStops.coerceAtLeast(1)
        }
        return alignProgressWithMultiNodes(
            rawPercent = if (rawPercent in 1..4) 5 else rawPercent.coerceIn(0, 100),
            points = points,
        )
    }

    private fun alignProgressWithMultiNodes(rawPercent: Int, points: Int): Int {
        if (points <= 0 || rawPercent <= 0 || rawPercent >= 100) return rawPercent
        val clamped = rawPercent.coerceIn(5, 100)
        val anchors = when (points) {
            1 -> intArrayOf(50)
            2 -> intArrayOf(30, 76)
            3 -> intArrayOf(25, 68, 95)
            else -> intArrayOf(20, 48, 74, 95)
        }
        val idx = ((clamped * anchors.size) / 100).coerceIn(0, anchors.lastIndex)
        return maxOf(clamped, anchors[idx])
    }

    private fun resolveProgressColorHex(lineBg: Int): String {
        if (lineBg == 0 || lineBg == TransitCodes.DEFAULT_COLOR_INT) return "#4A86FF"
        return TransitCodes.toHex(lineBg)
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
