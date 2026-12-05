package com.mukutobi233.island.amap

import java.util.Locale

/**
 * ColorOS / 高德公交地铁统一协议常量与纯 Kotlin 色彩/坐标工具（无 Android 框架依赖，便于 JVM 单元测试）。
 */
internal object TransitCodes {
    const val ARRIVE_ORIGIN_NEARBY = "1"
    const val WAITING = "2"
    const val NEXT_STATION = "3"
    const val NEXT_DESTINATION = "4"
    const val ARRIVE_COMMON_STATION = "5"
    const val ARRIVE_TRANSFER_STATION = "6"
    const val ARRIVE_LINE_DESTINATION = "7"
    const val ARRIVE_FINAL_DESTINATION = "8"
    const val END_NAVI_IN_APP = "9"
    const val NOT_ON_WAY = "10"

    const val WALK = "0"
    const val BUS = "1"
    const val SUBWAY = "2"
    const val FERRY = "12"
    const val CABLE_CAR = "13"
    const val TAXI = "100"
    const val BIKE = "102"

    const val DEFAULT_COLOR = "#4A86FF"
    const val DEFAULT_COLOR_INT = 0xFF4A86FF.toInt()
    const val WHITE_INT = 0xFFFFFFFF.toInt()

    private val NFC_FARE_REGEX = Regex("(.+) -> (.+)[：:].*元")

    /** 解析小米智能卡出站扣费通知文本，匹配 `<进站> -> <出站>：X元` 并返回航段摘要。 */
    fun parseNfcExitRoute(text: String?): String? {
        val m = text?.trim()?.let { NFC_FARE_REGEX.find(it) } ?: return null
        val (from, to) = m.destructured
        return "${from.trim()} -> ${to.trim()}"
    }

    fun isKnownTransport(t: String?): Boolean = when (t.orEmpty().trim()) {
        WALK, BUS, SUBWAY, FERRY, CABLE_CAR, TAXI, BIKE -> true
        else -> false
    }

    fun isBus(t: String?): Boolean = t.orEmpty().trim() == BUS

    fun isSubway(t: String?): Boolean = t.orEmpty().trim() == SUBWAY

    fun isBusOrSubway(t: String?): Boolean = isBus(t) || isSubway(t)

    fun isTransit(t: String?): Boolean = when (t.orEmpty().trim()) {
        BUS, SUBWAY, FERRY, CABLE_CAR -> true
        else -> false
    }

    fun isWalkOrBike(t: String?): Boolean = when (t.orEmpty().trim()) {
        WALK, BIKE -> true
        else -> false
    }

    fun isValidCoord(lat: Double, lng: Double): Boolean =
        !(lat == 0.0 && lng == 0.0) && lat in -90.0..90.0 && lng in -180.0..180.0

    fun parseColor(raw: String?, fallback: Int = DEFAULT_COLOR_INT): Int {
        val v = raw.orEmpty().trim().removePrefix("#")
        if (v.length != 6 && v.length != 8) return fallback
        return try {
            val parsed = v.toLong(16)
            if (v.length == 6) (0xFF000000L or parsed).toInt() else parsed.toInt()
        } catch (_: NumberFormatException) {
            fallback
        }
    }

    fun toHex(color: Int): String =
        String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

    fun blendColor(fg: Int, bg: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = (((fg ushr 24) and 0xFF) * inv + ((bg ushr 24) and 0xFF) * t).toInt()
        val r = (((fg ushr 16) and 0xFF) * inv + ((bg ushr 16) and 0xFF) * t).toInt()
        val g = (((fg ushr 8) and 0xFF) * inv + ((bg ushr 8) and 0xFF) * t).toInt()
        val b = ((fg and 0xFF) * inv + (bg and 0xFF) * t).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
