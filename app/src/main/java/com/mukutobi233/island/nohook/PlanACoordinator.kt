package com.mukutobi233.island.nohook

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.mukutobi233.island.amap.TransitCodes
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.prefs.TransitConfig
import com.mukutobi233.island.ui.LsposedBridge

/**
 * 方案 A 双引擎统一协调器：
 * - 前台开启高德导航时，由 MukuAccessibilityService 瞬时抓取线路/上车站/实时车况并立刻弹出超级岛；
 * - 切回桌面或乘车途中，由 MukuNotificationListener 基于同份 SessionState 接力更新到站通知、保活驻留与 NFC 出站秒消。
 */
internal object PlanACoordinator {

    private val handler = Handler(Looper.getMainLooper())
    private val state = AmapNotificationParser.SessionState()
    private val activeAmapIds = HashSet<Int>()

    private var holdingSubwayExit = false
    private var lastEntityPosted: String? = null
    private var lastA11yFingerprint: String? = null
    private var postedFromA11y = false
    private var exitTimeoutRunnable: Runnable? = null
    private var cancelDebounceRunnable: Runnable? = null

    @Synchronized
    fun shouldTakeOver(cfg: TransitConfig): Boolean {
        if (!cfg.enabled) return false
        return when (cfg.engineMode) {
            EngineMode.LSPOSED_ONLY -> false
            EngineMode.NOTIFICATION_ONLY -> true
            EngineMode.AUTO -> !LsposedBridge.isAmapHookKnownActive()
        }
    }

    @Synchronized
    fun onNotificationPosted(
        context: Context,
        snap: AmapNotificationParser.NotifSnapshot,
        cfg: TransitConfig,
    ) {
        cancelDebounceRunnable?.let { handler.removeCallbacks(it) }

        val result = AmapNotificationParser.parseAmap(snap, state)
        val tagDesc = when (result) {
            is AmapNotificationParser.ParseResult.KeepAlive -> "KeepAlive"
            is AmapNotificationParser.ParseResult.Ignore -> "Ignore"
            is AmapNotificationParser.ParseResult.NativeWalk -> "NativeWalk(1236)"
            is AmapNotificationParser.ParseResult.EndTrip -> "EndTrip"
            is AmapNotificationParser.ParseResult.TransitEntity -> "Hit(${result.summary})"
        }
        MukuNotificationListener.CaptureStore.add(
            "AMAP",
            "id=${snap.id} ch=${snap.channel} ongoing=${snap.ongoing} title=\"${snap.title}\" text=\"${snap.text}\" big=\"${snap.bigText}\" sub=\"${snap.subText}\" cv=${snap.contentTexts} focus=${snap.focusParam.isNotEmpty()} -> $tagDesc",
        )

        if (result !is AmapNotificationParser.ParseResult.Ignore) {
            activeAmapIds += snap.id
        }
        if (!shouldTakeOver(cfg)) return

        when (result) {
            is AmapNotificationParser.ParseResult.KeepAlive,
            is AmapNotificationParser.ParseResult.Ignore -> Unit

            is AmapNotificationParser.ParseResult.NativeWalk -> {
                if (!holdingSubwayExit && !postedFromA11y) {
                    TransitIslandManager.cancel(context)
                    lastEntityPosted = null
                }
            }

            is AmapNotificationParser.ParseResult.EndTrip -> clearActiveTrip(context)

            is AmapNotificationParser.ParseResult.TransitEntity -> {
                postedFromA11y = false
                lastA11yFingerprint = null
                holdingSubwayExit = false
                exitTimeoutRunnable?.let { handler.removeCallbacks(it) }
                postEntity(context, result.json, cfg)
                if (result.status == TransitCodes.ARRIVE_FINAL_DESTINATION) {
                    handler.postDelayed({
                        if (!holdingSubwayExit) TransitIslandManager.cancel(context)
                    }, 25_000L)
                }
            }
        }
    }

    @Synchronized
    fun onNotificationRemoved(context: Context, notifId: Int, cfg: TransitConfig) {
        activeAmapIds.remove(notifId)
        if (activeAmapIds.isNotEmpty() || state.lineName.isEmpty()) return

        cancelDebounceRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            synchronized(PlanACoordinator) {
                if (activeAmapIds.isNotEmpty()) return@Runnable
                if (!shouldTakeOver(LsposedBridge.config.value)) {
                    state.reset()
                    return@Runnable
                }
                if (state.lastIsSubway) {
                    startSubwayExitHold(context, cfg)
                } else {
                    clearActiveTrip(context)
                    MukuNotificationListener.CaptureStore.add("PARSE", "高德通知已全部关闭 -> 自动收起公交岛")
                }
            }
        }
        cancelDebounceRunnable = r
        handler.postDelayed(r, 2_500L)
    }

    @Synchronized
    fun onAccessibilityScreen(context: Context, lines: List<String>, cfg: TransitConfig) {
        if (!shouldTakeOver(cfg)) return

        when (val res = AmapAccessibilityParser.parse(lines, state)) {
            is AmapAccessibilityParser.ScreenResult.Ignore -> Unit

            is AmapAccessibilityParser.ScreenResult.NavEndedOnDetails -> {
                if (postedFromA11y || activeAmapIds.isEmpty()) {
                    if (state.lastIsSubway &&
                        (state.lastStatus == TransitCodes.ARRIVE_LINE_DESTINATION ||
                            state.lastStatus == TransitCodes.NEXT_DESTINATION)
                    ) {
                        startSubwayExitHold(context, cfg)
                    } else if (state.lineName.isNotEmpty()) {
                        clearActiveTrip(context)
                        MukuNotificationListener.CaptureStore.add("A11Y", "检测到高德界面「结束导航」 -> 收起测试/导航超级岛")
                    }
                }
            }

            is AmapAccessibilityParser.ScreenResult.TransitUpdate -> {
                if (res.fingerprint == lastA11yFingerprint && lastEntityPosted != null) return
                lastA11yFingerprint = res.fingerprint
                postedFromA11y = true
                holdingSubwayExit = false
                exitTimeoutRunnable?.let { handler.removeCallbacks(it) }
                postEntity(context, res.json, cfg)
                MukuNotificationListener.CaptureStore.add("A11Y", "瞬时感知导航页 -> ${res.summary}")
            }
        }
    }

    @Synchronized
    fun onMiCardNfcNotification(context: Context, id: Int, rawText: String, cfg: TransitConfig) {
        MukuNotificationListener.CaptureStore.add("NFC", "id=$id text=$rawText")
        val route = TransitCodes.parseNfcExitRoute(rawText) ?: return
        if (!cfg.nfcAutoDismiss || !holdingSubwayExit) return

        clearActiveTrip(context)
        MukuNotificationListener.CaptureStore.add("NFC", "匹配出站扣费 [$route]，免 Root 秒消地铁出站卡")
    }

    private fun startSubwayExitHold(context: Context, cfg: TransitConfig) {
        val holdJson = AmapNotificationParser.buildSubwayExitHoldJson(state, System.currentTimeMillis()) ?: return
        holdingSubwayExit = true
        postedFromA11y = false
        postEntity(context, holdJson, cfg)
        val timeoutMs = cfg.subwayExitTimeoutSec * 1000L
        exitTimeoutRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            synchronized(PlanACoordinator) {
                if (!holdingSubwayExit) return@Runnable
                clearActiveTrip(context)
                MukuNotificationListener.CaptureStore.add(
                    "PARSE",
                    "地铁出站保留超时 (${cfg.subwayExitTimeoutSec}s)，自动收起",
                )
            }
        }
        exitTimeoutRunnable = r
        handler.postDelayed(r, timeoutMs)
        MukuNotificationListener.CaptureStore.add(
            "PARSE",
            "高德已收起通知 -> 保持地铁出站卡 ${cfg.subwayExitTimeoutSec}s 等待 NFC 扣费",
        )
    }

    private fun clearActiveTrip(context: Context) {
        holdingSubwayExit = false
        postedFromA11y = false
        lastA11yFingerprint = null
        lastEntityPosted = null
        exitTimeoutRunnable?.let { handler.removeCallbacks(it) }
        TransitIslandManager.cancel(context)
        state.reset()
    }

    private fun postEntity(context: Context, json: String, cfg: TransitConfig) {
        lastEntityPosted = json
        val appCtx = context.applicationContext
        TransitIslandManager.update(appCtx, json, cfg) {
            val latest = lastEntityPosted ?: return@update
            TransitIslandManager.update(appCtx, latest, LsposedBridge.config.value)
        }
    }
}
