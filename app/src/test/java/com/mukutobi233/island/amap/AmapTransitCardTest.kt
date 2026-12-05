package com.mukutobi233.island.amap

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmapTransitCardTest {

    @Test
    fun `riding sample produces 3-node overview with transfer badge and eta estimate`() {
        val trip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_METRO_RIDING))
        val fixedNow = 1_700_000_000_000L
        val card = AmapTransitCard.of(trip, nowMs = fixedNow)
        assertNotNull(card)
        card!!
        assertEquals(AmapTransitCard.Card.KIND_RIDING, card.kind)
        assertEquals("下一站", card.leftWhite)
        assertEquals("地铁2号线", card.line)
        assertEquals("2号线", AmapTransitCard.compactHeaderChip(card.line, card.type))
        assertTrue(card.etaTimeText.startsWith("约"))
        assertTrue(card.secondary.contains("到达"))
        val stations = card.stations
        assertNotNull(stations)
        assertEquals(3, stations!!.size)
        assertEquals("1", stations[2].badge)
    }

    @Test
    fun `first stop trip keeps all 3 station nodes for 1-to-1 alignment`() {
        val firstStopJson = JSONObject(TransitSamples.DEMO_METRO_RIDING).apply {
            val leg = getJSONArray("naviInfo").getJSONObject(0)
            // 窗口首节点改为与上车站一致，仍保留左中右 3 个站点与进度点 1 对 1 对齐
            leg.getJSONArray("via_st_list").getJSONObject(0).put("name", "西直门")
        }
        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(firstStopJson))!!
        assertEquals(3, card.stations?.size)
        assertEquals("西直门", card.stations?.get(0)?.name)
    }

    @Test
    fun `subway arrival places exit chip in capsule left and secondaryLine`() {
        val trip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_ARRIVAL))
        val card = AmapTransitCard.of(trip)!!
        assertEquals(AmapTransitCard.Card.KIND_ARRIVAL, card.kind)
        assertEquals("B口", card.leftLine)
        assertEquals("B口", card.secondaryLine)
        assertEquals("天安门东", card.primary)
        assertTrue(card.arrivalArt)
    }

    @Test
    fun `passive walk keeps walk button without payment clutter`() {
        val trip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_WALK))
        val card = AmapTransitCard.of(trip)!!
        assertEquals(AmapTransitCard.Card.KIND_WALK, card.kind)
        assertEquals("步行导航", card.button)
        assertEquals("步行至天安门东(B口)", card.lockTitle)
        assertEquals(12, card.progress)
        assertEquals("我的位置", card.progressFrom)
        assertEquals("天安门东(B口)", card.progressTo)
    }

    @Test
    fun `entity fits and builds from plan and capsules`() {
        val caps = JSONArray()
            .put(JSONObject().put("capsuleType", "0").put("icon", "bus_foot_1").put("subText", "5"))
            .put(JSONObject().put("capsuleType", "2").put("text", "2号线").put("bgColor", "#004B87"))

        val plan = JSONObject()
            .put("allLength", "3200")
            .put("expensetime", "900")
            .put("spoi", JSONObject().put("name", "西直门"))
            .put("epoi", JSONObject().put("name", "复兴门"))
            .put(
                "segmentlist",
                JSONArray().put(
                    JSONObject()
                        .put("bus_key_name", "地铁2号线")
                        .put("bustype", "2")
                        .put("color", "004B87")
                        .put("directionName", "外环")
                        .put("footlength", "300")
                        .put("foottime", "240")
                        .put("on_station", JSONObject().put("name", "西直门"))
                        .put("off_station", JSONObject().put("name", "复兴门"))
                        .put("outport", JSONObject().put("name", "B口"))
                        .put("via_st_list", JSONArray().put(JSONObject().put("name", "车公庄"))),
                ),
            )

        assertTrue(AmapTransitEntity.fits(plan, caps))
        val built = AmapTransitEntity.build(
            plan = plan,
            capsules = caps,
            card = null,
            current = 1,
            status = TransitCodes.NEXT_STATION,
            live = AmapTransitEntity.Live(1, 0.5, "车公庄", JSONArray()),
            fallback = null,
            exit = "B口",
            guide = "1站 后 复兴门",
            id = "test-id",
        )
        val parsed = AmapTransitCard.Trip.parse(built)
        assertEquals("复兴门", parsed.destStation)
        assertEquals("B口", parsed.exitName)
        assertEquals(2, parsed.navi.size)
        assertEquals("地铁2号线", parsed.current?.lineName)
    }

    @Test
    fun `amap 17_05 bus new_doc main_title avoids exposing sub_status 400`() {
        val busJson = JSONObject().put("sub_status", "400")
        val tripJson = JSONObject().put(
            "new_doc",
            JSONObject()
                .put("main_title", "不在运营时间")
                .put("sub_title", "下一班发车时间06:20"),
        )
        val (main, tip) = AmapTransitEntity.extractBusRealtime(tripJson, busJson)
        assertEquals("不在运营时间", main)
        assertEquals("下一班发车时间06:20", tip)
    }

    @Test
    fun `single realtime wait preserves orderTip instead of generic fallback`() {
        val waitingJson = JSONObject(TransitSamples.DEMO_WAITING).apply {
            val leg = getJSONArray("naviInfo").getJSONObject(0)
            val rt = leg.getJSONObject("on_station").getJSONObject("waitInfo").getJSONArray("realTime")
            rt.getJSONObject(0).put("mainTitle", "不在运营时间").put("orderTiptext", "下一班发车时间06:20")
            while (rt.length() > 1) rt.remove(1)
        }
        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(waitingJson))!!
        val wait = card.waiting!!.first()
        assertEquals("不在运营时间", wait.realtime1)
        assertEquals("下一班发车时间06:20", wait.realtime2)
    }

    @Test
    fun `bus waiting retains capsule direction, left stops chip, and second bus arrival`() {
        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_WAITING)))!!
        assertEquals(AmapTransitCard.Card.KIND_WAITING, card.kind)
        assertEquals("往南湖汽车站", card.leftWhite)
        assertEquals("3分钟", card.rightWhite)
        assertEquals("2站", card.rightGray)
        val wait = card.waiting!!.first()
        assertEquals("3分钟", wait.realtime1)
        assertEquals("距2站 · 下班 距5站 8分钟", wait.realtime2)
        assertEquals(2, card.stations?.size)
        assertEquals("来车·距2站", card.stations!![0].name)
        assertEquals("芙蓉桥", card.stations!![1].name)
        assertTrue(card.waitBusRatio > 0.5f)
    }

    @Test
    fun `walk before bus carries next bus realtime arrival hint`() {
        val busLeg = JSONObject(TransitSamples.DEMO_BUS_WAITING)
            .getJSONArray("naviInfo").getJSONObject(0)
            .put("isCurrent", false)
        val built = AmapTransitEntity.build(
            plan = null,
            capsules = JSONArray()
                .put(JSONObject().put("capsuleType", "0").put("icon", "bus_foot_1").put("subText", "5"))
                .put(JSONObject().put("capsuleType", "1").put("text", "56路").put("bgColor", "#4A86FF")),
            card = JSONObject().put("title", "步行至芙蓉桥"),
            current = 0,
            status = "",
            live = AmapTransitEntity.Live(
                remain = -1,
                percent = -1.0,
                curStop = "",
                arrivals = busLeg.getJSONObject("on_station").getJSONObject("waitInfo").getJSONArray("realTime"),
            ),
            fallback = null,
            exit = "",
            guide = "",
            id = "walk-bus",
        )
        // build() without plan has capsule-derived onName empty; ensure realTime on next bus is injected & read cleanly
        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(built))!!
        assertEquals(AmapTransitCard.Card.KIND_WALK, card.kind)
        assertEquals("56路 3分钟(距2站)", card.secondaryLine)
        assertTrue(card.lockSubtitle.contains("56路 3分钟(距2站)"))
    }

    @Test
    fun `bus last stop uses prepare-alight cue and post-bus walk hint`() {
        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_LAST_STOP)))!!
        assertEquals(AmapTransitCard.Card.KIND_RIDING, card.kind)
        assertEquals("准备下车", card.leftWhite)
        assertEquals("海赋长兴", card.rightWhite)
        assertEquals("准备下车 海赋长兴", card.primary)
        assertEquals("下车步行260米 至终点", card.secondary)
    }
}
