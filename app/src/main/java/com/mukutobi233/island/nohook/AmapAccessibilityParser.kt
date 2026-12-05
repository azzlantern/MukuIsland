package com.mukutobi233.island.nohook

import com.mukutobi233.island.amap.TransitCodes
import org.json.JSONArray
import org.json.JSONObject

/**
 * 免 Root 无障碍瞬时采集解析器（纯 Kotlin，可直接 JVM 单元测试）：
 * 解析高德地图开启公交/地铁导航后界面控件树的文本节点（如 `上车站金菊街`、`12路富乐山九洲国际酒店方向`、`下1辆 6分钟·4站`、`下车站东街`、`结束导航`），
 * 补齐高德刚启动导航时只发保活通知而不发站点通知导致无法第一时间弹岛的空白。
 */
internal object AmapAccessibilityParser {

    sealed class ScreenResult {
        data object Ignore : ScreenResult()
        data object NavEndedOnDetails : ScreenResult()
        data class TransitUpdate(
            val json: String,
            val status: String,
            val isSubway: Boolean,
            val fingerprint: String,
            val summary: String,
        ) : ScreenResult()
    }

    private val ON_STATION_REGEX = Regex("^上车站\\s*(.+)$")
    private val OFF_STATION_REGEX = Regex("^下车站\\s*(.+)$")
    private val DIRECTION_REGEX = Regex("^(?:开往|往)?(.+?方向)$")
    private val LIVE_BUS_ETA_REGEX = Regex("(\\d+)\\s*分钟\\s*[·•・,]?\\s*(\\d+)\\s*站")
    private val SUBWAY_ETA_REGEX = Regex("(?:预计|约)?\\s*(\\d+)\\s*分钟(?:进站|到达|到站)")
    private val TRANSFER_CHIP_REGEX = Regex("^([^\\s，,]+?)转([^\\s，,]+)$")
    private val INLINE_STOP_ACTION_REGEX = Regex("(?:\\d+\\s*站后[\\s·•]*|[\\s·•]+)([^\\s·•,，<>()（）]{2,15}?)(换乘|下车)")
    private val FINAL_OFF_REGEX = Regex("^([^\\s，,。.(（<]+?)下车$")
    private val LEG_STOPS_COUNT_REGEX = Regex("^(\\d+)\\s*站(?:后|\\(|（|\\s|\\d|$)")
    private val SERVICE_TIME_REGEX = Regex("(\\d{1,2}:\\d{2})\\s*[-—~至]\\s*(\\d{1,2}:\\d{2})")
    private val LIVE_REMAIN_REGEX = Regex("(?:还有?|余|距下车|距离下车)\\s*(\\d+)\\s*站")
    private val ARRIVAL_CLOCK_REGEX = Regex("(\\d{1,2}:\\d{2})\\s*到达")
    private val TRIP_REMAIN_DURATION_REGEX = Regex("(?:行程剩|约)?\\s*(?:(\\d+)\\s*小时)?\\s*(\\d+)\\s*分")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    fun parse(
        rawLines: List<String>,
        state: AmapNotificationParser.SessionState,
        nowMs: Long = System.currentTimeMillis(),
    ): ScreenResult {
        val lines = rawLines
            .asSequence()
            .map {
                HTML_TAG_REGEX.replace(it, "")
                    .replace("站后后", "站后")
                    .trim()
                    .trimEnd(',', '，')
            }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (lines.isEmpty()) return ScreenResult.Ignore

        val hasEndNav = lines.any { it == "结束导航" }
        val hasStartNav = lines.any { it == "开始导航" || it.startsWith("开始导航") }
        val isDetailPage = lines.any { it == "公交详情页面" || it.startsWith("上车站") }

        // 仅当停留在公交详情页且"结束导航"已切回"开始导航"时，才视为用户在界面主动结束了导航
        if (!hasEndNav) {
            return if (isDetailPage && hasStartNav) ScreenResult.NavEndedOnDetails else ScreenResult.Ignore
        }

        val onIdx = lines.indexOfFirst { ON_STATION_REGEX.matches(it) }
        val offIdx = lines.indexOfFirst { OFF_STATION_REGEX.matches(it) }

        val rawOnStation = onIdx.takeIf { it >= 0 }?.let {
            AmapNotificationParser.sanitizeStopName(ON_STATION_REGEX.find(lines[it])!!.groupValues[1])
        }.orEmpty()

        // 优先从"上车站"之后寻找当前搭乘的主线路，避开顶部诸如"12路转46路"的摘要胶囊
        val searchFrom = if (onIdx >= 0) onIdx else 0
        var lineIdx = -1
        var lineName = ""
        var direction = ""
        for (i in searchFrom until lines.size) {
            val text = lines[i]
            if (text.contains("转")) continue
            val m = AmapNotificationParser.LINE_NAME_REGEX.find(text) ?: continue
            lineIdx = i
            lineName = m.groupValues[1].replace(" ", "")
            val tail = text.substring(m.range.last + 1).trim()
            if (tail.contains("方向")) {
                direction = tail
            }
            break
        }
        if (lineName.isEmpty()) return ScreenResult.Ignore

        if (direction.isEmpty() && lineIdx >= 0) {
            val endSearch = (lineIdx + 4).coerceAtMost(lines.size)
            for (i in (lineIdx + 1) until endSearch) {
                val m = DIRECTION_REGEX.find(lines[i]) ?: continue
                direction = m.groupValues[1].trim()
                break
            }
        }

        val offLimit = if (offIdx > lineIdx && lineIdx >= 0) offIdx else lines.size
        val segStart = if (lineIdx >= 0) lineIdx else searchFrom

        var rawOffStation = offIdx.takeIf { it >= 0 }?.let {
            AmapNotificationParser.sanitizeStopName(OFF_STATION_REGEX.find(lines[it])!!.groupValues[1])
        }.orEmpty()
        if (rawOffStation.isEmpty()) {
            for (i in segStart until lines.size) {
                val inlineMatch = INLINE_STOP_ACTION_REGEX.find(lines[i])
                val inlineCand = inlineMatch?.groupValues?.getOrNull(1)
                    ?.let { AmapNotificationParser.sanitizeStopName(it) }.orEmpty()
                if (inlineCand.isNotEmpty() && inlineCand != rawOnStation) {
                    rawOffStation = inlineCand
                    break
                }
                val m = FINAL_OFF_REGEX.find(lines[i]) ?: continue
                val cand = AmapNotificationParser.sanitizeStopName(m.groupValues[1])
                if (cand.isNotEmpty() && cand != rawOnStation) {
                    rawOffStation = cand
                    break
                }
            }
        }

        val legStopsCount = (segStart until lines.size)
            .firstNotNullOfOrNull { LEG_STOPS_COUNT_REGEX.find(lines[it])?.groupValues?.getOrNull(1) }
            .orEmpty()

        val allText = lines.joinToString(" | ")
        val isSubway = AmapNotificationParser.inferSubway(lineName, allText)
        val type = if (isSubway) TransitCodes.SUBWAY else TransitCodes.BUS

        // 提取实时到达车况（限当前候车段 lineIdx..offIdx，严格区分于"8站15分钟"总行程耗时）
        data class Arrival(val mainTitle: String, val stopTip: String)
        val arrivals = ArrayList<Arrival>(2)
        val seenArr = HashSet<String>()
        var serviceStart = ""
        var serviceEnd = ""
        for (i in segStart until offLimit) {
            val item = lines[i]
            LIVE_BUS_ETA_REGEX.find(item)?.let { m ->
                val min = m.groupValues[1]
                val stops = m.groupValues[2]
                val key = "$min-$stops"
                if (seenArr.add(key) && arrivals.size < 2) {
                    arrivals += Arrival("${min}分钟", "距${stops}站")
                }
            }
            if (isSubway && arrivals.isEmpty()) {
                SUBWAY_ETA_REGEX.find(item)?.let { m ->
                    val min = m.groupValues[1]
                    if (seenArr.add("sub-$min")) {
                        arrivals += Arrival("${min}分钟", "")
                    }
                }
            }
            if (arrivals.isEmpty() && (item.contains("即将进站") || item.contains("进站中"))) {
                if (seenArr.add("soon")) arrivals += Arrival("即将进站", "")
            }
            if (serviceStart.isEmpty()) {
                SERVICE_TIME_REGEX.find(item)?.let { m ->
                    serviceStart = m.groupValues[1]
                    serviceEnd = m.groupValues[2]
                }
            }
        }

        // 检查后续换乘线路与终点下车站
        var nextLineName = ""
        var finalDestStation = ""
        for (i in lines.indices) {
            val item = lines[i]
            if (nextLineName.isEmpty()) {
                TRANSFER_CHIP_REGEX.find(item)?.let { m ->
                    val firstPart = m.groupValues[1].trim()
                    val secondPart = m.groupValues[2].trim()
                    if (firstPart == lineName || firstPart.contains(lineName.removeSuffix("路"))) {
                        nextLineName = secondPart
                    }
                }
            }
            if (nextLineName.isEmpty() && offIdx >= 0 && i > offIdx) {
                val m = AmapNotificationParser.LINE_NAME_REGEX.find(item)
                if (m != null && !item.contains("转")) {
                    val candLine = m.groupValues[1].replace(" ", "")
                    if (candLine != lineName) nextLineName = candLine
                }
            }
            if (finalDestStation.isEmpty()) {
                FINAL_OFF_REGEX.find(item)?.let { m ->
                    val cand = AmapNotificationParser.sanitizeStopName(m.groupValues[1])
                    if (cand.isNotEmpty()) finalDestStation = cand
                }
            }
        }

        // 区分候车 vs 乘车途中实时播报文案（"8站15分钟" 不会命中 LIVE_REMAIN_REGEX）
        val remain = LIVE_REMAIN_REGEX.find(allText)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val hasRidingCue = remain != null ||
            lines.any { it.startsWith("下一站") || it.startsWith("即将到达") || it.startsWith("已到达") || it.startsWith("当前站") }

        val exitFound = AmapNotificationParser.EXIT_REGEX.find(allText)?.groupValues?.getOrNull(1)?.replace(" ", "").orEmpty()
        val arrivalClock = lines.firstNotNullOfOrNull { ARRIVAL_CLOCK_REGEX.find(it)?.groupValues?.getOrNull(1) }.orEmpty()
        val tripRemainMin = lines
            .asSequence()
            .filter { it.startsWith("行程剩") }
            .firstNotNullOfOrNull { line ->
                val m = TRIP_REMAIN_DURATION_REGEX.find(line) ?: return@firstNotNullOfOrNull null
                val hrs = m.groupValues[1].toIntOrNull() ?: 0
                val mins = m.groupValues[2].toIntOrNull() ?: 0
                (hrs * 60 + mins).takeIf { it > 0 }
            } ?: 0
        val status = when {
            hasRidingCue && (remain == 1 || allText.contains("即将到达") || allText.contains("准备下车")) ->
                TransitCodes.NEXT_DESTINATION
            hasRidingCue -> TransitCodes.NEXT_STATION
            else -> TransitCodes.WAITING
        }

        val onStation = rawOnStation.ifEmpty { if (lineName == state.lineName) state.onStation else "" }
        val offStation = rawOffStation.ifEmpty { finalDestStation }.ifEmpty {
            if (lineName == state.lineName) state.offStation else ""
        }
        val effectiveRemain = remain ?: -1
        val color = AmapNotificationParser.inferLineColor(lineName, isSubway)

        val leg = JSONObject()
            .put("transportType", type)
            .put("isCurrent", true)
            .put("lineName", lineName)
            .put("lineDirection", direction)
            .put("lineBgColor", color)
            .put("lineTextColor", "#FFFFFF")
            .apply {
                if (serviceStart.isNotEmpty()) put("start_time", serviceStart)
                if (serviceEnd.isNotEmpty()) put("end_time", serviceEnd)
                if (effectiveRemain >= 0) put("remainStations", effectiveRemain)
            }
            .put(
                "on_station",
                JSONObject().put("stationName", onStation).apply {
                    if (status == TransitCodes.WAITING) {
                        val rtArray = JSONArray()
                        if (arrivals.isEmpty()) {
                            val prefix = if (legStopsCount.isNotEmpty()) "${legStopsCount}站" else "请乘$lineName"
                            val fallbackTip = when {
                                nextLineName.isNotEmpty() && offStation.isNotEmpty() ->
                                    "$prefix · ${offStation}换${nextLineName}"
                                offStation.isNotEmpty() -> "$prefix · ${offStation}下车"
                                else -> "请留意车次到站提示"
                            }
                            rtArray.put(
                                JSONObject()
                                    .put("mainTitle", "候车中")
                                    .put("orderTiptext", fallbackTip)
                                    .put("lineName", lineName)
                                    .put("lineDirection", direction),
                            )
                        } else {
                            arrivals.forEachIndexed { idx, arr ->
                                val tip = if (idx == 0 && arrivals.size == 1) {
                                    val routeTail = when {
                                        nextLineName.isNotEmpty() && offStation.isNotEmpty() -> "${offStation}换${nextLineName}"
                                        offStation.isNotEmpty() -> "${offStation}下车"
                                        else -> ""
                                    }
                                    listOf(arr.stopTip, routeTail).filter { it.isNotEmpty() }.joinToString(" · ")
                                } else {
                                    arr.stopTip
                                }
                                rtArray.put(
                                    JSONObject()
                                        .put("mainTitle", arr.mainTitle)
                                        .put("orderTiptext", tip)
                                        .put("lineName", lineName)
                                        .put("lineDirection", direction),
                                )
                            }
                        }
                        put("waitInfo", JSONObject().put("realTime", rtArray))
                    }
                },
            )
            .put(
                "off_station",
                JSONObject()
                    .put("stationName", offStation)
                    .put("isTransferStation", nextLineName.isNotEmpty())
                    .apply {
                        if (exitFound.isNotEmpty()) {
                            put("port_list", JSONArray().put(JSONObject().put("name", exitFound)))
                        }
                    },
            )
            .put("via_st_list", JSONArray())

        val naviInfo = JSONArray().put(leg)
        if (nextLineName.isNotEmpty()) {
            val nextSubway = AmapNotificationParser.inferSubway(nextLineName, nextLineName)
            naviInfo.put(
                JSONObject()
                    .put("transportType", if (nextSubway) TransitCodes.SUBWAY else TransitCodes.BUS)
                    .put("isCurrent", false)
                    .put("lineName", nextLineName)
                    .put("lineDirection", "")
                    .put("lineBgColor", AmapNotificationParser.inferLineColor(nextLineName, nextSubway))
                    .put("lineTextColor", "#FFFFFF")
                    .put("on_station", JSONObject().put("stationName", offStation))
                    .put(
                        "off_station",
                        JSONObject().put("stationName", finalDestStation.ifEmpty { offStation }),
                    ),
            )
        }

        val guide = when {
            effectiveRemain > 0 && offStation.isNotEmpty() -> "${effectiveRemain}站 ${offStation}下车"
            else -> ""
        }

        val entity = JSONObject()
            .put("status", status)
            .put("entityId", "mukuisland-a11y-${nowMs / 1000}")
            .put("originStation", onStation)
            .put("destStation", offStation)
            .put("exitName", exitFound)
            .put("guideInfo", guide)
            .apply {
                if (tripRemainMin > 0) put("remainMinutes", tripRemainMin)
                if (arrivalClock.isNotEmpty()) put("arrivalClock", arrivalClock)
            }
            .put("naviInfo", naviInfo)

        // 同步持久化至共享 SessionState，供切回后台后高德补发标准通知无缝续写
        state.lineName = lineName
        if (direction.isNotEmpty()) state.direction = direction
        state.transportType = type
        if (onStation.isNotEmpty()) state.onStation = onStation
        if (offStation.isNotEmpty()) state.offStation = offStation
        if (exitFound.isNotEmpty()) state.exitName = exitFound
        state.lastStatus = status
        state.lastIsSubway = isSubway
        state.lastEntityJson = entity.toString()
        state.updatedAt = nowMs

        val arrKey = arrivals.joinToString(",") { "${it.mainTitle}/${it.stopTip}" }
        val fingerprint = "$status|$lineName|$direction|$onStation|$offStation|$nextLineName|$arrKey|$effectiveRemain"
        return ScreenResult.TransitUpdate(
            json = state.lastEntityJson,
            status = status,
            isSubway = isSubway,
            fingerprint = fingerprint,
            summary = "$lineName status=$status on=$onStation off=$offStation arr=${arrivals.firstOrNull()?.mainTitle ?: "-"}",
        )
    }
}
