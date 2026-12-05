package com.mukutobi233.island.nohook

import com.mukutobi233.island.amap.AmapTransitCard
import com.mukutobi233.island.amap.TransitCodes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmapNotificationParserTest {

    @Test
    fun `parses real amap 56 bus boarding notification into waiting card`() {
        val state = AmapNotificationParser.SessionState()
        val snap = AmapNotificationParser.NotifSnapshot(
            id = 1099665223,
            channel = "COMMON_CHANNEL_ID",
            title = "到达芙蓉桥",
            text = "请乘坐56路,开往南湖汽车站方向,在海赋长兴下车",
            postedAt = 10_000L,
        )
        val res = AmapNotificationParser.parseAmap(snap, state)
        assertTrue(res is AmapNotificationParser.ParseResult.TransitEntity)
        val entity = res as AmapNotificationParser.ParseResult.TransitEntity
        assertEquals(TransitCodes.WAITING, entity.status)
        assertEquals(false, entity.isSubway)

        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(JSONObject(entity.json)))
        assertNotNull(card)
        card!!
        assertEquals(AmapTransitCard.Card.KIND_WAITING, card.kind)
        assertEquals("芙蓉桥", card.primary)
        assertEquals("56路", card.line)
        assertEquals("往南湖汽车站", card.direction)
        assertEquals("请乘56路 · 海赋长兴下车", card.waiting!!.first().realtime2)
    }

    @Test
    fun `parses subway near destination notification and retains context across followups`() {
        val state = AmapNotificationParser.SessionState()
        val first = AmapNotificationParser.parseAmap(
            AmapNotificationParser.NotifSnapshot(
                title = "即将到达天安门东(B口)",
                text = "乘坐地铁1号线,还有1站下车",
                postedAt = 20_000L,
            ),
            state,
        ) as AmapNotificationParser.ParseResult.TransitEntity

        assertEquals(TransitCodes.NEXT_DESTINATION, first.status)
        assertTrue(first.isSubway)
        val trip = AmapTransitCard.Trip.parse(JSONObject(first.json))
        assertEquals("天安门东", trip.destStation)
        assertEquals("天安门东", trip.current?.offName)
        assertEquals("", trip.current?.onName)
        assertEquals("B口", trip.exitName)
        assertEquals(1, trip.current?.remain)
        val card = AmapTransitCard.of(trip)!!
        assertEquals("下一站 天安门东", card.primary)
        assertEquals("1站 天安门东下车", card.secondary)
        assertEquals(listOf("天安门东"), card.stations?.map { it.name })

        // 下一条通知未重复携带线路名，应自动继承地铁1号线上下文
        val followup = AmapNotificationParser.parseAmap(
            AmapNotificationParser.NotifSnapshot(
                title = "已到达天安门东",
                text = "请从B口出站",
                postedAt = 25_000L,
            ),
            state,
        ) as AmapNotificationParser.ParseResult.TransitEntity
        assertEquals(TransitCodes.ARRIVE_LINE_DESTINATION, followup.status)
        assertTrue(followup.summary.contains("地铁1号线"))
    }

    @Test
    fun `route keepalive notification does not overwrite trip state`() {
        val state = AmapNotificationParser.SessionState().apply { lineName = "56路" }
        val res = AmapNotificationParser.parseAmap(
            AmapNotificationParser.NotifSnapshot(
                id = 10000,
                channel = "ROUTE_CHANNEL_ID",
                title = "高德地图持续为您提供公交语音导航服务",
                text = "下车提醒将在后台为您服务",
                postedAt = 30_000L,
            ),
            state,
        )
        assertEquals(AmapNotificationParser.ParseResult.KeepAlive, res)
        assertEquals("56路", state.lineName)
    }

    @Test
    fun `parses xiaomi smart card nfc exit route for instant dismissal`() {
        assertEquals("西直门 -> 天安门东", TransitCodes.parseNfcExitRoute("西直门 -> 天安门东：4.00元"))
        assertEquals("天安门东 -> 复兴门", TransitCodes.parseNfcExitRoute("天安门东 -> 复兴门: 3元"))
    }
}
