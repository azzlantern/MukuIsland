package com.mukutobi233.island.amap

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 纯 Kotlin 实现的 ColorOS 17 公交地铁卡片模型（对应 SceneService 各个 Parser）。
 * 输出统一 [Card] 模型供胶囊、HyperOS 4 自定义卡片与 App 内预览界面共用。
 */
internal object AmapTransitCard {

    data class Station(
        val name: String = "",
        val lat: Double = Double.NaN,
        val lng: Double = Double.NaN,
        val transfer: Boolean = false,
    ) {
        val located: Boolean
            get() = TransitCodes.isValidCoord(lat, lng)
    }

    data class Port(
        val name: String = "",
        val shield: String = "",
        val lat: Double = Double.NaN,
        val lng: Double = Double.NaN,
    ) {
        val located: Boolean
            get() = TransitCodes.isValidCoord(lat, lng)
    }

    data class Realtime(
        val mainTitle: String = "",
        val orderTip: String = "",
        val lineName: String = "",
        val lineDirection: String = "",
    )

    data class Leg(
        val type: String = "",
        val lineName: String = "",
        val lineDirection: String = "",
        val lineBg: String = "",
        val lineText: String = "",
        val remain: Int? = null,
        val current: Boolean = false,
        val onName: String = "",
        val onLat: Double = Double.NaN,
        val onLng: Double = Double.NaN,
        val startTime: String = "",
        val endTime: String = "",
        val intervalDesc: String = "",
        val realtime: List<Realtime> = emptyList(),
        val offName: String = "",
        val offLat: Double = Double.NaN,
        val offLng: Double = Double.NaN,
        val offTransfer: Boolean? = null,
        val ports: List<Port> = emptyList(),
        val via: List<Station> = emptyList(),
        val walkLength: String = "",
        val walkDuration: String = "",
    ) {
        val rides: Boolean
            get() = TransitCodes.isBusOrSubway(type)

        companion object {
            fun fromJson(o: JSONObject): Leg {
                val on = o.optJSONObject("on_station")
                val onCoord = coordOf(on?.optJSONObject("coord"))
                val rtList = ArrayList<Realtime>()
                val rtArray = on?.optJSONObject("waitInfo")?.optJSONArray("realTime")
                for (i in 0 until (rtArray?.length() ?: 0)) {
                    val r = rtArray?.optJSONObject(i) ?: continue
                    rtList += Realtime(
                        mainTitle = r.optString("mainTitle"),
                        orderTip = r.optString("orderTiptext"),
                        lineName = r.optString("lineName"),
                        lineDirection = r.optString("lineDirection"),
                    )
                }

                val off = o.optJSONObject("off_station")
                val offCoord = coordOf(off?.optJSONObject("coord"))
                val portList = ArrayList<Port>()
                val portsArray = off?.optJSONArray("port_list")
                for (i in 0 until (portsArray?.length() ?: 0)) {
                    val p = portsArray?.optJSONObject(i) ?: continue
                    val pc = coordOf(p.optJSONObject("coord"))
                    portList += Port(
                        name = p.optString("name"),
                        shield = p.optString("shield"),
                        lat = pc.first,
                        lng = pc.second,
                    )
                }

                val viaList = ArrayList<Station>()
                val viaArray = o.optJSONArray("via_st_list")
                for (i in 0 until (viaArray?.length() ?: 0)) {
                    val v = viaArray?.optJSONObject(i) ?: continue
                    val vc = coordOf(v.optJSONObject("coord"))
                    viaList += Station(
                        name = v.optString("name"),
                        lat = vc.first,
                        lng = vc.second,
                        transfer = v.optBoolean("isTransferStation", false),
                    )
                }

                return Leg(
                    type = o.optString("transportType").trim(),
                    lineName = o.optString("lineName"),
                    lineDirection = o.optString("lineDirection"),
                    lineBg = o.optString("lineBgColor"),
                    lineText = o.optString("lineTextColor"),
                    remain = if (o.has("remainStations") && !o.isNull("remainStations")) {
                        o.optInt("remainStations")
                    } else null,
                    current = o.optBoolean("isCurrent", false),
                    onName = on?.optString("stationName").orEmpty(),
                    onLat = onCoord.first,
                    onLng = onCoord.second,
                    startTime = on?.optString("start_time").orEmpty(),
                    endTime = on?.optString("end_time").orEmpty(),
                    intervalDesc = o.optString("intervalDesc"),
                    realtime = rtList,
                    offName = off?.optString("stationName").orEmpty(),
                    offLat = offCoord.first,
                    offLng = offCoord.second,
                    offTransfer = if (off != null && off.has("isTransferStation")) {
                        off.optBoolean("isTransferStation")
                    } else null,
                    ports = portList,
                    via = viaList,
                    walkLength = o.optString("walkingOrRideLength"),
                    walkDuration = o.optString("walkingOrRideDuration"),
                )
            }

            private fun coordOf(c: JSONObject?): Pair<Double, Double> =
                if (c == null) Double.NaN to Double.NaN
                else c.optDouble("lat", Double.NaN) to c.optDouble("lng", Double.NaN)
        }
    }

    data class WalkNavi(
        val firstDesc: String = "",
        val secondDesc: String = "",
        val remainLength: Int? = null,
        val routeTotal: Int? = null,
        val routeRemain: Int? = null,
        val routeRemainTime: Int? = null,
        val gpsSignalStatus: Int? = null,
        val bike: Boolean = false,
    ) {
        companion object {
            fun fromJson(o: JSONObject): WalkNavi = WalkNavi(
                firstDesc = o.optString("first_desc"),
                secondDesc = o.optString("second_desc"),
                remainLength = parseIntOpt(o, "remain_length"),
                routeTotal = parseIntOpt(o, "route_total_dist"),
                routeRemain = parseIntOpt(o, "route_remain_dist"),
                routeRemainTime = parseIntOpt(o, "route_remain_time"),
                gpsSignalStatus = parseIntOpt(o, "gpsSignalStatus"),
                bike = o.optInt("route_type", 0) == 1,
            )

            private fun parseIntOpt(o: JSONObject, key: String): Int? =
                if (!o.has(key) || o.isNull(key)) null else parseNumber(o.optString(key))
        }
    }

    data class Trip(
        val status: String = "",
        val entityId: String = "",
        val cityCode: String = "",
        val originStation: String = "",
        val destStation: String = "",
        val destLat: Double = Double.NaN,
        val destLng: Double = Double.NaN,
        val exitName: String = "",
        val guideInfo: String = "",
        val deepLink: String = "",
        val offRoute: Boolean = false,
        val gpsSignalStatus: Int? = null,
        val totalDistance: String = "",
        val totalDuration: Double = 0.0,
        val remainMinutes: Int = 0,
        val arrivalClock: String = "",
        val endFootLength: String = "",
        val legPercent: Double = -1.0,
        val navi: List<Leg> = emptyList(),
        val current: Leg? = null,
        val walkNavi: WalkNavi? = null,
    ) {
        fun currentIndex(): Int = if (current == null) -1 else navi.indexOf(current)

        companion object {
            fun parse(o: JSONObject): Trip {
                val legs = ArrayList<Leg>()
                var currentLeg: Leg? = null
                val naviArray = o.optJSONArray("naviInfo")
                for (i in 0 until (naviArray?.length() ?: 0)) {
                    val item = naviArray?.optJSONObject(i) ?: continue
                    val leg = Leg.fromJson(item)
                    if (!TransitCodes.isKnownTransport(leg.type)) continue
                    legs += leg
                    if (currentLeg == null && leg.current) currentLeg = leg
                }
                return Trip(
                    status = o.optString("status").trim(),
                    entityId = o.optString("entityId"),
                    cityCode = o.optString("destCitycode").trim(),
                    originStation = o.optString("originStation"),
                    destStation = o.optString("destStation"),
                    destLat = o.optDouble("destLatitude", Double.NaN),
                    destLng = o.optDouble("destLongitude", Double.NaN),
                    exitName = o.optString("exitName"),
                    guideInfo = o.optString("guideInfo"),
                    deepLink = o.optString("deepLink"),
                    offRoute = o.optBoolean("offRoute", false),
                    gpsSignalStatus = if (o.has("gpsSignalStatus")) o.optInt("gpsSignalStatus") else null,
                    totalDistance = o.optString("totalDistance"),
                    totalDuration = o.optDouble("totalDuration", 0.0),
                    remainMinutes = o.optInt("remainMinutes", 0),
                    arrivalClock = o.optString("arrivalClock").trim(),
                    endFootLength = o.optString("endFootLength"),
                    legPercent = o.optDouble("legPercent", -1.0),
                    navi = legs,
                    current = currentLeg,
                    walkNavi = o.optJSONObject("walkNavi")?.let { WalkNavi.fromJson(it) },
                )
            }
        }
    }

    data class Node(
        val name: String,
        val color: Int,
        val transfer: Boolean,
        var badge: String = "",
        var badgeColor: Int = 0,
    )

    data class WaitLine(
        val name: String = "",
        val direction: String = "",
        val color: Int = TransitCodes.DEFAULT_COLOR_INT,
        val realtime1: String = "",
        val realtime2: String = "",
    )

    data class Card(
        var kind: String = "",
        var status: String = "",
        var type: String = "",
        var leftIcon: Boolean = false,
        var leftWhite: String = "",
        var leftLine: String = "",
        var leftLineColor: Int = TransitCodes.DEFAULT_COLOR_INT,
        var rightWhite: String = "",
        var rightGray: String = "",
        var rightLine: String = "",
        var rightLineColor: Int = TransitCodes.DEFAULT_COLOR_INT,
        var primary: String = "",
        var secondary: String = "",
        var secondaryLine: String = "",
        var secondaryLineColor: Int = TransitCodes.DEFAULT_COLOR_INT,
        var lockTitle: String = "",
        var lockSubtitle: String = "",
        var stations: List<Node>? = null,
        var atStation: Boolean = false,
        var twoStation: Boolean = false,
        var waiting: List<WaitLine>? = null,
        var line: String = "",
        var direction: String = "",
        var lineBg: Int = TransitCodes.DEFAULT_COLOR_INT,
        var lineText: Int = TransitCodes.WHITE_INT,
        var landmarkStation: String = "",
        var arrivalArt: Boolean = false,
        var button: String = "",
        var weakSignal: Boolean = false,
        var progress: Int = -1,
        var progressFrom: String = "",
        var progressTo: String = "",
        var remainStops: Int = -1,
        var etaTimeText: String = "",
        var arrivalClockText: String = "",
        var waitBusRatio: Float = -1f,
    ) {
        val isSubway: Boolean
            get() = TransitCodes.isSubway(type)

        companion object {
            const val KIND_WAITING = "waiting"
            const val KIND_RIDING = "riding"
            const val KIND_TRANSFER = "transfer"
            const val KIND_ARRIVAL = "arrival"
            const val KIND_FINAL = "final"
            const val KIND_OFF_ROUTE = "off_route"
            const val KIND_WALK = "walk"
            const val KIND_WALK_NAVI = "walk_navi"
        }
    }

    private const val NAVI_END = "导航结束"
    private val MINUTES_PATTERN = Regex("(\\d+)\\s*分钟")

    fun of(trip: Trip?, nowMs: Long = System.currentTimeMillis()): Card? {
        if (trip == null) return null
        val cur = trip.current
        val card = when {
            isOffRoute(trip) -> buildOffRouteCard()
            trip.status == TransitCodes.ARRIVE_FINAL_DESTINATION -> buildFinalCard(trip)
            trip.status == TransitCodes.END_NAVI_IN_APP -> return null
            cur != null && TransitCodes.isWalkOrBike(cur.type) ->
                trip.walkNavi?.let { buildWalkNaviCard(trip, it) } ?: buildWalkCard(trip)
            cur != null && cur.type == TransitCodes.TAXI -> return null
            else -> buildBusOrSubwayCard(trip)
        } ?: return null

        if (cur != null) {
            card.type = cur.type.trim()
            if (cur.rides) {
                card.line = cur.lineName.trim()
                card.direction = formatDirection(cur.lineDirection)
                card.lineBg = TransitCodes.parseColor(cur.lineBg)
                card.lineText = TransitCodes.parseColor(cur.lineText, TransitCodes.WHITE_INT)
                card.remainStops = cur.remain ?: -1
                applyEtaEstimates(trip, cur, card, nowMs)
            }
        }
        return card
    }

    private fun applyEtaEstimates(trip: Trip, cur: Leg, card: Card, nowMs: Long) {
        val remainMin = resolveRemainMinutes(trip, cur)
        val clock = trip.arrivalClock.trim().ifEmpty {
            if (remainMin > 0) formatClockOf(nowMs + remainMin * 60_000L) else ""
        }
        card.arrivalClockText = clock
        card.etaTimeText = when {
            remainMin >= 60 -> {
                val h = remainMin / 60
                val m = remainMin % 60
                if (m > 0) "约${h}小时${m}分" else "约${h}小时"
            }
            remainMin > 0 -> "约${remainMin}分"
            else -> ""
        }
        if (card.kind == Card.KIND_RIDING && clock.isNotEmpty() && !card.secondary.contains("到达")) {
            card.secondary = listOf(card.secondary.trim(), "${clock}到达")
                .filter { it.isNotEmpty() }.joinToString(" · ")
        } else if (card.kind == Card.KIND_WAITING && clock.isNotEmpty()) {
            val firstWait = card.waiting?.firstOrNull()
            if (firstWait != null && !firstWait.realtime2.contains("到达")) {
                val updated = listOf(firstWait.realtime2.trim(), "${clock}到达")
                    .filter { it.isNotEmpty() }.joinToString(" · ")
                card.waiting = listOf(firstWait.copy(realtime2 = updated)) + card.waiting!!.drop(1)
            }
        }
    }

    private fun resolveRemainMinutes(trip: Trip, cur: Leg): Int {
        if (trip.remainMinutes > 0) return trip.remainMinutes
        val totalMin = (trip.totalDuration / 60.0).roundToInt()
        if (totalMin <= 0) return 0
        if (trip.legPercent in 0.0..0.99 && trip.navi.count { it.rides } <= 1) {
            return (totalMin * (1.0 - trip.legPercent)).roundToInt().coerceAtLeast(1)
        }
        val rem = cur.remain ?: return 0
        if (rem <= 0) return 0
        val legTotalStops = (cur.via.size + 1).coerceAtLeast(rem)
        val laterRides = trip.navi.drop((trip.currentIndex() + 1).coerceAtLeast(0)).count { it.rides }
        val legShare = if (laterRides == 0) 1.0 else 1.0 / (laterRides + 1)
        return (totalMin * legShare * (rem.toDouble() / legTotalStops)).roundToInt().coerceAtLeast(1)
    }

    private fun formatClockOf(timeMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMs))

    fun isOffRoute(trip: Trip): Boolean =
        trip.status != TransitCodes.ARRIVE_FINAL_DESTINATION &&
            (trip.offRoute || trip.status == TransitCodes.NOT_ON_WAY)

    private fun buildBusOrSubwayCard(t: Trip): Card? {
        val status = t.status.trim()
        if (status.isEmpty()) return null
        val navi = t.navi
        val cur = t.current
        val type = cur?.type?.trim().orEmpty()
        val eff = effectiveStatus(status, navi, cur)
        val overview = buildOverviewNodes(navi, cur, eff)
        val station = milestoneStation(t, cur, eff)
        val guide = milestoneGuide(t, navi, cur, eff)

        val busNearDest = !TransitCodes.isSubway(type) && eff == TransitCodes.NEXT_DESTINATION
        val card = when (eff) {
            TransitCodes.ARRIVE_ORIGIN_NEARBY,
            TransitCodes.WAITING -> buildWaitingCard(cur, type, buildWaitingLines(cur))
            TransitCodes.NEXT_STATION,
            TransitCodes.NEXT_DESTINATION -> buildMovingCard(
                word = if (busNearDest) "准备下车" else "下一站",
                station = station,
                guide = guide,
                overview = overview,
                overviewStatus = TransitCodes.NEXT_STATION,
                t = t,
            )
            TransitCodes.ARRIVE_COMMON_STATION -> buildMovingCard("当前站", station, guide, overview, TransitCodes.ARRIVE_COMMON_STATION, t)
            TransitCodes.ARRIVE_TRANSFER_STATION -> buildTransferCard(navi, cur, guide, type, overview, t)
            TransitCodes.ARRIVE_LINE_DESTINATION -> buildArrivalCard(t, cur, type, overview)
            else -> null
        } ?: return null

        card.status = eff
        if (eff == TransitCodes.NEXT_STATION ||
            eff == TransitCodes.NEXT_DESTINATION ||
            eff == TransitCodes.ARRIVE_COMMON_STATION
        ) {
            card.weakSignal = t.gpsSignalStatus == 0
            card.landmarkStation = station.trim()
        }
        return card
    }

    private fun buildWaitingCard(cur: Leg?, type: String, wait: List<WaitLine>): Card? {
        if (wait.isEmpty()) return null
        val line = wait.first()
        val dir = formatDirection(waitingDirection(cur, type))
        val station = cur?.onName?.trim().orEmpty()
        val rightW = waitingRightWhite(cur, type)
        val leftHint = if (hasWaitingMinutes(cur, type)) dir.ifBlank { station } else ""
        val compacted = compactWaitingList(wait)
        val busWait = if (TransitCodes.isBus(type)) {
            buildBusWaitingTrack(cur, compacted.firstOrNull(), line.color, station)
        } else null
        return Card(
            kind = Card.KIND_WAITING,
            leftIcon = false,
            leftWhite = if (leftHint == rightW) "" else leftHint,
            leftLine = shortLineChip(line.name, type),
            leftLineColor = line.color,
            rightWhite = rightW,
            rightGray = waitingRightGray(cur, type),
            primary = station,
            lockTitle = station,
            lockSubtitle = joinLineDir(line.name, line.direction),
            waiting = compacted,
            stations = busWait?.first,
            waitBusRatio = busWait?.second ?: -1f,
        )
    }

    private fun buildBusWaitingTrack(
        cur: Leg?,
        wait: WaitLine?,
        lineColor: Int,
        boardStation: String,
    ): Pair<List<Node>, Float>? {
        if (cur == null || boardStation.isBlank() || wait == null) return null
        val r1 = wait.realtime1
        if (r1.contains("不在运营") || r1.contains("已过末班")) return null
        val stopGray = waitingRightGray(cur, cur.type)
        val stopsCount = Regex("(\\d+)\\s*站").find(stopGray)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val min = parseMinutes(r1)
        if (stopsCount == null && min == null && !r1.contains("进站")) return null

        val ratio = when {
            r1.contains("即将进站") || r1.contains("进站中") || stopGray == "进站" -> 0.82f
            stopsCount != null && stopsCount <= 1 -> 0.78f
            stopsCount == 2 -> 0.60f
            stopsCount in 3..4 -> 0.42f
            stopsCount != null -> 0.25f
            min != null && min <= 2 -> 0.76f
            min != null && min <= 5 -> 0.52f
            else -> 0.30f
        }
        val leftLabel = when {
            r1.contains("即将进站") || stopGray == "进站" -> "即将进站"
            stopsCount != null -> "来车·距${stopsCount}站"
            else -> "来车·约${min}分"
        }
        val nodes = listOf(
            Node(leftLabel, lineColor, transfer = false),
            Node(boardStation, lineColor, transfer = false),
        )
        return nodes to ratio
    }

    private fun compactWaitingList(wait: List<WaitLine>): List<WaitLine> = when {
        wait.size <= 1 -> wait.ifEmpty { listOf(WaitLine()) }
        else -> {
            val alt = wait.drop(1).take(2)
                .mapNotNull { w ->
                    val info = w.realtime1.ifBlank { w.direction }
                    listOf(w.name.trim(), info.trim()).filter { it.isNotEmpty() }.joinToString(" ").takeIf { it.isNotEmpty() }
                }
                .joinToString(" · ")
            val first = wait[0]
            val mergedSecond = listOfNotNull(
                first.realtime2.trim().takeIf { it.isNotEmpty() },
                alt.takeIf { it.isNotEmpty() }?.let { "备选 $it" },
            ).joinToString(" | ")
            listOf(first.copy(realtime2 = mergedSecond)) + wait.drop(1).take(2).map { it.copy(realtime2 = "") }
        }
    }

    private fun buildMovingCard(
        word: String,
        station: String,
        guide: String,
        overview: List<Node>,
        overviewStatus: String,
        t: Trip,
    ): Card = Card(
        kind = Card.KIND_RIDING,
        leftIcon = true,
        leftWhite = word,
        rightWhite = station,
        primary = "$word $station",
        secondary = guide,
        lockTitle = "$word $station",
        lockSubtitle = guide,
    ).also {
        applyOverview(it, overview, overviewStatus, nextTransitLeg(t))
    }

    private fun buildTransferCard(
        navi: List<Leg>,
        cur: Leg?,
        guide: String,
        type: String,
        overview: List<Node>,
        t: Trip,
    ): Card {
        val next = findNextTransit(navi, cur)
        val lineName = next?.lineName.orEmpty()
        val direction = next?.lineDirection.orEmpty()
        val bgRaw = next?.lineBg?.takeIf { it.isNotEmpty() } ?: cur?.lineBg
        val color = TransitCodes.parseColor(bgRaw)
        val named = formatLineAndDir(lineName, direction)
        val nextType = next?.type ?: type
        return Card(
            kind = Card.KIND_TRANSFER,
            leftIcon = true,
            leftWhite = "换乘",
            leftLineColor = color,
            rightLine = shortLineChip(lineName, nextType),
            rightLineColor = color,
            rightWhite = if (direction.isBlank()) "" else formatDirection(direction),
            primary = "准备换乘",
            secondaryLine = named,
            secondaryLineColor = color,
            secondary = "",
            lockTitle = "准备换乘",
            lockSubtitle = named.ifBlank { guide }.ifBlank { "准备换乘" },
        ).also {
            applyOverview(it, overview, TransitCodes.ARRIVE_TRANSFER_STATION, nextTransitLeg(t))
        }
    }

    private fun buildArrivalCard(
        t: Trip,
        cur: Leg?,
        type: String,
        overview: List<Node>,
    ): Card {
        val stop = targetStop(t, cur)
        val lineColor = if (overview.isEmpty()) {
            TransitCodes.parseColor(cur?.lineBg)
        } else {
            overview[0].color
        }
        val exit = t.exitName.trim()
        val showExitChip = TransitCodes.isSubway(type) && exit.isNotEmpty()
        val busPostWalk = if (!TransitCodes.isSubway(type)) postRideWalkHint(t, cur) else ""
        return Card(
            kind = Card.KIND_ARRIVAL,
            rightWhite = stop,
            primary = stop,
            leftIcon = !showExitChip,
            leftWhite = if (showExitChip) "" else "到站",
            leftLine = if (showExitChip) exit else "",
            leftLineColor = lineColor,
            secondary = when {
                showExitChip -> ""
                busPostWalk.isNotEmpty() -> busPostWalk
                else -> "已到站"
            },
            secondaryLine = if (showExitChip) exit else "",
            secondaryLineColor = lineColor,
            lockTitle = stop,
            lockSubtitle = when {
                showExitChip -> "${exit}出站"
                busPostWalk.isNotEmpty() -> busPostWalk
                else -> "已到站"
            },
            arrivalArt = true,
        )
    }

    private fun buildFinalCard(t: Trip): Card {
        val dest = t.destStation.trim().ifEmpty { "目的地" }
        val durationText = if (t.totalDuration > 0) "全程${formatDuration(t.totalDuration.toInt())}" else "本次行程结束"
        return Card(
            kind = Card.KIND_FINAL,
            status = TransitCodes.ARRIVE_FINAL_DESTINATION,
            leftIcon = true,
            rightWhite = "已到达",
            primary = "已到达 $dest",
            secondary = durationText,
            lockTitle = "已到达 $dest",
            lockSubtitle = durationText,
        )
    }

    private fun buildOffRouteCard(): Card = Card(
        kind = Card.KIND_OFF_ROUTE,
        status = TransitCodes.NOT_ON_WAY,
        leftIcon = true,
        rightWhite = "行程偏航",
        primary = "你已偏离当前方案",
        secondary = "查看方案详情",
        lockTitle = "行程偏航",
        lockSubtitle = "你已偏离当前方案",
    )

    private fun buildWalkCard(t: Trip): Card? {
        val i = t.currentIndex()
        if (i < 0) return null
        val cur = t.navi[i]
        val bike = cur.type.trim() == TransitCodes.BIKE
        val mode = if (bike) "骑行" else "步行"
        val from = walkFrom(t, i)
        val to = walkTo(t, i)
        val summary = walkSummary(mode, parseNumber(cur.walkLength), parseNumber(cur.walkDuration))
        val busHint = nextBusArrivalHint(t, i)
        return Card(
            kind = Card.KIND_WALK,
            leftIcon = true,
            leftWhite = "${mode}至",
            rightWhite = to,
            primary = from,
            secondary = to,
            secondaryLine = busHint,
            lockTitle = if (to.isBlank()) "${mode}导航" else "${mode}至$to",
            lockSubtitle = listOf(summary, busHint).filter { it.isNotEmpty() }.joinToString(" · "),
            progress = if (to.isNotBlank()) 12 else -1,
            progressFrom = from.ifEmpty { "当前位置" },
            progressTo = to.ifEmpty { "目的地" },
            button = "${mode}导航",
        )
    }

    private fun buildWalkNaviCard(t: Trip, w: WalkNavi): Card {
        val mode = if (w.bike) "骑行" else "步行"
        var left = formatDistance(w.remainLength).ifEmpty { "导航中" }
        val first = w.firstDesc.trim()
        val second = w.secondDesc.trim()
        var primary: String
        var secondary: String
        if (second.isEmpty()) {
            val splitAt = first.indexOf('#')
            primary = if (splitAt < 0) first else first.substring(0, splitAt)
            secondary = if (splitAt < 0) "" else first.substring(splitAt + 1)
        } else {
            primary = first
            secondary = if (first == NAVI_END) "已到达终点" else second
        }

        val weakSignal = w.gpsSignalStatus == 0
        var leftWhite = if (weakSignal) "" else "${mode}至"
        if (weakSignal) {
            val to = walkTo(t, t.currentIndex())
            secondary = "卫星信号弱，请${mode}到开阔地带"
            if (to.isNotBlank()) {
                primary = "${mode}至$to"
                leftWhite = "${mode}至"
                left = to
            }
        }

        val busHint = if (!weakSignal && first != NAVI_END) nextBusArrivalHint(t, t.currentIndex()) else ""
        val targetDest = walkTo(t, t.currentIndex())
        return Card(
            kind = Card.KIND_WALK_NAVI,
            leftIcon = true,
            leftWhite = leftWhite,
            weakSignal = weakSignal,
            rightWhite = left,
            primary = primary,
            secondary = secondary,
            secondaryLine = busHint,
            lockTitle = primary,
            lockSubtitle = listOf(secondary.ifBlank { left }, busHint).filter { it.isNotEmpty() }.joinToString(" · "),
            progress = walkPercent(w, first),
            progressFrom = walkLeftLabel(w),
            progressTo = targetDest.ifEmpty { "目的地" },
        )
    }

    // ------------------------------------------------------------------ 节点概览与进度推导

    private fun applyOverview(card: Card, items: List<Node>, status: String, nextStage: Leg?) {
        val transfer = status == TransitCodes.ARRIVE_TRANSFER_STATION
        val size = items.size
        var badgeAt = -1
        for (i in size - 1 downTo 0) {
            if (items[i].transfer) {
                badgeAt = i
                break
            }
        }
        if (badgeAt >= 0 && nextStage != null) {
            val code = shortLineCode(nextStage.lineName, nextStage.type).removePrefix("地铁").trim()
            if (code.isNotEmpty()) {
                items[badgeAt].badge = code
                items[badgeAt].badgeColor = TransitCodes.parseColor(nextStage.lineBg)
            }
        }
        card.stations = items
        card.atStation = status != TransitCodes.NEXT_STATION
        card.twoStation = !transfer && size == 2
    }

    private fun nextTransitLeg(t: Trip): Leg? {
        val i = t.currentIndex() + 1
        return if (i <= 0 || i >= t.navi.size) null else t.navi[i]
    }

    fun shortLineCode(lineName: String?, mode: String?): String {
        val s = lineName.orEmpty().trim()
        if (s.isEmpty()) return ""
        return when {
            TransitCodes.isSubway(mode) -> s.substringBefore("号线").substringBefore("线")
            TransitCodes.isBus(mode) -> s.substringBefore("路")
            else -> s
        }
    }

    /** 展开卡顶部芯片文案：去除冗余的「地铁」前缀，保留如 `2号线` / `7号线内环` / `56路`。 */
    fun compactHeaderChip(lineName: String?, mode: String?): String {
        val s = lineName.orEmpty().trim()
        if (s.isEmpty()) return ""
        return if (TransitCodes.isSubway(mode)) s.removePrefix("地铁").trim().ifEmpty { s } else s
    }

    private fun shortLineChip(lineName: String?, type: String?): String {
        val s = lineName.orEmpty().trim()
        return if (TransitCodes.isSubway(type)) {
            s.substringBefore("号线").substringBefore("线")
        } else {
            s.substringBefore("路")
        }
    }

    private fun buildOverviewNodes(navi: List<Leg>, cur: Leg?, status: String): List<Node> {
        if (cur == null) return emptyList()
        val transferNames = findTransferNames(navi, status, cur)
        if (status == TransitCodes.ARRIVE_TRANSFER_STATION) {
            return buildTransferOverview(cur, findNextTransit(navi, cur))
        }
        val list = when (status) {
            TransitCodes.NEXT_STATION -> buildNextOverview(navi, cur, transferNames)
            TransitCodes.ARRIVE_COMMON_STATION -> buildCurrentOverview(cur, transferNames)
            TransitCodes.NEXT_DESTINATION -> buildNextDestOverview(navi, cur, transferNames)
            else -> {
                val color = TransitCodes.parseColor(cur.lineBg)
                cur.via.take(3).map { Node(it.name, color, false) }.toMutableList()
            }
        }
        // 公交与地铁互换时不以轨道内同站换乘徽章呈现
        if (isCrossModeTransfer(status, navi, cur) && list.isNotEmpty()) {
            val last = list.size - 1
            if (list[last].transfer) list[last] = Node(list[last].name, list[last].color, false)
        }
        return list
    }

    private fun buildNextOverview(navi: List<Leg>, cur: Leg, transferNames: Set<String>): MutableList<Node> {
        val next = findNextTransit(navi, cur)
        if (isOneStopToTransfer(cur, next)) return buildTransferOverview(cur, next)
        val remain = cur.remain ?: 0
        val focusOffset = if (!hasMoreRemainThanVia(remain, cur.via.size)) 1 else 0
        val three = threeNode(cur.via, remain, cur.onName, cur.offName, focusOffset)
        val color = TransitCodes.parseColor(cur.lineBg)
        return three.map { Node(it.name, color, it.name.trim() in transferNames) }.toMutableList()
    }

    private fun buildCurrentOverview(cur: Leg, transferNames: Set<String>): MutableList<Node> {
        val remain = cur.remain ?: 0
        val three = threeNode(cur.via, remain, cur.onName, cur.offName, 0)
        val color = TransitCodes.parseColor(cur.lineBg)
        return three.map { Node(it.name, color, it.name.trim() in transferNames) }.toMutableList()
    }

    private fun buildNextDestOverview(navi: List<Leg>, cur: Leg, transferNames: Set<String>): MutableList<Node> {
        val next = findNextTransit(navi, cur)
        if (isOneStopToTransfer(cur, next)) return buildTransferOverview(cur, next)
        val two = twoNode(cur.via, cur.remain ?: 0, cur.onName, cur.offName)
        val color = TransitCodes.parseColor(cur.lineBg)
        val seen = LinkedHashSet<String>()
        val out = ArrayList<Node>()
        for (s in two) {
            val name = s.name
            if (name.isBlank() || !seen.add(name)) continue
            out += Node(name, color, name.trim() in transferNames)
        }
        return out
    }

    private fun buildTransferOverview(cur: Leg, next: Leg?): MutableList<Node> {
        val colorCur = TransitCodes.parseColor(cur.lineBg)
        val colorNext = TransitCodes.parseColor(next?.lineBg)
        val stop = cur.offName.trim()
        val prev = if (cur.via.isEmpty()) {
            Station(cur.onName.trim())
        } else {
            val last = cur.via.last()
            if (cur.via.size >= 2 && last.name.trim() == stop) cur.via[cur.via.size - 2] else last
        }
        val after = when {
            next == null -> Station()
            next.onName.isBlank() -> next.via.firstOrNull() ?: Station(next.offName.trim())
            next.onName.trim() != stop -> Station(next.onName.trim())
            next.via.isEmpty() -> Station(next.offName.trim().ifBlank { next.onName.trim() })
            else -> next.via.first()
        }
        val out = ArrayList<Node>(3)
        if (prev.name.isNotBlank() && prev.name != stop) out += Node(prev.name, colorCur, false)
        out += Node(stop, colorCur, true)
        if (after.name.isNotBlank()) out += Node(after.name, colorNext, false)
        return out
    }

    private fun threeNode(
        via: List<Station>,
        remain: Int,
        boarding: String,
        off: String,
        focus: Int,
    ): Array<Station> {
        if (via.isEmpty()) {
            val on = boarding.trim()
            val end = off.trim().ifEmpty { on }
            return arrayOf(Station(on), Station(end), Station(end))
        }
        val last = via.size - 1
        val idx = (viaIndex(via.size, remain) + focus).coerceIn(0, last)
        val prev = if (idx == 0) Station(boarding.trim()) else via[idx - 1]
        val next = if (idx < last) via[idx + 1] else Station(off.trim())
        return arrayOf(prev, via[idx], next)
    }

    private fun twoNode(via: List<Station>, remain: Int, boarding: String, off: String): Array<Station> {
        if (via.isEmpty()) return arrayOf(Station(boarding.trim()), Station(off.trim()))
        val idx = viaIndex(via.size, remain)
        val next = if (idx < via.size - 1) via[idx + 1] else Station(off.trim())
        return arrayOf(via[idx], next)
    }

    private fun viaIndex(viaSize: Int, remain: Int): Int =
        (viaSize - remain).coerceIn(0, (viaSize - 1).coerceAtLeast(0))

    private fun findTransferNames(navi: List<Leg>, status: String, cur: Leg): Set<String> {
        val out = LinkedHashSet<String>()
        if (status == TransitCodes.ARRIVE_TRANSFER_STATION) {
            cur.offName.trim().takeIf { it.isNotEmpty() }?.let { out += it }
            return out
        }
        for (i in navi.indices) {
            val l = navi[i]
            val off = l.offName.trim()
            if (TransitCodes.isTransit(l.type) && findTransitAfter(navi, i) != null && off.isNotEmpty()) {
                out += off
            }
        }
        return out
    }

    private fun isCrossModeTransfer(status: String, navi: List<Leg>, cur: Leg): Boolean {
        if (status !in setOf(
                TransitCodes.NEXT_STATION,
                TransitCodes.NEXT_DESTINATION,
                TransitCodes.ARRIVE_COMMON_STATION,
            )
        ) return false
        val next = findNextTransit(navi, cur) ?: return false
        return (TransitCodes.isBus(cur.type) && TransitCodes.isSubway(next.type)) ||
            (TransitCodes.isSubway(cur.type) && TransitCodes.isBus(next.type))
    }

    private fun effectiveStatus(raw: String, navi: List<Leg>, cur: Leg?): String =
        if (raw == TransitCodes.NEXT_DESTINATION && cur != null && isOneStopToTransfer(cur, findNextTransit(navi, cur))) {
            TransitCodes.NEXT_STATION
        } else {
            raw
        }

    private fun isOneStopToTransfer(cur: Leg, next: Leg?): Boolean {
        if (cur.remain != 1 || next == null) return false
        val off = cur.offName.trim()
        val same = off.isNotEmpty() && off == next.onName.trim()
        return cur.offTransfer == true || same
    }

    private fun findNextTransit(navi: List<Leg>, cur: Leg?): Leg? {
        var at = if (cur != null) navi.indexOf(cur) else -1
        if (at < 0 && cur == null) {
            at = navi.indexOfFirst { it.current }
        }
        if (at >= 0) return findTransitAfter(navi, at)
        for (i in navi.indices) {
            if (!TransitCodes.isTransit(navi[i].type)) continue
            findTransitAfter(navi, i)?.let { return it }
        }
        return null
    }

    private fun findTransitAfter(navi: List<Leg>, from: Int): Leg? {
        for (i in from + 1 until navi.size) {
            val l = navi[i]
            if (TransitCodes.isTransit(l.type) && l.lineName.isNotBlank()) return l
        }
        return null
    }

    private fun milestoneStation(t: Trip, cur: Leg?, status: String): String {
        val on = cur?.onName?.trim().orEmpty()
        val off = cur?.offName?.trim().orEmpty()
        val via = cur?.via.orEmpty()
        val remain = cur?.remain ?: 0
        return when (status) {
            TransitCodes.NEXT_STATION -> {
                if (via.isEmpty()) off.ifBlank { on }
                else {
                    val three = threeNode(via, remain, on, off, 0)
                    val here = three[1].name
                    val next = three[2].name
                    when {
                        hasMoreRemainThanVia(remain, via.size) -> here.ifBlank { on }
                        next.isNotBlank() && next != here -> next
                        off.isNotBlank() -> off
                        else -> here.ifBlank { on }
                    }
                }
            }

            TransitCodes.ARRIVE_COMMON_STATION -> {
                if (via.isEmpty()) on.ifBlank { off }
                else threeNode(via, remain, on, "", 0)[1].name.ifBlank { on }
            }

            TransitCodes.ARRIVE_TRANSFER_STATION -> {
                off.ifBlank {
                    if (via.isEmpty()) on else threeNode(via, remain, on, "", 0)[1].name.ifBlank { on }
                }
            }

            TransitCodes.ARRIVE_LINE_DESTINATION -> targetStop(t, cur)
            TransitCodes.NEXT_DESTINATION -> {
                if (via.isNotEmpty()) {
                    val name = twoNode(via, remain, on, off)[1].name.trim()
                    name.ifBlank { off.ifBlank { on } }
                } else {
                    off.ifBlank { on }
                }
            }

            else -> on.ifBlank { off }
        }
    }

    private fun hasMoreRemainThanVia(remain: Int, viaSize: Int): Boolean =
        viaSize > 0 && remain > viaSize

    private fun targetStop(t: Trip, cur: Leg?): String =
        cur?.offName?.trim()?.takeIf { it.isNotEmpty() } ?: t.destStation.trim()

    private fun milestoneGuide(t: Trip, navi: List<Leg>, cur: Leg?, status: String): String {
        val guide = t.guideInfo.trim()
        val isMovingStatus = status == TransitCodes.NEXT_STATION ||
            status == TransitCodes.NEXT_DESTINATION ||
            status == TransitCodes.ARRIVE_COMMON_STATION
        if (guide.isNotEmpty() && !isMovingStatus) return guide
        val remain = cur?.remain ?: return ""
        if (remain <= 0) return ""
        if (isSameModeTransfer(navi, cur)) return "${remain}站 ${cur.offName.trim()}换乘"
        if (!TransitCodes.isSubway(cur.type) && status == TransitCodes.NEXT_DESTINATION) {
            val postWalk = postRideWalkHint(t, cur)
            if (postWalk.isNotEmpty()) return postWalk
        }
        val stop = targetStop(t, cur)
        return if (stop.isNotBlank()) "${remain}站 ${stop}下车" else "${remain}站后下车"
    }

    private fun postRideWalkHint(t: Trip, cur: Leg?): String {
        if (cur == null) return ""
        val idx = t.navi.indexOf(cur)
        if (idx < 0) return ""
        val nextWalk = t.navi.getOrNull(idx + 1)?.takeIf { TransitCodes.isWalkOrBike(it.type) }
        val metres = parseNumber(nextWalk?.walkLength) ?: parseNumber(t.endFootLength)
        val dist = formatDistance(metres)
        val nextTransit = findTransitAfter(t.navi, idx)
        return when {
            nextTransit != null && dist.isNotEmpty() -> "下车步行$dist 换${nextTransit.lineName.trim()}"
            nextTransit != null -> "下车换乘 ${nextTransit.lineName.trim()}"
            dist.isNotEmpty() -> "下车步行$dist 至终点"
            else -> ""
        }
    }

    private fun nextBusArrivalHint(t: Trip, walkIdx: Int): String {
        val next = findTransitAfter(t.navi, walkIdx) ?: return ""
        if (!TransitCodes.isBus(next.type)) return ""
        val r = next.realtime.firstOrNull() ?: return ""
        val main = r.mainTitle.trim()
        if (main.isEmpty()) return ""
        val left = r.orderTip.trim()
            .takeIf { it.contains("距") || it.contains("进站") }
            ?.substringBefore("·")
            ?.trim()
        val state = if (!left.isNullOrEmpty() && !main.contains(left)) "$main($left)" else main
        return "${next.lineName.trim()} $state".trim()
    }

    private fun isSameModeTransfer(navi: List<Leg>, cur: Leg?): Boolean {
        val next = findNextTransit(navi, cur) ?: return false
        val a = cur?.type?.trim().orEmpty()
        val b = next.type.trim()
        return a.isNotEmpty() && a == b && TransitCodes.isBusOrSubway(a)
    }

    // ------------------------------------------------------------------ 候车实时到站格式化

    private fun buildWaitingLines(cur: Leg?): List<WaitLine> {
        if (cur == null) return emptyList()
        val rt = cur.realtime
        val names = extractCandidateLineNames(cur, rt)
        val service = formatServiceTime(cur)
        val busMeta = listOf(service, cur.intervalDesc.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
        val out = ArrayList<WaitLine>()
        if (names.size > 1) {
            for (name in names.take(2)) {
                val match = rt.firstOrNull { normalizeLineName(it.lineName) == normalizeLineName(name) }
                val timed = match?.takeIf { it.mainTitle.isNotBlank() }
                val sec = timed?.orderTip?.trim()?.takeIf { it.isNotEmpty() && it != timed.mainTitle.trim() }
                out += buildWaitLineItem(cur, name, timed, busMeta.ifBlank { "暂无时间信息" }, sec, waitDirection(cur, match))
            }
            return out
        }
        val first = rt.firstOrNull()
        val second = rt.getOrNull(1)
        val firstTimed = first != null && first.mainTitle.isNotBlank()
        val secondTimed = second != null && second.mainTitle.isNotBlank()
        if (firstTimed) {
            val firstTip = first.orderTip.trim().takeIf { it.isNotEmpty() && it != first.mainTitle.trim() }
            val after = when {
                secondTimed -> {
                    val nextBus = if (TransitCodes.isBus(cur.type)) "下趟 ${formatSecondArrival(second)}" else formatSecondArrival(second)
                    if (firstTip != null && firstTip.contains("距")) "$firstTip · $nextBus" else nextBus
                }
                firstTip != null -> {
                    if (busMeta.isNotEmpty() && !firstTip.contains("发车")) "$firstTip · $busMeta" else firstTip
                }
                else -> busMeta.ifBlank { "详情关注站台信息" }
            }
            val shown = if (TransitCodes.isSubway(cur.type)) {
                val min = parseMinutes(first.mainTitle)
                first.copy(mainTitle = if (min == null) first.mainTitle.trim() else "列车预计 $min 分钟进站")
            } else {
                first
            }
            out += buildWaitLineItem(cur, null, shown, null, after, waitDirection(cur, first))
        } else {
            out += buildWaitLineItem(cur, null, first, busMeta.ifBlank { "暂无时间信息" }, "详情关注站台信息", waitDirection(cur, first))
        }
        return out
    }

    private fun buildWaitLineItem(
        cur: Leg,
        nameOverride: String?,
        first: Realtime?,
        primaryOverride: String?,
        secondOverride: String?,
        directionOverride: String?,
    ): WaitLine {
        val name = nameOverride?.trim()?.ifEmpty { null }
            ?: first?.lineName?.trim()?.ifEmpty { null }
            ?: cur.lineName.trim()
        val primary = first?.mainTitle?.trim()?.ifEmpty { null } ?: primaryOverride.orEmpty().trim()
        val dir = directionOverride?.trim()?.ifEmpty { null }
            ?: first?.lineDirection?.trim()?.ifEmpty { null }
            ?: cur.lineDirection.trim()
        return WaitLine(
            name = name,
            direction = formatDirection(dir),
            color = TransitCodes.parseColor(cur.lineBg),
            realtime1 = primary,
            realtime2 = secondOverride.orEmpty().trim(),
        )
    }

    private fun extractCandidateLineNames(cur: Leg, rt: List<Realtime>): List<String> {
        val fromRt = LinkedHashSet<String>()
        rt.mapNotNullTo(fromRt) { it.lineName.trim().ifEmpty { null } }
        if (fromRt.size > 1) return fromRt.toList()
        val split = LinkedHashSet<String>()
        cur.lineName.split('/', '／').mapNotNullTo(split) { it.trim().ifEmpty { null } }
        if (split.isNotEmpty()) return split.toList()
        if (fromRt.isNotEmpty()) return fromRt.toList()
        return listOf(cur.lineName)
    }

    private fun formatServiceTime(cur: Leg): String {
        val s = AmapTransitEntity.formatClockText(cur.startTime)
        val e = AmapTransitEntity.formatClockText(cur.endTime)
        return when {
            s.isNotEmpty() && e.isNotEmpty() -> "首$s 末$e"
            s.isNotEmpty() -> "首$s"
            e.isNotEmpty() -> "末$e"
            else -> ""
        }
    }

    private fun formatSecondArrival(item: Realtime?): String {
        val tip = item?.orderTip?.trim().orEmpty()
        val main = item?.mainTitle?.trim().orEmpty()
        return when {
            tip.isNotEmpty() && main.isNotEmpty() -> "$tip $main"
            tip.isNotEmpty() -> tip
            else -> main
        }
    }

    private fun waitDirection(cur: Leg, item: Realtime?): String =
        formatDirection(if (TransitCodes.isBus(cur.type)) item?.lineDirection else cur.lineDirection)

    private fun normalizeLineName(raw: String): String =
        raw.replace(" ", "").replace("　", "").replace("/", "").replace("／", "").trim().lowercase(Locale.ROOT)

    private fun waitingDirection(cur: Leg?, type: String): String {
        if (cur == null) return ""
        return if (!TransitCodes.isBus(type)) cur.lineDirection.trim()
        else cur.realtime.firstOrNull()?.lineDirection?.trim().orEmpty()
    }

    private fun hasWaitingMinutes(cur: Leg?, type: String): Boolean {
        if (cur == null) return false
        val r = cur.realtime.firstOrNull() ?: return false
        val main = r.mainTitle.trim()
        if (!TransitCodes.isBus(type)) return TransitCodes.isSubway(type) && main.isNotEmpty()
        return main.isNotEmpty() && waitingRightWhite(cur, type) != formatDirection(waitingDirection(cur, type))
    }

    private fun waitingRightWhite(cur: Leg?, type: String): String {
        if (cur == null) return ""
        val r = cur.realtime.firstOrNull()
        val main = r?.mainTitle?.trim().orEmpty()
        if (TransitCodes.isBus(type)) {
            if (main.isNotEmpty()) return main
            return formatDirection(r?.lineDirection?.trim()?.ifEmpty { null } ?: cur.lineDirection)
        }
        if (!TransitCodes.isSubway(type) || main.isEmpty()) return formatDirection(cur.lineDirection)
        val min = parseMinutes(main)
        return if (min == null) main else "${min}分钟"
    }

    private fun waitingRightGray(cur: Leg?, type: String): String {
        if (cur == null) return ""
        val first = cur.realtime.firstOrNull() ?: return ""
        val main = first.mainTitle.trim()
        if (TransitCodes.isBus(type)) {
            if (main.isEmpty()) return ""
            val tip = first.orderTip.trim().substringBefore("·").trim()
            return when {
                tip == "已进站" -> "进站"
                tip.startsWith("距") && tip.endsWith("站") -> tip.removePrefix("距")
                else -> ""
            }
        }
        if (!TransitCodes.isSubway(type)) return ""
        return if (main.isEmpty() || parseMinutes(main) == null) "" else "进站"
    }

    private fun joinLineDir(name: String, dir: String): String {
        val n = name.trim()
        val d = dir.trim()
        return when {
            n.isNotEmpty() && d.isNotEmpty() -> "$n($d)"
            d.isNotEmpty() -> d
            else -> n
        }
    }

    private fun formatLineAndDir(lineName: String, direction: String): String {
        val s = lineName.trim()
        val d = formatDirection(direction)
        return when {
            s.isNotEmpty() && d.isNotEmpty() -> "$s($d)"
            s.isNotEmpty() -> s
            else -> d
        }
    }

    fun formatDirection(raw: String?): String {
        var s = raw.orEmpty().trim()
        if (s.startsWith("往")) s = s.substring(1)
        s = s.replace(Regex("方向$"), "").trim()
        return if (s.isEmpty()) "" else "往$s"
    }

    // ------------------------------------------------------------------ 步行与数字格式化

    private fun walkTo(t: Trip, i: Int): String {
        for (k in i + 1 until t.navi.size) {
            val l = t.navi[k]
            if (TransitCodes.isTransit(l.type) && l.onName.isNotBlank()) return l.onName.trim()
        }
        return t.destStation.trim()
    }

    private fun walkFrom(t: Trip, i: Int): String {
        if (i > 0) {
            val off = t.navi[i - 1].offName.trim()
            if (off.isNotEmpty()) return off
        }
        return t.originStation.trim().ifEmpty { "我的位置" }
    }

    private fun walkSummary(mode: String, metres: Int?, seconds: Int?): String {
        val d = formatDistance(metres)
        val m = formatMinutes(seconds)
        return when {
            d.isNotEmpty() && m.isNotEmpty() -> "共${mode}${d}，$m"
            d.isEmpty() -> m
            else -> "共${mode}${d}"
        }
    }

    private fun walkPercent(w: WalkNavi, first: String): Int {
        if (first == NAVI_END) return 100
        val total = w.routeTotal ?: 0
        val remain = w.routeRemain ?: 0
        if (total <= 0) return 0
        return ((total - remain).coerceIn(0, total) * 100.0 / total).roundToInt().coerceIn(0, 100)
    }

    private fun walkLeftLabel(w: WalkNavi): String {
        if ((w.routeTotal ?: 0) <= 0) return "开始"
        val remain = w.routeRemain ?: w.remainLength
        val d = formatDistance(remain)
        val m = roundMinutes(w.routeRemainTime)
        return if (d.isNotEmpty() && m.isNotEmpty()) "剩余$d，约$m" else "开始"
    }

    private fun roundMinutes(seconds: Int?): String {
        if (seconds == null || seconds <= 0) return ""
        val total = kotlin.math.round(seconds / 60.0).toInt()
        if (total < 60) return "${total}分钟"
        val h = total / 60
        val m = total % 60
        return if (m > 0) "${h}小时${m}分钟" else "${h}小时"
    }

    private fun parseMinutes(text: String): Int? =
        MINUTES_PATTERN.find(text.trim())?.groupValues?.get(1)?.toIntOrNull()

    fun formatDuration(seconds: Int): String {
        val m = ceil(seconds / 60.0).toInt().coerceAtLeast(1)
        if (m < 60) return "${m}分钟"
        val h = m / 60
        val rem = m % 60
        return if (rem == 0) "${h}小时" else "${h}小时${rem}分钟"
    }

    private fun formatDistance(metres: Int?): String {
        if (metres == null || metres <= 0) return ""
        if (metres < 1000) return "${metres}米"
        val km = metres / 1000.0
        val v = if (km % 1.0 == 0.0) km.toInt().toString() else String.format(Locale.ROOT, "%.1f", km)
        return "${v}公里"
    }

    private fun formatMinutes(seconds: Int?): String {
        if (seconds == null || seconds <= 0) return ""
        val m = if (seconds < 60) 1 else ceil(seconds / 60.0).toInt()
        if (m < 60) return "${m}分钟"
        val h = m / 60
        val rem = m % 60
        return if (rem > 0) "${h}小时${rem}分钟" else "${h}小时"
    }

    private fun parseNumber(raw: String?): Int? =
        raw.orEmpty().trim().takeIf { it.isNotEmpty() }
            ?.let { runCatching { it.toDouble().roundToInt() }.getOrNull() }
}
