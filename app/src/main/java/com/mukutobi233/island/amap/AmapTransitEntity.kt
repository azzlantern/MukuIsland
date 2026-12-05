package com.mukutobi233.island.amap

import org.json.JSONArray
import org.json.JSONObject

/**
 * 将高德内部可穿戴通道载荷（`bizType 103` 卡片、`bizType 113` `type 24/25`、
 * `bizType 101` 联程步行）统一合成为标准 `GaoDePtIntentEntity` JSON。
 */
internal object AmapTransitEntity {

    class Live(
        val remain: Int,
        val percent: Double,
        val curStop: String,
        val arrivals: JSONArray,
        val startTime: String = "",
        val endTime: String = "",
    )

    class Fallback(
        val seen: List<String>,
        val total: Int,
    )

    private val ACTION_WORD = Regex("(进站|出站|下车|换乘|上车)")
    private val PAREN_BLOCK = Regex("[(（][^)）]*[)）]")
    private val DEST_PREFIX = Regex("(?:已到达|步行至)\\s*(.+)$")

    fun fits(plan: JSONObject?, capsules: JSONArray?): Boolean {
        val segs = plan?.optJSONArray("segmentlist") ?: return false
        val rides = rides(capsules)
        if (rides.isEmpty() || rides.size != segs.length()) return false
        for (i in rides.indices) {
            val s = segs.optJSONObject(i) ?: return false
            val name = rides[i].optString("text").trim()
            if (!sameLine(name, s.optString("bus_key_name").trim()) &&
                !sameLine(name, s.optString("busname").trim())
            ) {
                return false
            }
        }
        return true
    }

    fun build(
        plan: JSONObject?,
        capsules: JSONArray,
        card: JSONObject?,
        current: Int,
        status: String,
        live: Live?,
        fallback: Fallback?,
        exit: String,
        guide: String,
        id: String,
        walkNavi: JSONObject? = null,
    ): JSONObject {
        val fits = fits(plan, capsules)
        val segs = if (fits) plan!!.optJSONArray("segmentlist") else null
        val navi = JSONArray()
        var rideIndex = 0
        val n = capsules.length()
        for (i in 0 until n) {
            val c = capsules.optJSONObject(i) ?: continue
            val leg = if (walking(c)) {
                buildWalkLeg(c, segs, rideIndex, i == n - 1, plan)
            } else {
                val seg = segs?.optJSONObject(rideIndex)
                rideIndex++
                if (seg != null) fromPlan(seg, c) else fromCapsule(c)
            }
            leg.put("isCurrent", i == current)
            navi.put(leg)
        }
        markTransfers(navi)

        val currentLeg = navi.optJSONObject(current)
        if (currentLeg != null && TransitCodes.isBusOrSubway(currentLeg.optString("transportType"))) {
            fillLiveData(currentLeg, live, fallback, card, exit, plan != null && fits)
        } else if (currentLeg != null &&
            TransitCodes.isWalkOrBike(currentLeg.optString("transportType")) &&
            live != null &&
            live.arrivals.length() > 0
        ) {
            val nextBus = (current + 1 until navi.length())
                .asSequence()
                .mapNotNull { navi.optJSONObject(it) }
                .firstOrNull { TransitCodes.isBus(it.optString("transportType")) }
            nextBus?.optJSONObject("on_station")?.put("waitInfo", JSONObject().put("realTime", live.arrivals))
        }

        val namedExit = exit.ifEmpty { offPort(currentLeg) }
        val epoi = if (fits) plan!!.optJSONObject("epoi") else null
        val spoi = if (fits) plan!!.optJSONObject("spoi") else null
        val title = card?.optString("title")?.trim().orEmpty()
        val isLast = current == n - 1 || status == TransitCodes.ARRIVE_FINAL_DESTINATION
        val dest = epoi?.optString("name")?.trim().orEmpty()
            .ifEmpty { if (isLast) destName(title) else "" }

        val out = JSONObject()
            .put("status", status)
            .put("entityId", id)
            .put("naviInfo", navi)
            .put("originStation", spoi?.optString("name")?.trim().orEmpty())
            .put("destStation", dest)
            .put("exitName", namedExit)
            .put("guideInfo", guide)
            .put("deepLink", card?.optString("scheme").orEmpty())
            .put("offRoute", card?.optBoolean("offRoute", false) == true)
            .put("arrived", status == TransitCodes.ARRIVE_FINAL_DESTINATION)
            .put("isPublic", true)
            .put("legPercent", live?.percent ?: -1.0)

        card?.let {
            if (it.has("gpsSignalStatus")) out.put("gpsSignalStatus", it.optInt("gpsSignalStatus"))
        }
        walkNavi?.let { out.put("walkNavi", it) }
        if (fits) {
            plan!!.optString("allLength").trim().takeIf { it.isNotEmpty() }
                ?.let { out.put("totalDistance", it) }
            plan.optString("expensetime").trim().toDoubleOrNull()
                ?.let { out.put("totalDuration", it) }
            plan.optString("endfootlength").trim().takeIf { it.isNotEmpty() }
                ?.let { out.put("endFootLength", it) }
        }
        epoi?.optJSONObject("coord")?.let { c ->
            c.optString("lat").toDoubleOrNull()?.let { out.put("destLatitude", it) }
            (c.optString("lon").ifEmpty { c.optString("lng") }).toDoubleOrNull()
                ?.let { out.put("destLongitude", it) }
        }
        return out
    }

    fun rides(capsules: JSONArray?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (i in 0 until (capsules?.length() ?: 0)) {
            val c = capsules!!.optJSONObject(i) ?: continue
            if (!walking(c)) out.add(c)
        }
        return out
    }

    fun walking(c: JSONObject): Boolean =
        c.optString("icon").startsWith("bus_foot") || c.optString("capsuleType").trim() == "0"

    private fun buildWalkLeg(
        c: JSONObject,
        segs: JSONArray?,
        ride: Int,
        last: Boolean,
        plan: JSONObject?,
    ): JSONObject {
        val o = JSONObject().put("transportType", TransitCodes.WALK)
        val seg = segs?.optJSONObject(ride)
        val (length, time) = when {
            seg != null -> seg.optString("footlength") to seg.optString("foottime")
            last && segs != null -> plan!!.optString("endfootlength") to plan.optString("endfoottime")
            else -> "" to ""
        }
        val minutes = c.optString("subText").trim().toIntOrNull()
        o.put("walkingOrRideLength", length.trim())
        o.put("walkingOrRideDuration", time.trim().ifEmpty { minutes?.let { (it * 60).toString() }.orEmpty() })
        return o
    }

    private fun fromPlan(seg: JSONObject, capsule: JSONObject): JSONObject {
        val type = resolveType(capsule, seg)
        val color = seg.optString("color").trim()
            .let { if (it.isEmpty()) "" else "#" + it.removePrefix("#") }
            .ifEmpty { capsuleColor(capsule) }
        val ends = seg.optJSONObject("driver_coord_list")
        val onSrc = seg.optJSONObject("on_station")
        val offSrc = seg.optJSONObject("off_station")
        val on = JSONObject()
            .put("stationName", onSrc?.optString("name")?.trim().orEmpty())
            .put("coord", coord(ends?.optJSONObject("start")))
            .put("start_time", formatClockText(onSrc?.optString("start_time").orEmpty()))
            .put("end_time", formatClockText(onSrc?.optString("end_time").orEmpty()))
        val off = JSONObject()
            .put("stationName", offSrc?.optString("name")?.trim().orEmpty())
            .put("coord", coord(ends?.optJSONObject("end")))
            .put("port_list", ports(seg.optJSONObject("outport")))
        val via = JSONArray()
        val list = seg.optJSONArray("via_st_list")
        for (i in 0 until (list?.length() ?: 0)) {
            val v = list!!.optJSONObject(i) ?: continue
            via.put(
                JSONObject()
                    .put("name", v.optString("name").trim())
                    .put("coord", coord(v.optJSONObject("coord")))
                    .put("isTransferStation", false),
            )
        }
        val text = seg.optString("line_name_color").trim()
        return JSONObject()
            .put("transportType", type)
            .put("lineName", seg.optString("bus_key_name").trim().ifEmpty { capsule.optString("text").trim() })
            .put("lineDirection", seg.optString("directionName").trim())
            .put("lineBgColor", color)
            .put("lineTextColor", if (text.isEmpty()) "#FFFFFF" else "#" + text.removePrefix("#"))
            .put("busId", seg.optString("busid").trim())
            .put("intervalDesc", seg.optString("interval_desc").trim())
            .put("remainStations", via.length() + 1)
            .put("on_station", on)
            .put("off_station", off)
            .put("via_st_list", via)
    }

    private fun fromCapsule(c: JSONObject): JSONObject = JSONObject()
        .put("transportType", resolveType(c, null))
        .put("lineName", c.optString("text").trim())
        .put("lineDirection", "")
        .put("lineBgColor", capsuleColor(c))
        .put("lineTextColor", "#FFFFFF")
        .put("on_station", JSONObject().put("stationName", ""))
        .put("off_station", JSONObject().put("stationName", ""))
        .put("via_st_list", JSONArray())

    private fun markTransfers(navi: JSONArray) {
        for (i in 0 until navi.length()) {
            val leg = navi.optJSONObject(i) ?: continue
            if (!TransitCodes.isTransit(leg.optString("transportType"))) continue
            val hasLaterTransit = (i + 1 until navi.length()).any { k ->
                TransitCodes.isTransit(navi.optJSONObject(k)?.optString("transportType").orEmpty())
            }
            leg.optJSONObject("off_station")?.put("isTransferStation", hasLaterTransit)
        }
    }

    private fun fillLiveData(
        leg: JSONObject,
        live: Live?,
        fallback: Fallback?,
        card: JSONObject?,
        exit: String,
        planned: Boolean,
    ) {
        val on = leg.getJSONObject("on_station")
        val off = leg.getJSONObject("off_station")
        if (live != null) {
            if (live.remain >= 0) leg.put("remainStations", live.remain)
            if (live.arrivals.length() > 0) {
                on.put("waitInfo", JSONObject().put("realTime", live.arrivals))
            }
            if (on.optString("start_time").isEmpty() && live.startTime.isNotEmpty()) {
                on.put("start_time", formatClockText(live.startTime))
            }
            if (on.optString("end_time").isEmpty() && live.endTime.isNotEmpty()) {
                on.put("end_time", formatClockText(live.endTime))
            }
        }
        if (leg.optString("lineDirection").isEmpty()) {
            leg.put("lineDirection", direction(card))
        }
        if (off.optString("stationName").isEmpty()) {
            off.put("stationName", alight(card))
        }
        val ports = off.optJSONArray("port_list") ?: JSONArray().also { off.put("port_list", it) }
        if (exit.isNotEmpty() && ports.length() == 0) {
            ports.put(JSONObject().put("name", exit))
        }
        if (planned || fallback == null) return

        if (on.optString("stationName").isEmpty() && fallback.seen.isNotEmpty()) {
            on.put("stationName", fallback.seen.first())
        }
        val between = fallback.seen.drop(1).filter { it != off.optString("stationName") }
        val count = maxOf(fallback.total - 1, between.size)
        val via = JSONArray()
        for (i in 0 until count) {
            via.put(JSONObject().put("name", between.getOrElse(i) { "" }).put("isTransferStation", false))
        }
        leg.put("via_st_list", via)
    }

    private fun resolveType(c: JSONObject, seg: JSONObject?): String {
        when (c.optString("capsuleType").trim()) {
            "1" -> return TransitCodes.BUS
            "2" -> return TransitCodes.SUBWAY
        }
        when (seg?.optString("bustype")?.trim()) {
            "1" -> return TransitCodes.BUS
            "2" -> return TransitCodes.SUBWAY
        }
        val name = c.optString("text").trim()
        return if (name.endsWith("号线") || name.endsWith("线")) TransitCodes.SUBWAY else TransitCodes.BUS
    }

    private fun capsuleColor(c: JSONObject): String {
        val bg = c.optString("bgColor").trim()
        return if (bg.startsWith("#")) bg else ""
    }

    private fun ports(p: JSONObject?): JSONArray {
        val out = JSONArray()
        val name = p?.optString("name")?.trim().orEmpty()
        if (name.isEmpty()) return out
        out.put(
            JSONObject()
                .put("name", name)
                .put("shield", p!!.optString("shield").trim())
                .put("status", p.optInt("status", -1))
                .put("coord", coord(p.optJSONObject("coord"))),
        )
        return out
    }

    private fun offPort(leg: JSONObject?): String =
        leg?.optJSONObject("off_station")?.optJSONArray("port_list")
            ?.optJSONObject(0)?.optString("name")?.trim().orEmpty()

    private fun coord(c: JSONObject?): JSONObject {
        val o = JSONObject()
        c?.optString("lat")?.toDoubleOrNull()?.let { o.put("lat", it) }
        (c?.optString("lon")?.ifEmpty { null } ?: c?.optString("lng"))
            ?.toDoubleOrNull()?.let { o.put("lng", it) }
        return o
    }

    private fun direction(card: JSONObject?): String {
        val items = card?.optJSONArray("subTitleItems") ?: return ""
        for (i in 0 until items.length()) {
            val t = items.optJSONObject(i)?.optString("text")?.trim().orEmpty()
            if (t.contains("方向")) return t.trim('(', ')', '（', '）')
        }
        return ""
    }

    fun alight(card: JSONObject?): String {
        val parts = pieces(card?.optJSONArray("titleItems"))
        val sep = parts.indexOfFirst { it.contains('·') }
        if (sep >= 0) {
            val tail = parts[sep].substringAfter('·').trim()
            if (tail.isNotEmpty()) return stripStationParen(tail)
            if (sep + 1 < parts.size) return stripStationParen(parts[sep + 1])
        }
        for (p in parts) {
            if (isCount(p) || isExit(p) || ACTION_WORD.containsMatchIn(p) || p == "后") continue
            return stripStationParen(p)
        }
        return ""
    }

    fun exit(card: JSONObject?): String {
        val parts = pieces(card?.optJSONArray("titleItems"))
        return parts.firstOrNull { isExit(it) }?.trim('(', ')', '（', '）')?.trim().orEmpty()
    }

    fun sentence(card: JSONObject?): String =
        pieces(card?.optJSONArray("titleItems")).joinToString("").replace(" ", "")

    fun destName(title: String): String =
        DEST_PREFIX.find(title.trim())?.groupValues?.get(1)?.trim().orEmpty()

    private fun pieces(items: JSONArray?): List<String> {
        val out = ArrayList<String>()
        for (i in 0 until (items?.length() ?: 0)) {
            val t = items!!.optJSONObject(i)?.optString("text").orEmpty().trim()
            if (t.isNotEmpty()) out.add(t)
        }
        return out
    }

    private fun isCount(t: String): Boolean =
        t.isNotEmpty() && t.length <= 12 &&
            (t.all { it.isDigit() } || (t.contains('站') && t.any { it.isDigit() }))

    private fun isExit(t: String): Boolean =
        t.length > 2 && (t.startsWith("(") || t.startsWith("（")) &&
            (t.endsWith(")") || t.endsWith("）"))

    private fun stripStationParen(text: String): String =
        text.replace(PAREN_BLOCK, "").trim()

    fun sameLine(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return matchLineToken(b, a) || matchLineToken(a, b)
    }

    fun formatClockText(raw: String): String {
        val s = raw.trim()
        return if (s.length == 4 && s.all { it.isDigit() }) "${s.substring(0, 2)}:${s.substring(2)}" else s
    }

    /**
     * 解析高德 `type 25` 公交实时班次状态（兼容新版 `new_doc.main_title`/`sub_title`），
     * 并过滤 `"400"` 等纯数字接口状态码。
     */
    fun extractBusRealtime(
        trip: JSONObject,
        busObj: JSONObject,
        fallbackExtend: JSONObject? = null,
    ): Pair<String, String> {
        val doc = trip.optJSONObject("new_doc") ?: fallbackExtend
        val rawWords = trip.optString("grade_words").trim()
        val rawStatus = busObj.optString("sub_status").trim()
        val main = rawWords
            .ifEmpty { doc?.optString("main_title")?.trim().orEmpty() }
            .ifEmpty { if (rawStatus.isNotEmpty() && !rawStatus.all { it.isDigit() }) rawStatus else "" }
        val stationLeft = trip.optString("station_left").trim().ifEmpty { busObj.optString("station_left").trim() }
        val leftLabel = when {
            stationLeft.isEmpty() -> ""
            stationLeft == "0" -> "已进站"
            else -> "距${stationLeft}站"
        }
        val subTitle = doc?.optString("sub_title")?.trim().orEmpty()
        val tip = when {
            leftLabel.isNotEmpty() && subTitle.isNotEmpty() && !subTitle.contains("站") -> "$leftLabel · $subTitle"
            leftLabel.isNotEmpty() -> leftLabel
            else -> subTitle
        }
        return main to tip
    }

    private fun matchLineToken(text: String, token: String): Boolean {
        var at = text.indexOf(token)
        while (at >= 0) {
            val end = at + token.length
            val beforeOk = at == 0 || !text[at - 1].isDigit()
            val afterOk = end >= text.length || !text[end].isDigit()
            if (beforeOk && afterOk) return true
            at = text.indexOf(token, at + 1)
        }
        return false
    }
}
