package com.mukutobi233.island.nohook

import com.mukutobi233.island.amap.TransitCodes
import org.json.JSONArray
import org.json.JSONObject

/**
 * 免 Root 方案 A 的高德标准通知解析引擎（纯 Kotlin，无 Android 运行时依赖，可直接进行 JVM 单元测试）。
 */
internal object AmapNotificationParser {

    data class NotifSnapshot(
        val id: Int = 0,
        val channel: String = "",
        val title: String = "",
        val text: String = "",
        val bigText: String = "",
        val subText: String = "",
        val contentTexts: List<String> = emptyList(),
        val focusParam: String = "",
        val ongoing: Boolean = false,
        val postedAt: Long = 0L,
    )

    sealed class ParseResult {
        data object KeepAlive : ParseResult()
        data object Ignore : ParseResult()
        data object NativeWalk : ParseResult()
        data object EndTrip : ParseResult()
        data class TransitEntity(
            val json: String,
            val status: String,
            val isSubway: Boolean,
            val summary: String,
        ) : ParseResult()
    }

    class SessionState {
        var lineName: String = ""
        var direction: String = ""
        var transportType: String = ""
        var onStation: String = ""
        var offStation: String = ""
        var exitName: String = ""
        var lastStatus: String = ""
        var lastIsSubway: Boolean = false
        var lastEntityJson: String = ""
        var updatedAt: Long = 0L

        fun reset() {
            lineName = ""
            direction = ""
            transportType = ""
            onStation = ""
            offStation = ""
            exitName = ""
            lastStatus = ""
            lastIsSubway = false
            lastEntityJson = ""
            updatedAt = 0L
        }
    }

    private const val SESSION_TTL_MS = 35 * 60_000L

    private val RIDE_BOARDING_REGEX = Regex(
        "(请?乘坐|换乘)\\s*([^，,、\\s]+?)\\s*(?:[,，]\\s*(?:开往|往)?([^，,]*?(?:方向)?))?\\s*[,，]\\s*在?\\s*([^，,。.(（]+?)(?:[（(]([^)）]+)[)）])?\\s*(下车|换乘|出站)",
    )
    internal val LINE_NAME_REGEX = Regex(
        "((?:地铁\\s*)?[\\dA-Za-z一二三四五六七八九十]+号线(?:(?:内环|外环)(?!方向))?|地铁\\s*[\\dA-Za-z一二三四五六七八九十]+线|[\\dA-Za-z]+\\s*路|[\\u4e00-\\u9fa5]{1,5}(?:快线|专线|微线|公交))",
    )
    internal val REMAIN_STOPS_REGEX = Regex("(?:还有?|余|距下车|距离下车|距目的地)\\s*(\\d+)\\s*站")
    private val WAIT_MINUTES_REGEX = Regex("(?:预计|约)?\\s*(\\d+)\\s*分钟(?:到站|进站|到达)?")
    private val SPOT_STOP_REGEX = Regex("(?:下一站|即将到达|准备下车|已到达|当前站|到达)[：:\\s]*([^\\s，,。.(（]+)")
    internal val EXIT_REGEX = Regex("([A-Za-z]\\d*\\s*口|\\d+\\s*号口)")
    private val DEST_END_REGEX = Regex("(?:已到达|到达目的地)[：:\\s]*([^\\s，,。.]*)")
    private val FAKE_STOP_REGEX = Regex("^(?:还?有?|余|剩|距(?:离)?(?:下车|目的地|终点)?|约)?\\s*\\d+\\s*(?:站|分钟|小时|米|公里).*")
    private val RAIL_HINTS = arrayOf("号线", "地铁", "城际", "轨道", "铁路", "有轨", "APM", "轻轨", "磁浮", "云巴")

    internal fun sanitizeStopName(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || FAKE_STOP_REGEX.matches(s)) return ""
        if (s in setOf("下车", "上车", "换乘", "出站", "进站", "目的地", "终点", "当前站", "下一站", "准备下车")) {
            return ""
        }
        return s
    }

    fun parseAmap(s: NotifSnapshot, state: SessionState, nowMs: Long = s.postedAt): ParseResult {
        if (state.updatedAt > 0L && nowMs > 0L && nowMs - state.updatedAt > SESSION_TTL_MS) {
            state.reset()
        }

        val title = s.title.trim()
        val body = listOf(s.bigText, s.text, s.subText)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        val extraText = s.contentTexts.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ")
        val mergedBody = listOf(body, extraText).filter { it.isNotEmpty() }.distinct().joinToString(" ")
        val all = listOf(title, mergedBody).filter { it.isNotEmpty() }.joinToString(" | ")
        if (all.isBlank()) return ParseResult.Ignore

        // 1. 高德纯保活通知（如 ROUTE_CHANNEL_ID: 高德地图持续为您提供公交语音导航服务）
        if (s.channel == "ROUTE_CHANNEL_ID" ||
            title.contains("持续为您提供") ||
            mergedBody.contains("下车提醒将在后台为您服务")
        ) {
            return ParseResult.KeepAlive
        }

        // 2. 高德自带步骑行岛 1236 或单纯步骑行引导（未提及公交/地铁线路时保留原生共存）
        val mentionsTransit = LINE_NAME_REGEX.containsMatchIn(all) ||
            all.contains("乘坐") || all.contains("下车") || all.contains("换乘") || all.contains("出站")
        if ((s.id == 1236 || (s.focusParam.isNotEmpty() && !mentionsTransit)) &&
            (all.contains("步行") || all.contains("骑行") || s.id == 1236)
        ) {
            return ParseResult.NativeWalk
        }

        // 3. 明确行程终点与结束词
        if (all.contains("导航已结束") || all.contains("导航结束")) {
            state.reset()
            return ParseResult.EndTrip
        }
        if (all.contains("已到达目的地") || all.contains("已到达终点")) {
            val destMatch = DEST_END_REGEX.find(all)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val dest = destMatch.ifEmpty { state.offStation }.ifEmpty { "目的地" }
            val json = buildFinalJson(dest, nowMs)
            state.reset()
            return ParseResult.TransitEntity(json, TransitCodes.ARRIVE_FINAL_DESTINATION, false, "终到:$dest")
        }

        if (!mentionsTransit && state.lineName.isEmpty()) {
            return ParseResult.Ignore
        }

        // 4. 结构化提取线路、方向、当前站、下车站、余站数与出站口
        val boarding = RIDE_BOARDING_REGEX.find(all)
        val rawLine = boarding?.groupValues?.getOrNull(2)?.trim().orEmpty()
            .ifEmpty { LINE_NAME_REGEX.find(all)?.groupValues?.getOrNull(1)?.replace(" ", "").orEmpty() }
            .ifEmpty { state.lineName }
        if (rawLine.isEmpty()) return ParseResult.Ignore

        val rawDir = boarding?.groupValues?.getOrNull(3)?.trim().orEmpty()
            .ifEmpty { state.direction }
        val boardingOff = sanitizeStopName(boarding?.groupValues?.getOrNull(4).orEmpty())
        val boardingAction = boarding?.groupValues?.getOrNull(6)?.trim().orEmpty()
        val exitFound = EXIT_REGEX.find(all)?.groupValues?.getOrNull(1)?.replace(" ", "").orEmpty()
            .ifEmpty { boarding?.groupValues?.getOrNull(5)?.trim().orEmpty() }
            .ifEmpty { if (rawLine == state.lineName) state.exitName else "" }

        val spotStop = sanitizeStopName(SPOT_STOP_REGEX.find(title)?.groupValues?.getOrNull(1).orEmpty())
            .ifEmpty { sanitizeStopName(SPOT_STOP_REGEX.find(mergedBody)?.groupValues?.getOrNull(1).orEmpty()) }

        val remain = REMAIN_STOPS_REGEX.find(all)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val offStation = boardingOff.ifEmpty {
            sanitizeStopName(
                Regex("在\\s*([^\\s，,。.(（]+?)\\s*(?:下车|换乘|出站)").find(all)?.groupValues?.getOrNull(1).orEmpty(),
            )
        }.ifEmpty { if (rawLine == state.lineName) state.offStation else "" }
            .ifEmpty { spotStop }

        val isSubway = inferSubway(rawLine, all)
        val type = if (isSubway) TransitCodes.SUBWAY else TransitCodes.BUS

        val isBoardingWait = boarding != null &&
            (boarding.groupValues[1].contains("乘坐") || title.startsWith("到达") || title.startsWith("前往")) &&
            remain == null &&
            !all.contains("准备下车") &&
            !all.contains("下一站") &&
            !all.contains("当前站") &&
            !all.contains("即将到站")

        val status = when {
            isBoardingWait -> TransitCodes.WAITING
            (all.contains("已到达") || all.contains("已到")) && (boardingAction == "换乘" || all.contains("换乘")) ->
                TransitCodes.ARRIVE_TRANSFER_STATION
            (all.contains("已到达") || all.contains("已到")) &&
                (boardingAction == "出站" || boardingAction == "下车" || exitFound.isNotEmpty() || (offStation.isNotEmpty() && spotStop == offStation)) ->
                TransitCodes.ARRIVE_LINE_DESTINATION
            all.contains("准备下车") || all.contains("即将到站") || (remain == 1 && !all.contains("换乘")) ->
                TransitCodes.NEXT_DESTINATION
            title.startsWith("当前站") || (title.startsWith("已到达") && spotStop.isNotEmpty() && spotStop != offStation) ->
                TransitCodes.ARRIVE_COMMON_STATION
            else -> TransitCodes.NEXT_STATION
        }

        val onStation = when {
            status == TransitCodes.WAITING && spotStop.isNotEmpty() -> spotStop
            rawLine == state.lineName && state.onStation.isNotEmpty() -> state.onStation
            status == TransitCodes.ARRIVE_COMMON_STATION && spotStop.isNotEmpty() -> spotStop
            else -> ""
        }

        val waitMinutes = WAIT_MINUTES_REGEX.find(all)?.groupValues?.getOrNull(1)
        val waitMain = when {
            status != TransitCodes.WAITING -> ""
            all.contains("即将进站") -> "即将进站"
            waitMinutes != null -> "${waitMinutes}分钟"
            all.contains("不在运营") -> "不在运营时间"
            else -> "候车中"
        }
        val waitTip = when {
            status != TransitCodes.WAITING -> ""
            offStation.isNotEmpty() -> "请乘${rawLine} · $offStation${boardingAction.ifEmpty { "下车" }}"
            else -> "请留意车次到站提示"
        }

        val effectiveRemain = when {
            status == TransitCodes.ARRIVE_LINE_DESTINATION || status == TransitCodes.ARRIVE_TRANSFER_STATION -> 0
            remain != null -> remain
            status == TransitCodes.NEXT_DESTINATION -> 1
            else -> -1
        }

        val color = inferLineColor(rawLine, isSubway)
        val guide = when {
            effectiveRemain > 0 && offStation.isNotEmpty() ->
                "${effectiveRemain}站 ${offStation}${if (boardingAction == "换乘") "换乘" else "下车"}"
            mergedBody.isNotEmpty() && mergedBody.length <= 28 -> mergedBody
            else -> ""
        }

        val leg = JSONObject()
            .put("transportType", type)
            .put("isCurrent", true)
            .put("lineName", rawLine)
            .put("lineDirection", rawDir)
            .put("lineBgColor", color)
            .put("lineTextColor", "#FFFFFF")
            .put("on_station", JSONObject().put("stationName", onStation).apply {
                if (status == TransitCodes.WAITING && waitMain.isNotEmpty()) {
                    put(
                        "waitInfo",
                        JSONObject().put(
                            "realTime",
                            JSONArray().put(
                                JSONObject()
                                    .put("mainTitle", waitMain)
                                    .put("orderTiptext", waitTip)
                                    .put("lineName", rawLine)
                                    .put("lineDirection", rawDir),
                            ),
                        ),
                    )
                }
            })
            .put(
                "off_station",
                JSONObject()
                    .put("stationName", offStation)
                    .put("isTransferStation", boardingAction == "换乘" || status == TransitCodes.ARRIVE_TRANSFER_STATION)
                    .apply {
                        if (exitFound.isNotEmpty()) {
                            put("port_list", JSONArray().put(JSONObject().put("name", exitFound)))
                        }
                    },
            )
            .put("via_st_list", buildFallbackVia(spotStop, onStation, offStation, effectiveRemain))
            .apply {
                if (effectiveRemain >= 0) put("remainStations", effectiveRemain)
            }

        val entity = JSONObject()
            .put("status", status)
            .put("entityId", "mukuisland-notif-${nowMs / 1000}")
            .put("originStation", onStation)
            .put("destStation", offStation.ifEmpty { spotStop })
            .put("exitName", exitFound)
            .put("guideInfo", guide)
            .put("naviInfo", JSONArray().put(leg))

        state.lineName = rawLine
        state.direction = rawDir
        state.transportType = type
        if (onStation.isNotEmpty()) state.onStation = onStation
        if (offStation.isNotEmpty()) state.offStation = offStation
        if (exitFound.isNotEmpty()) state.exitName = exitFound
        state.lastStatus = status
        state.lastIsSubway = isSubway
        state.lastEntityJson = entity.toString()
        state.updatedAt = nowMs

        return ParseResult.TransitEntity(
            json = state.lastEntityJson,
            status = status,
            isSubway = isSubway,
            summary = "$rawLine status=$status on=$onStation off=$offStation remain=$effectiveRemain",
        )
    }

    fun buildSubwayExitHoldJson(state: SessionState, nowMs: Long): String? {
        if (!state.lastIsSubway || state.lineName.isEmpty()) return null
        val stop = state.offStation.ifEmpty { state.onStation }.ifEmpty { "地铁站" }
        val leg = JSONObject()
            .put("transportType", TransitCodes.SUBWAY)
            .put("isCurrent", true)
            .put("lineName", state.lineName)
            .put("lineDirection", state.direction)
            .put("lineBgColor", inferLineColor(state.lineName, true))
            .put("lineTextColor", "#FFFFFF")
            .put("remainStations", 0)
            .put("on_station", JSONObject().put("stationName", state.onStation))
            .put(
                "off_station",
                JSONObject().put("stationName", stop).apply {
                    if (state.exitName.isNotEmpty()) {
                        put("port_list", JSONArray().put(JSONObject().put("name", state.exitName)))
                    }
                },
            )
            .put("via_st_list", JSONArray())
        return JSONObject()
            .put("status", TransitCodes.ARRIVE_LINE_DESTINATION)
            .put("entityId", "mukuisland-notif-hold-$nowMs")
            .put("originStation", state.onStation)
            .put("destStation", stop)
            .put("exitName", state.exitName)
            .put("naviInfo", JSONArray().put(leg))
            .toString()
    }

    private fun buildFinalJson(dest: String, nowMs: Long): String = JSONObject()
        .put("status", TransitCodes.ARRIVE_FINAL_DESTINATION)
        .put("entityId", "mukuisland-notif-final-$nowMs")
        .put("destStation", dest)
        .put("arrived", true)
        .put("naviInfo", JSONArray())
        .toString()

    private fun buildFallbackVia(spot: String, on: String, off: String, remain: Int): JSONArray {
        val out = JSONArray()
        if (spot.isNotEmpty() && spot != on && spot != off) {
            out.put(JSONObject().put("name", spot).put("isTransferStation", false))
        }
        val padNeeded = (remain - 1).coerceIn(0, 8) - out.length()
        repeat(padNeeded.coerceAtLeast(0)) {
            out.put(JSONObject().put("name", "").put("isTransferStation", false))
        }
        return out
    }

    internal fun inferSubway(line: String, context: String): Boolean {
        if (RAIL_HINTS.any { line.contains(it) }) return true
        if (line.endsWith("路")) return false
        return context.contains("地铁") || context.contains("出站口") || EXIT_REGEX.containsMatchIn(context)
    }

    internal fun inferLineColor(line: String, isSubway: Boolean): String {
        if (!isSubway) return TransitCodes.DEFAULT_COLOR
        val digits = Regex("\\d+").find(line)?.value
        return when (digits) {
            "1" -> "#A4343A"
            "2" -> "#004B87"
            "3" -> "#C6007E"
            "4" -> "#008C95"
            "5" -> "#AA0061"
            "6" -> "#D29700"
            "7" -> "#FFC56E"
            "8" -> "#009B6B"
            "9" -> "#97D700"
            "10" -> "#0092BC"
            "13" -> "#F4DA40"
            "14" -> "#CA9A8E"
            "15" -> "#653279"
            "16" -> "#6BA539"
            else -> "#0066CC"
        }
    }
}
