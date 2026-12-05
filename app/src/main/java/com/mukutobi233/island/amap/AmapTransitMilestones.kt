package com.mukutobi233.island.amap

/**
 * 纯 Kotlin 的公交/地铁行程里程碑状态机（无 Android 依赖，可直接在 JVM 单元测试）。
 *
 * 从高德当前腿索引与剩余站数变化推导 ColorOS 17 对应的 `status`（2~7），并负责：
 * - 刚经过站点的 [DWELL_MS] 驻留（「当前站」->「下一站」）；
 * - 离站切换下一段时对上一段乘车卡的短时保留（普通/换乘保留 [DWELL_MS]，地铁终点默认保留 [DEFAULT_SUBWAY_EXIT_MS]）；
 * - NFC 扣费通知或步行导航接管后立刻提前结束地铁出站停留（[exited]）。
 */
internal class AmapTransitMilestones(
    private val subwayExitTimeoutProvider: () -> Long = { DEFAULT_SUBWAY_EXIT_MS },
) {
    class Hold(
        val leg: Int,
        val status: String,
        val until: Long,
        val subwayExit: Boolean,
    )

    class Step(
        val leg: Int,
        val status: String,
        val held: Boolean,
        val wakeAt: Long,
    )

    var legAt: Int = -1
        private set

    var hold: Hold? = null
        private set

    var boardRemain: Int = 0
        private set

    val seen = ArrayList<String>()

    var scale: Double = 1.0

    private var lastRemain = -1
    private var departed = false
    private var stopAt = 0L

    val counted: Boolean
        get() = lastRemain >= 0

    fun reset() {
        legAt = -1
        hold = null
        newLeg()
    }

    private fun newLeg() {
        lastRemain = -1
        boardRemain = 0
        departed = false
        stopAt = 0L
        seen.clear()
    }

    fun moveTo(
        at: Int,
        legs: Int,
        now: Long,
        walking: (Int) -> Boolean,
        subway: (Int) -> Boolean,
    ) {
        if (legAt >= 0 && at > legAt && !walking(legAt)) {
            val hasLaterRide = (legAt + 1 until legs).any { !walking(it) }
            hold = when {
                hasLaterRide -> Hold(
                    leg = legAt,
                    status = TransitCodes.ARRIVE_TRANSFER_STATION,
                    until = now + dwellMs(),
                    subwayExit = false,
                )

                subway(legAt) -> Hold(
                    leg = legAt,
                    status = TransitCodes.ARRIVE_LINE_DESTINATION,
                    until = now + (subwayExitTimeoutProvider() * scale).toLong(),
                    subwayExit = true,
                )

                else -> Hold(
                    leg = legAt,
                    status = TransitCodes.ARRIVE_LINE_DESTINATION,
                    until = now + dwellMs(),
                    subwayExit = false,
                )
            }
        }
        if (at != legAt) newLeg()
        legAt = at
    }

    fun held(now: Long, walkIslandUp: Boolean): Hold? {
        val h = hold ?: return null
        if (now < h.until && !(h.subwayExit && walkIslandUp)) return h
        hold = null
        return null
    }

    /** 检测到 NFC 出站扣费通知时调用，立即结束地铁出站保留态。 */
    fun exited(): Boolean {
        if (hold?.subwayExit != true) return false
        hold = null
        return true
    }

    fun observe(remain: Int, total: Int, stop: String, now: Long, originStop: String = "") {
        val leftOrigin = originStop.isNotEmpty() && stop.isNotEmpty() && stop != originStop
        if (lastRemain < 0) {
            departed = (total > 0 && remain < total) || leftOrigin
            boardRemain = remain
        } else if (remain < lastRemain) {
            departed = true
            stopAt = now
        } else if (remain > lastRemain) {
            if (total > 0) departed = remain < total
            if (remain > boardRemain) boardRemain = remain
        } else if (!departed && leftOrigin) {
            departed = true
            stopAt = now
        }
        lastRemain = remain
        if (stop.isNotEmpty() && seen.lastOrNull() != stop) {
            seen.add(stop)
        }
    }

    fun rideStatus(
        remain: Int,
        last: Boolean,
        over: Boolean,
        named: Boolean,
        now: Long,
    ): Step {
        val status = when {
            last && (remain <= 0 || over) -> TransitCodes.ARRIVE_LINE_DESTINATION
            !departed -> TransitCodes.WAITING
            now - stopAt < dwellMs() -> return Step(
                leg = legAt,
                status = TransitCodes.ARRIVE_COMMON_STATION,
                held = false,
                wakeAt = stopAt + dwellMs(),
            )

            remain <= 1 -> TransitCodes.NEXT_DESTINATION
            !named && seen.size >= 2 -> TransitCodes.ARRIVE_COMMON_STATION
            else -> TransitCodes.NEXT_STATION
        }
        return Step(legAt, status, held = false, wakeAt = 0L)
    }

    private fun dwellMs(): Long = (DWELL_MS * scale).toLong()

    companion object {
        const val DWELL_MS = 30_000L
        const val DEFAULT_SUBWAY_EXIT_MS = 300_000L
    }
}
