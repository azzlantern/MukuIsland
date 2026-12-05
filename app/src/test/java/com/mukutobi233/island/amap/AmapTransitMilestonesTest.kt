package com.mukutobi233.island.amap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmapTransitMilestonesTest {

    @Test
    fun `riding progression transitions waiting current next and near destination`() {
        val m = AmapTransitMilestones { 300_000L }
        m.moveTo(at = 1, legs = 3, now = 1_000L, walking = { it != 1 }, subway = { it == 1 })

        // 刚进站全站点在前方 -> WAITING
        m.observe(remain = 3, total = 3, stop = "西直门", now = 1_000L)
        assertEquals(TransitCodes.WAITING, m.rideStatus(3, last = false, over = false, named = true, now = 1_000L).status)

        // 发车减1站 -> 30s 内为当前站，之后为下一站
        m.observe(remain = 2, total = 3, stop = "车公庄", now = 10_000L)
        val dwellStep = m.rideStatus(2, last = false, over = false, named = true, now = 15_000L)
        assertEquals(TransitCodes.ARRIVE_COMMON_STATION, dwellStep.status)
        assertEquals(40_000L, dwellStep.wakeAt)

        val nextStep = m.rideStatus(2, last = false, over = false, named = true, now = 41_000L)
        assertEquals(TransitCodes.NEXT_STATION, nextStep.status)

        // 余1站且过驻留 -> 下一站即终点
        m.observe(remain = 1, total = 3, stop = "阜成门", now = 50_000L)
        val destStep = m.rideStatus(1, last = false, over = false, named = true, now = 85_000L)
        assertEquals(TransitCodes.NEXT_DESTINATION, destStep.status)
    }

    @Test
    fun `subway exit hold clears immediately on NFC exited signal`() {
        var configuredTimeout = 180_000L
        val m = AmapTransitMilestones { configuredTimeout }

        m.moveTo(at = 0, legs = 2, now = 1_000L, walking = { it == 1 }, subway = { it == 0 })
        m.moveTo(at = 1, legs = 2, now = 2_000L, walking = { it == 1 }, subway = { it == 0 })

        val hold = m.held(now = 60_000L, walkIslandUp = false)
        assertNotNull(hold)
        assertTrue(hold!!.subwayExit)
        assertEquals(182_000L, hold.until)

        // NFC 扣费触发出站秒消
        assertTrue(m.exited())
        assertNull(m.held(now = 61_000L, walkIslandUp = false))
        assertFalse(m.exited())
    }

    @Test
    fun `bus leaving origin stop triggers departed state before remain drops`() {
        val m = AmapTransitMilestones()
        m.moveTo(at = 0, legs = 1, now = 1_000L, walking = { false }, subway = { false })

        // 仍在起点站芙蓉桥 -> WAITING
        m.observe(remain = 10, total = 10, stop = "芙蓉桥", now = 2_000L, originStop = "芙蓉桥")
        assertEquals(TransitCodes.WAITING, m.rideStatus(10, last = true, over = false, named = true, now = 2_000L).status)

        // 站点名推进到游仙保险公司（即使 remain 暂未减 1）-> 先进入 30s 当前站驻留，过驻留后切为下一站
        m.observe(remain = 10, total = 10, stop = "游仙保险公司", now = 40_000L, originStop = "芙蓉桥")
        assertEquals(TransitCodes.ARRIVE_COMMON_STATION, m.rideStatus(10, last = true, over = false, named = true, now = 40_000L).status)
        assertEquals(TransitCodes.NEXT_STATION, m.rideStatus(10, last = true, over = false, named = true, now = 71_000L).status)
    }
}
