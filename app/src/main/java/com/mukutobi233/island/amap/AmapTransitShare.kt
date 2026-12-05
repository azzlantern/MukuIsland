package com.mukutobi233.island.amap

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import com.mukutobi233.island.island.TransitIslandManager
import com.mukutobi233.island.prefs.EngineMode
import com.mukutobi233.island.xposed.Xp
import org.json.JSONArray
import org.json.JSONObject
import java.util.LinkedHashMap

/**
 * 运行在高德主进程中的出行数据汇总中枢：
 * - 监听 `NativesModuleWearable` 的 `bizType 103`（卡片）、`113`（规划/实时）和 `101`（联程步行）；
 * - 在独立工作线程推进 [AmapTransitMilestones] 里程碑与停留定时器；
 * - 生成 ColorOS 级别完整实体，并转交 [TransitIslandManager] 渲染发布 HyperOS 4 超级岛。
 */
internal object AmapTransitShare {
    private const val TAG = "TransitShare: "
    private const val WEARABLE = "com.amap.bundle.wearable.ajx.NativesModuleWearable"

    private const val RIDE_BIZ = 103
    private const val LIVE_BIZ = 113
    private const val WALK_BIZ = 101
    private const val PLAN_TYPE = 24
    private const val RIDE_TYPE = 25

    private const val WALK_NAVI_STALE_MS = 60_000L
    private const val WALK_ISLAND_STALE_MS = 5_000L
    private const val NEAR_M = 200
    private const val FAR_M = 300
    private const val SILENCE_MS = 30 * 60_000L
    private const val ARRIVAL_SILENCE_MS = 15 * 60_000L
    private const val FINAL_MS = 30_000L
    private const val BUS_LAST_MS = 35_000L
    private const val KEEPALIVE_MS = 60_000L

    private val RAIL_HINTS = arrayOf("号线", "地铁", "城际", "轨道", "铁路", "有轨", "APM", "轻轨", "磁浮", "云巴")

    private val worker: Handler = Xp.newWorkerHandler("mukuisland-transit")
    private val milestones = AmapTransitMilestones { Xp.config.subwayExitTimeoutSec * 1000L }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var appClassLoader: ClassLoader? = null

    @Volatile
    private var navigating = false

    @Volatile
    private var capsules: JSONArray? = null

    private val plans = ArrayDeque<JSONObject>()
    private var card: JSONObject? = null
    private var lastCardIndex: Int? = null
    private val cardFor = HashMap<Int, JSONObject>()
    private var live: JSONObject? = null

    private var tripId = ""
    private val exits = HashMap<Int, String>()
    private var finalShown = false
    private var finalAt = 0L
    private var finalOnExit = false

    @Volatile
    private var walkIslandAt = 0L
    private var walkMsg: JSONObject? = null
    private var walkMsgAt = 0L
    private var nearLeg = -1
    private var lastHeard = ""

    private var countLeg = -1
    private var firstCountLeg = -1
    private var firstCount = -1

    @Volatile
    private var simulating = false
    private var lastCaps: JSONArray? = null

    @Volatile
    private var lastSent: String? = null
    private var lastSentAt = 0L

    @Volatile
    private var lastStatus = ""

    @Volatile
    private var lastKind = ""

    private val dismissRunnable = Runnable { dismissAll("silence") }
    private val tickRunnable = Runnable { update() }
    private val finalCardRunnable = Runnable { showFinal("last_ride") }

    fun attachAppContext(context: Context) {
        appContext = context
    }

    fun install(cl: ClassLoader) {
        appClassLoader = cl
        Xp.addConfigListener(notifyNow = false) { cfg ->
            worker.post {
                val ctx = appContext ?: return@post
                if (!cfg.enabled || cfg.engineMode == EngineMode.NOTIFICATION_ONLY) {
                    TransitIslandManager.cancel(ctx)
                } else {
                    lastSent?.let { TransitIslandManager.update(ctx, it) }
                }
            }
        }
        runCatching {
            val module = Xp.findClass(WEARABLE, cl)
            for (name in arrayOf("bizBegin", "bizBeginWithData", "bizEnd", "sendMessage")) {
                runCatching {
                    Xp.hookAll("amap.share.$name", module, name) { chain ->
                        val a = chain.args
                        val biz = a.firstOrNull { it is Int } as? Int
                        val text = a.firstOrNull { it is String } as? String
                        if (biz == RIDE_BIZ || biz == LIVE_BIZ) {
                            Ledger.record(name, biz, text)
                        }
                        if (name == "sendMessage") {
                            if (text != null && (biz == RIDE_BIZ || biz == LIVE_BIZ)) {
                                worker.post { if (!simulating) takePayload(biz, text) }
                            } else if (text != null && biz == WALK_BIZ) {
                                worker.post { if (!simulating) takeWalkNavi(text) }
                            }
                        } else if (biz == RIDE_BIZ) {
                            val closed = name == "bizEnd"
                            worker.post { if (!simulating) onRideChannel(closed) }
                        }
                        chain.proceed()
                    }
                }.onFailure { t ->
                    Xp.d("${TAG}$name 未挂载: $t")
                }
            }
            Xp.log("${TAG}已挂载 NativesModuleWearable 通道监听")
        }.onFailure { t ->
            Xp.w("${TAG}挂载 NativesModuleWearable 失败: $t")
        }
    }

    fun onWalkIslandState(posted: Boolean) {
        val was = walkIslandUp()
        walkIslandAt = if (posted) SystemClock.uptimeMillis() else 0L
        if (was != walkIslandUp()) worker.post { update() }
    }

    fun walkIslandUp(): Boolean =
        !simulating && walkIslandAt != 0L &&
            SystemClock.uptimeMillis() - walkIslandAt < WALK_ISLAND_STALE_MS

    private fun walkNaviUp(): Boolean =
        walkMsg != null && SystemClock.uptimeMillis() - walkMsgAt < WALK_NAVI_STALE_MS

    fun onLandmarkBitmapReady(): Boolean {
        val ctx = appContext ?: return false
        val entity = lastSent ?: return false
        worker.post {
            if (Xp.config.enabled) {
                TransitIslandManager.update(ctx, entity)
            }
        }
        return true
    }

    /** 响应通知栏按钮「步行导航」回高德前台后调用。 */
    fun startWalkNavigation() {
        worker.post {
            val caps = capsules ?: return@post
            val at = milestones.legAt
            if (at !in 0 until caps.length() || !isWalkCapsule(caps, at)) {
                Xp.log("${TAG}步行导航忽略：当前第 $at 段非步行")
                return@post
            }
            val plan = plans.firstOrNull { AmapTransitEntity.fits(it, caps) }
            var name = ""
            var lat: Double? = null
            var lng: Double? = null
            if (at + 1 < caps.length() && !isWalkCapsule(caps, at + 1)) {
                val seg = plan?.optJSONArray("segmentlist")?.optJSONObject(rideNumber(caps, at + 1))
                name = seg?.optJSONObject("on_station")?.optString("name")?.trim().orEmpty()
                val coord = seg?.optJSONObject("inport")?.optJSONObject("coord")
                    ?: seg?.optJSONObject("driver_coord_list")?.optJSONObject("start")
                lat = coord?.optString("lat")?.toDoubleOrNull()
                lng = (coord?.optString("lon")?.ifEmpty { null } ?: coord?.optString("lng"))
                    ?.toDoubleOrNull()
            } else {
                val epoi = plan?.optJSONObject("epoi")
                name = epoi?.optString("name")?.trim().orEmpty()
                val coord = epoi?.optJSONObject("coord")
                lat = coord?.optString("lat")?.toDoubleOrNull()
                lng = (coord?.optString("lon")?.ifEmpty { null } ?: coord?.optString("lng"))
                    ?.toDoubleOrNull()
            }
            val cl = appClassLoader
            if (lat == null || lng == null || cl == null) {
                Xp.w("${TAG}步行导航缺少终点坐标或 ClassLoader")
                return@post
            }
            AmapFootNavi.start(cl, lat, lng, name)
        }
    }

    /** 来自 SystemUI NFC 扣费通知或调试接口的出站事件。 */
    fun notifyExited(why: String) {
        worker.post {
            if (finalPending() && finalOnExit) {
                showFinal("nfc_exit:$why")
                return@post
            }
            if (milestones.exited()) {
                Xp.log("${TAG}已收到出站信号 ($why)，提前结束地铁出站保留")
                update()
            }
        }
    }

    fun handleCommand(cmd: String, extraJson: String): String {
        when (cmd) {
            "exited" -> notifyExited(extraJson.ifEmpty { "nfc" })
            "end" -> worker.post { dismissAll("cmd_end") }
            "demo" -> worker.post { postSampleEntity(TransitSamples.DEMO_METRO_RIDING) }
            "demo_wait" -> worker.post { postSampleEntity(TransitSamples.DEMO_WAITING) }
            "demo_transfer" -> worker.post { postSampleEntity(TransitSamples.DEMO_TRANSFER) }
            "demo_arrival" -> worker.post { postSampleEntity(TransitSamples.DEMO_ARRIVAL) }
            "demo_walk" -> worker.post { postSampleEntity(TransitSamples.DEMO_WALK) }
            "demo_bus_wait" -> worker.post { postSampleEntity(TransitSamples.DEMO_BUS_WAITING) }
            "demo_bus_last" -> worker.post { postSampleEntity(TransitSamples.DEMO_BUS_LAST_STOP) }
            "sim" -> worker.post { simulateLastTrip() }
            "fast" -> worker.post { milestones.scale = 0.1 }
            "slow" -> worker.post { milestones.scale = 1.0 }
            "raw" -> worker.post { handleRawJson(extraJson) }
        }
        return describe()
    }

    private fun postSampleEntity(sample: String) {
        lastSent = sample
        lastSentAt = SystemClock.uptimeMillis()
        val ctx = appContext ?: return
        lastKind = TransitIslandManager.update(ctx, sample)
    }

    private fun handleRawJson(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        when {
            o.has("cardData") -> takePayload(RIDE_BIZ, json)
            o.has("datas") -> takePayload(LIVE_BIZ, json)
        }
    }

    // ------------------------------------------------------------------ 载荷消费与状态计算

    private fun takeWalkNavi(text: String) {
        val msg = runCatching { JSONObject(text).optJSONObject("message") }.getOrNull() ?: return
        if (!msg.optBoolean("isFromBus", false) && msg.optInt("trigger_source", 0) != 1) return
        if (capsules == null) return
        if (msg.optInt("status", -1) == 0) {
            if (walkMsg == null) return
            walkMsg = null
            Xp.log("${TAG}联程步行导航结束 (arrived=${msg.optBoolean("isArrived", false)})")
        } else {
            if (walkMsg == null) Xp.log("${TAG}联程步行导航启动")
            walkMsg = msg
            walkMsgAt = SystemClock.uptimeMillis()
        }
        update()
    }

    private fun takePayload(biz: Int, text: String) {
        try {
            val root = JSONObject(text)
            if (biz == RIDE_BIZ) {
                val data = root.optJSONObject("cardData") ?: return
                if (data.optBoolean("userStop", false)) {
                    dismissAll("userStop")
                    return
                }
                val caps = data.optJSONArray("planData")
                if (caps != null && caps.length() > 0) {
                    capsules = caps
                    lastCaps = caps
                }
                val loc = data.optJSONObject("location")
                if (loc != null && loc.has("index")) {
                    lastCardIndex = loc.optInt("index")
                }
                if (data.optString("title").trim().isNotEmpty()) {
                    card = data
                    extractIndex(data)?.let { cardFor[it] = data }
                } else if (capsules == null) {
                    return
                }
            } else {
                val raw = root.opt("datas")
                val datas = when {
                    raw is JSONArray -> raw
                    raw is String -> runCatching { JSONArray(raw) }.getOrNull()
                    else -> null
                } ?: return
                for (i in 0 until datas.length()) {
                    val entry = datas.optJSONObject(i) ?: continue
                    val data = entry.optJSONObject("data") ?: continue
                    when (entry.optInt("type", -1)) {
                        PLAN_TYPE -> {
                            plans.addFirst(data)
                            while (plans.size > 4) plans.removeLast()
                        }
                        RIDE_TYPE -> live = data
                    }
                }
            }
            update()
        } catch (t: Throwable) {
            Xp.w("${TAG}解析载荷异常: $t")
        }
    }

    private fun onRideChannel(closed: Boolean) {
        if (!closed) {
            if (navigating) return
            navigating = true
            if (lastSent != null) dismissAll("new_navi")
            resetState()
            tripId = "mukuisland-pt-${System.currentTimeMillis()}"
            Xp.log("${TAG}高德公交地铁导航已开启")
            return
        }
        navigating = false
        if (lastSent == null && capsules == null) return
        if (finalShown || finalPending() || onLastWalk()) {
            Xp.log("${TAG}导航通道关闭但保留当前收尾态 ($lastKind)")
            return
        }
        dismissAll("channel_closed")
    }

    private fun resetState() {
        worker.removeCallbacks(dismissRunnable)
        worker.removeCallbacks(tickRunnable)
        worker.removeCallbacks(finalCardRunnable)
        capsules = null
        card = null
        lastCardIndex = null
        cardFor.clear()
        live = null
        milestones.reset()
        exits.clear()
        finalShown = false
        finalAt = 0L
        finalOnExit = false
        walkMsg = null
        nearLeg = -1
        lastHeard = ""
        countLeg = -1
        firstCountLeg = -1
        firstCount = -1
    }

    private fun update() {
        worker.removeCallbacks(tickRunnable)
        if (finalShown) return
        val caps = capsules ?: return
        val c = card
        val now = SystemClock.uptimeMillis()
        if (c != null) {
            if (c.optBoolean("userStop", false)) {
                dismissAll("userStop")
                return
            }
            val title = c.optString("title").trim()
            if (c.optBoolean("arrived", false) || title.startsWith("已到达")) {
                showFinal("arrived")
                return
            }
        }
        val n = caps.length()
        val plan = plans.firstOrNull { AmapTransitEntity.fits(it, caps) }
        val at = resolveCurrentLegIndex(c, caps, n, plan) ?: return
        if (at !in 0 until n) return

        milestones.moveTo(at, n, now, { isWalkCapsule(caps, it) }, { isSubwayCapsule(caps, it, plan) })
        val walkOn = walkNaviUp()
        val held = milestones.held(now, walkIslandUp() || walkOn)
        var shown = held?.leg ?: at
        var legCard = cardFor[shown] ?: c
        val status: String
        var liveInfo: AmapTransitEntity.Live? = null
        var wakeAt = 0L
        var walkNaviPayload: JSONObject? = null

        if (held != null) {
            status = held.status
            liveInfo = AmapTransitEntity.Live(0, 1.0, "", JSONArray())
            wakeAt = held.until
        } else if (isWalkCapsule(caps, at) && plan != null && isNearNextStation(caps, at)) {
            shown = at + 1
            legCard = c
            val seg = plan.optJSONArray("segmentlist")?.optJSONObject(rideNumber(caps, shown))
            val total = (seg?.optJSONArray("via_st_list")?.length() ?: -1) + 1
            liveInfo = AmapTransitEntity.Live(
                remain = total.coerceAtLeast(0),
                percent = -1.0,
                curStop = "",
                arrivals = extractArrivals(seg, !isSubwayCapsule(caps, shown, plan)),
            )
            status = TransitCodes.ARRIVE_ORIGIN_NEARBY
        } else if (isWalkCapsule(caps, at)) {
            status = ""
            if (walkOn) walkNaviPayload = walkMsg
            if (plan != null && at + 1 < n && !isWalkCapsule(caps, at + 1) && !isSubwayCapsule(caps, at + 1, plan)) {
                val nextSeg = plan.optJSONArray("segmentlist")?.optJSONObject(rideNumber(caps, at + 1))
                val (busStart, busEnd) = extractBusServiceTimes(nextSeg)
                liveInfo = AmapTransitEntity.Live(
                    remain = -1,
                    percent = -1.0,
                    curStop = "",
                    arrivals = extractArrivals(nextSeg, bus = true),
                    startTime = busStart,
                    endTime = busEnd,
                )
            }
        } else {
            liveInfo = observeRide(at, caps, plan, legCard, now)
            val group = live?.optJSONObject("locationData")?.optInt("groupIndex", -1) ?: -1
            val tip = if (group != at) -1 else live?.optJSONObject("arriveRemind")?.optInt("tipType", -1) ?: -1
            val step = milestones.rideStatus(liveInfo.remain, at == n - 1, tip == 48, plan != null, now)
            status = step.status
            wakeAt = step.wakeAt
            if (finalPending() && at == n - 1 && liveInfo.remain >= 2 &&
                status != TransitCodes.ARRIVE_LINE_DESTINATION
            ) {
                worker.removeCallbacks(finalCardRunnable)
                finalAt = 0L
                finalOnExit = false
            }
        }

        if (wakeAt > now) worker.postDelayed(tickRunnable, wakeAt - now)

        val nearby = status == TransitCodes.ARRIVE_ORIGIN_NEARBY
        val exit = if (nearby) "" else AmapTransitEntity.exit(legCard)
            .also { if (it.isNotEmpty()) exits[shown] = it }
            .ifEmpty { exits[shown].orEmpty() }
        val guide = if (nearby) "" else AmapTransitEntity.sentence(legCard)
        val fallback = if (plan == null) {
            AmapTransitEntity.Fallback(ArrayList(milestones.seen), milestones.boardRemain)
        } else null

        val entity = AmapTransitEntity.build(
            plan = plan,
            capsules = caps,
            card = legCard,
            current = shown,
            status = status,
            live = liveInfo,
            fallback = fallback,
            exit = exit,
            guide = guide,
            id = tripId,
            walkNavi = walkNaviPayload,
        )

        if (status == TransitCodes.ARRIVE_LINE_DESTINATION && shown == n - 1 && finalAt == 0L) {
            finalOnExit = isSubwayCapsule(caps, shown, plan)
            val waitMs = if (finalOnExit) {
                (Xp.config.subwayExitTimeoutSec * 1000L * milestones.scale).toLong()
            } else {
                (BUS_LAST_MS * milestones.scale).toLong()
            }
            finalAt = now + waitMs
            worker.postDelayed(finalCardRunnable, waitMs)
        }

        publishEntity(entity.toString(), status)
        scheduleSilence(status)
    }

    private fun isNearNextStation(caps: JSONArray, at: Int): Boolean {
        if (at + 1 >= caps.length() || isWalkCapsule(caps, at + 1)) {
            nearLeg = -1
            return false
        }
        if (nearLeg != at && nearLeg != -1) nearLeg = -1
        val loc = live?.optJSONObject("locationData")
        val matchesWalk = loc != null && loc.optInt("groupType", -1) != 1 && loc.optInt("groupIndex", -1) == at
        val left = if (matchesWalk) loc.optInt("groupRemainDistance", -1) else -1
        if (left >= 0) {
            if (left <= NEAR_M && nearLeg != at) {
                nearLeg = at
                Xp.log("${TAG}已进入进站 200m 范围 (${left}m)")
            } else if (left > FAR_M && nearLeg == at) {
                nearLeg = -1
            }
        }
        return nearLeg == at
    }

    private fun observeRide(
        at: Int,
        caps: JSONArray,
        plan: JSONObject?,
        c: JSONObject?,
        now: Long,
    ): AmapTransitEntity.Live {
        val locData = live?.optJSONObject("locationData")
        val group = locData?.optInt("groupIndex", -1) ?: -1
        val seg = plan?.optJSONArray("segmentlist")?.optJSONObject(rideNumber(caps, at))
        val remind = live?.optJSONObject("arriveRemind")
        val matchedLive = remind?.takeIf { isLiveForRideLeg(at, caps, seg, locData, it) }
        val loc = if (c != null && extractIndex(c) == at) c.optJSONObject("location") else null
        val bus = !isSubwayCapsule(caps, at, plan)
        val cardCount = loc?.optInt("remainStations", -1) ?: -1
        val liveCount = matchedLive?.optInt("remainStopNum", -1) ?: -1
        val said = if (c == null) -1 else {
            Regex("(\\d+)\\s*站").find(AmapTransitEntity.sentence(c))
                ?.groupValues?.get(1)?.toIntOrNull() ?: -1
        }
        val curStop = matchedLive?.optString("curStopName").orEmpty().replace(" ", "").trim()
        val total = (seg?.optJSONArray("via_st_list")?.length() ?: -1) + 1

        if (firstCountLeg != at) {
            firstCountLeg = at
            firstCount = cardCount
        } else if (cardCount != firstCount) {
            countLeg = at
        }
        if (matchedLive != null) countLeg = at
        val believed = countLeg == at || total <= 0

        val counted = if (believed) {
            listOf(if (bus) liveCount else cardCount, cardCount, liveCount, said).firstOrNull { it >= 0 }
        } else total
        val remain = counted ?: if (milestones.counted || total <= 0) 0 else total

        val heard = "card=$cardCount live=$liveCount cur=$curStop -> $remain"
        if (heard != lastHeard) {
            lastHeard = heard
            Xp.d("${TAG}ride[$at/$total]: $heard")
        }
        val originStop = seg?.optJSONObject("on_station")?.optString("name")?.trim().orEmpty()
        milestones.observe(remain, total, curStop, now, originStop)
        val (busStart, busEnd) = if (bus) extractBusServiceTimes(seg) else ("" to "")
        return AmapTransitEntity.Live(
            remain = remain,
            percent = loc?.optDouble("persent", -1.0) ?: -1.0,
            curStop = curStop,
            arrivals = extractArrivals(seg, bus),
            startTime = busStart,
            endTime = busEnd,
        )
    }

    private fun extractBusServiceTimes(seg: JSONObject?): Pair<String, String> {
        val id = seg?.optString("busid")?.trim().orEmpty()
        val buses = live?.optJSONObject("realtime")?.optJSONArray("buses") ?: return "" to ""
        val b = pickLineItem(buses, "line", id) ?: return "" to ""
        return b.optString("start_time").trim() to b.optString("end_time").trim()
    }

    private fun extractArrivals(seg: JSONObject?, bus: Boolean): JSONArray {
        val out = JSONArray()
        val id = seg?.optString("busid")?.trim().orEmpty()
        val name = seg?.optString("bus_key_name")?.trim().orEmpty()
        val dir = seg?.optString("directionName")?.trim().orEmpty()
        if (!bus) {
            val lines = live?.optJSONArray("subway") ?: return out
            val line = pickLineItem(lines, "lineId", id) ?: return out
            val times = line.optJSONArray("tripTime") ?: return out
            for (i in 0 until times.length()) {
                val t = times.optJSONObject(i) ?: continue
                out.put(
                    JSONObject()
                        .put("mainTitle", t.optString("mainTitle").trim())
                        .put("orderTiptext", t.optString("orderTiptext").trim())
                        .put("lineName", name)
                        .put("lineDirection", dir),
                )
            }
        } else {
            val buses = live?.optJSONObject("realtime")?.optJSONArray("buses") ?: return out
            val b = pickLineItem(buses, "line", id) ?: return out
            val trips = b.optJSONArray("trip")
            val extends = b.optJSONArray("busStatusExtends")
            val fallbackDoc = extends?.optJSONObject(0)
            val tripCount = trips?.length() ?: 0
            if (tripCount > 0) {
                for (i in 0 until tripCount) {
                    val t = trips!!.optJSONObject(i) ?: continue
                    val (mainTitle, orderTip) = AmapTransitEntity.extractBusRealtime(t, b, fallbackDoc)
                    out.put(
                        JSONObject()
                            .put("mainTitle", mainTitle)
                            .put("orderTiptext", orderTip)
                            .put("lineName", name)
                            .put("lineDirection", dir),
                    )
                }
            } else if (fallbackDoc != null) {
                val main = fallbackDoc.optString("main_title").trim()
                val sub = fallbackDoc.optString("sub_title").trim()
                if (main.isNotEmpty()) {
                    out.put(
                        JSONObject()
                            .put("mainTitle", main)
                            .put("orderTiptext", sub)
                            .put("lineName", name)
                            .put("lineDirection", dir),
                    )
                }
            }
        }
        return out
    }

    private fun resolveCurrentLegIndex(
        c: JSONObject?,
        caps: JSONArray,
        n: Int,
        plan: JSONObject?,
    ): Int? {
        c?.let { extractIndex(it) }?.let { return it }
        lastCardIndex?.takeIf { it in 0 until n }?.let { return it }
        val locData = live?.optJSONObject("locationData")
        if (locData != null) {
            val groupIdx = locData.optInt("groupIndex", -1)
            val groupType = locData.optInt("groupType", -1)
            if (groupType == 1) {
                if (groupIdx in 0 until n && !isWalkCapsule(caps, groupIdx)) return groupIdx
                val firstRide = (0 until n).firstOrNull { !isWalkCapsule(caps, it) }
                if (firstRide != null) return firstRide
            } else if (groupIdx in 0 until n) {
                return groupIdx
            }
        }
        return if (plan != null) 0 else null
    }

    private fun isLiveForRideLeg(
        at: Int,
        caps: JSONArray,
        seg: JSONObject?,
        locData: JSONObject?,
        remind: JSONObject,
    ): Boolean {
        val groupIdx = locData?.optInt("groupIndex", -1) ?: -1
        val groupType = locData?.optInt("groupType", -1) ?: -1
        if (groupIdx == at && (groupType != 2 || isWalkCapsule(caps, at))) return true
        // 当高德省略了开头步行胶囊导致 103 索引与 113 groupIndex 错位（相差 1）时：
        if (groupType == 1 && !isWalkCapsule(caps, at)) {
            val totalRides = (0 until caps.length()).count { !isWalkCapsule(caps, it) }
            if (totalRides == 1 || rideNumber(caps, at) + 1 == groupIdx) return true
            val stopName = remind.optString("curStopName").replace(" ", "").trim()
            if (stopName.isNotEmpty() && segmentContainsStop(seg, stopName)) return true
        }
        return false
    }

    private fun segmentContainsStop(seg: JSONObject?, stopName: String): Boolean {
        if (seg == null || stopName.isEmpty()) return false
        fun match(s: String?) = s.orEmpty().replace(" ", "").trim() == stopName
        if (match(seg.optJSONObject("on_station")?.optString("name"))) return true
        if (match(seg.optJSONObject("off_station")?.optString("name"))) return true
        val via = seg.optJSONArray("via_st_list") ?: return false
        return (0 until via.length()).any { match(via.optJSONObject(it)?.optString("name")) }
    }

    private fun pickLineItem(list: JSONArray, key: String, id: String): JSONObject? {
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            if (id.isNotEmpty() && o.optString(key).trim() == id) return o
        }
        return if (list.length() == 1) list.optJSONObject(0) else null
    }

    private fun showFinal(why: String) {
        if (finalShown) return
        val caps = capsules ?: return
        worker.removeCallbacks(finalCardRunnable)
        worker.removeCallbacks(tickRunnable)
        finalShown = true
        val plan = plans.firstOrNull { AmapTransitEntity.fits(it, caps) }
        val entity = AmapTransitEntity.build(
            plan = plan,
            capsules = caps,
            card = card,
            current = caps.length() - 1,
            status = TransitCodes.ARRIVE_FINAL_DESTINATION,
            live = null,
            fallback = null,
            exit = "",
            guide = "",
            id = tripId,
        )
        Xp.log("${TAG}行程结束 ($why)")
        publishEntity(entity.toString(), TransitCodes.ARRIVE_FINAL_DESTINATION)
        scheduleSilence(TransitCodes.ARRIVE_FINAL_DESTINATION)
    }

    private fun scheduleSilence(status: String) {
        worker.removeCallbacks(dismissRunnable)
        val delay = when (status) {
            TransitCodes.ARRIVE_FINAL_DESTINATION -> FINAL_MS
            TransitCodes.ARRIVE_LINE_DESTINATION -> ARRIVAL_SILENCE_MS
            else -> SILENCE_MS
        }
        worker.postDelayed(dismissRunnable, delay)
    }

    private fun dismissAll(why: String) {
        Xp.log("${TAG}已关闭行程岛 ($why)")
        resetState()
        publishEntity(null, "")
    }

    private fun finalPending(): Boolean = finalAt != 0L && !finalShown

    private fun onLastWalk(): Boolean {
        val caps = capsules ?: return false
        return milestones.legAt == caps.length() - 1 && isWalkCapsule(caps, milestones.legAt)
    }

    private fun extractIndex(c: JSONObject): Int? {
        val loc = c.optJSONObject("location")
        if (loc != null && loc.has("index")) return loc.optInt("index")
        val caps = capsules ?: return null
        val line = c.optString("mainText").trim()
        if (!c.optString("title").contains("步行") && line.isNotEmpty()) {
            for (i in 0 until caps.length()) {
                val cap = caps.optJSONObject(i) ?: continue
                if (!AmapTransitEntity.walking(cap) &&
                    AmapTransitEntity.sameLine(cap.optString("text").trim(), line)
                ) return i
            }
        }
        return null
    }

    private fun isWalkCapsule(caps: JSONArray, i: Int): Boolean =
        caps.optJSONObject(i)?.let { AmapTransitEntity.walking(it) } ?: false

    private fun rideNumber(caps: JSONArray, i: Int): Int {
        var count = 0
        for (j in 0 until i) if (!isWalkCapsule(caps, j)) count++
        return count
    }

    private fun isSubwayCapsule(caps: JSONArray, i: Int, plan: JSONObject?): Boolean {
        val cap = caps.optJSONObject(i) ?: return false
        val seg = plan?.optJSONArray("segmentlist")?.optJSONObject(rideNumber(caps, i))
        return when {
            cap.optString("capsuleType").trim() == "2" -> true
            cap.optString("capsuleType").trim() == "1" -> false
            seg != null -> seg.optString("bustype").trim() == "2"
            else -> {
                val text = cap.optString("text").trim()
                text.endsWith("线") || RAIL_HINTS.any { text.contains(it) }
            }
        }
    }

    private fun publishEntity(entity: String?, status: String) {
        val now = SystemClock.uptimeMillis()
        if (entity != null && entity == lastSent && now - lastSentAt < KEEPALIVE_MS) return
        lastSent = entity
        lastSentAt = now
        if (status != lastStatus) {
            Xp.log("${TAG}状态流转: ${lastStatus.ifEmpty { "-" }} -> ${status.ifEmpty { if (entity == null) "end" else "walk" }}")
        }
        lastStatus = status
        val ctx = appContext ?: return
        if (!Xp.config.enabled || Xp.config.engineMode == EngineMode.NOTIFICATION_ONLY) {
            TransitIslandManager.cancel(ctx)
            return
        }
        lastKind = TransitIslandManager.update(ctx, entity)
    }

    // ------------------------------------------------------------------ 调试模拟回放

    private fun simulateLastTrip() {
        val caps = lastCaps ?: run {
            postSampleEntity(TransitSamples.DEMO_METRO_RIDING)
            return
        }
        val plan = plans.firstOrNull { AmapTransitEntity.fits(it, caps) }
        val segs = plan?.optJSONArray("segmentlist")
        val dest = plan?.optJSONObject("epoi")?.optString("name")?.trim().orEmpty().ifEmpty { "目的地" }
        val n = caps.length()
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        var t = 0L
        fun at(delta: Long, block: () -> Unit) {
            t += delta
            steps += t to block
        }
        simulating = true
        milestones.scale = 0.1
        at(0L) {
            dismissAll("sim_reset")
            navigating = true
            tripId = "mukuisland-sim-${System.currentTimeMillis()}"
        }
        var ride = 0
        for (i in 0 until n) {
            val cap = caps.optJSONObject(i) ?: continue
            if (AmapTransitEntity.walking(cap)) {
                val to = (ride until (segs?.length() ?: 0)).firstNotNullOfOrNull { idx ->
                    segs?.optJSONObject(idx)?.optJSONObject("on_station")?.optString("name")?.trim()
                        ?.takeIf { it.isNotEmpty() }
                } ?: dest
                at(2500L) {
                    takePayload(
                        RIDE_BIZ,
                        JSONObject().put(
                            "cardData",
                            JSONObject().put("title", "步行至 $to").put("planData", caps)
                                .put("location", JSONObject().put("index", i).put("remainStations", 1)),
                        ).toString(),
                    )
                }
                continue
            }
            val seg = segs?.optJSONObject(ride)
            val line = cap.optString("text").trim()
            val stops = ArrayList<String>()
            seg?.optJSONObject("on_station")?.optString("name")?.trim()?.let { stops += it }
            val via = seg?.optJSONArray("via_st_list")
            for (k in 0 until (via?.length() ?: 0)) {
                stops += via!!.optJSONObject(k)?.optString("name")?.trim().orEmpty()
            }
            val off = seg?.optJSONObject("off_station")?.optString("name")?.trim().orEmpty()
            val exit = seg?.optJSONObject("outport")?.optString("name")?.trim().orEmpty()
            val hasLater = (i + 1 until n).any { !isWalkCapsule(caps, it) }
            val total = if (stops.isEmpty()) 3 else stops.size
            for (remain in total downTo 1) {
                val stop = stops.getOrElse(total - remain) { "" }
                val items = JSONArray().apply {
                    put(JSONObject().put("text", "${remain}站"))
                    put(JSONObject().put("text", "·"))
                    put(JSONObject().put("text", off))
                    if (exit.isNotEmpty() && !hasLater) put(JSONObject().put("text", "($exit)"))
                    put(JSONObject().put("text", if (hasLater) "换乘" else "出站"))
                }
                at(2200L) {
                    val liveJson = JSONObject().put(
                        "datas",
                        JSONArray().put(
                            JSONObject().put("type", RIDE_TYPE).put(
                                "data",
                                JSONObject()
                                    .put("arriveRemind", JSONObject().put("curStopName", stop).put("remainStopNum", remain))
                                    .put("locationData", JSONObject().put("groupIndex", i)),
                            ),
                        ).toString(),
                    ).toString()
                    val cardJson = JSONObject().put(
                        "cardData",
                        JSONObject()
                            .put("title", "乘坐 $line")
                            .put("titleItems", items)
                            .put("planData", caps)
                            .put("mainText", line)
                            .put("location", JSONObject().put("index", i).put("remainStations", remain)),
                    ).toString()
                    takePayload(LIVE_BIZ, liveJson)
                    takePayload(RIDE_BIZ, cardJson)
                }
            }
            ride++
        }
        at(2500L) {
            takePayload(
                RIDE_BIZ,
                JSONObject().put(
                    "cardData",
                    JSONObject().put("title", "已到达 $dest").put("arrived", true),
                ).toString(),
            )
            onRideChannel(true)
        }
        at(8000L) {
            simulating = false
            milestones.scale = 1.0
        }
        steps.forEach { (delay, block) -> worker.postDelayed(block, delay) }
    }

    fun describe(): String = buildString {
        append("config: enabled=").append(Xp.config.enabled)
        append(" landmark=").append(Xp.config.landmarkEnabled)
        append(" nfc=").append(Xp.config.nfcAutoDismiss)
        append("\ntransit: nav=").append(navigating)
        append(" leg=").append(milestones.legAt)
        append(" status=").append(lastStatus.ifEmpty { "-" })
        append(" kind=").append(lastKind.ifEmpty { "-" })
        append(" plans=").append(plans.size)
        append("\n").append(TransitIslandManager.describe())
        append("\n").append(AmapOppoBridge.describe())
    }

    object Ledger {
        private const val MAX_KINDS = 12
        private const val MAX_EVENTS = 60
        private val startAt = SystemClock.uptimeMillis()
        private val kinds = LinkedHashMap<String, String>()
        private val events = ArrayList<String>()

        fun record(name: String, biz: Int?, text: String?) {
            val sec = (SystemClock.uptimeMillis() - startAt) / 1000.0
            val key = "$biz:$name:${shapeTag(text)}"
            synchronized(this) {
                if (text != null && text.length > 2) {
                    kinds.remove(key)
                    kinds[key] = String.format("%.1fs (%dB) %s", sec, text.length, text.take(2400))
                    while (kinds.size > MAX_KINDS) kinds.remove(kinds.keys.first())
                }
                events += String.format("%.1fs %s %dB", sec, key, text?.length ?: 0)
                while (events.size > MAX_EVENTS) events.removeAt(0)
            }
        }

        private fun shapeTag(text: String?): String {
            if (text.isNullOrEmpty() || (!text.contains("datas") && !text.contains("cardData"))) return "raw"
            return runCatching {
                val o = JSONObject(text)
                val d = o.opt("datas")
                val datas = when {
                    d is JSONArray -> d
                    d is String -> runCatching { JSONArray(d) }.getOrNull()
                    else -> null
                }
                if (datas != null) {
                    "datas:" + (0 until datas.length()).joinToString(",") {
                        datas.optJSONObject(it)?.optInt("type", -1)?.toString() ?: "?"
                    }
                } else {
                    "card"
                }
            }.getOrDefault("?")
        }

        fun dump(): String = synchronized(this) {
            if (kinds.isEmpty()) "暂未捕获高德载荷" else kinds.entries.joinToString("\n") { "[${it.key}] ${it.value}" }
        }

        fun eventsDump(): String = synchronized(this) {
            if (events.isEmpty()) "暂未捕获高德事件" else events.joinToString("\n")
        }
    }
}
