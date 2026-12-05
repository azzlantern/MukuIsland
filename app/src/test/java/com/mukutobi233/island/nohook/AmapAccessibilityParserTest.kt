package com.mukutobi233.island.nohook

import com.mukutobi233.island.amap.AmapTransitCard
import com.mukutobi233.island.amap.TransitCodes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmapAccessibilityParserTest {

    @Test
    fun `parses real amap bus detail screen during active navigation`() {
        val state = AmapNotificationParser.SessionState()
        val lines = listOf(
            "公交详情页面",
            "44分钟",
            "上车站金菊街",
            "金菊街",
            "12路富乐山九洲国际酒店方向",
            "12路",
            "富乐山九洲国际酒店方向",
            "发车时刻表",
            "下1辆 6分钟·4站,",
            "下 1 辆",
            "6分钟·4站",
            "8站15分钟",
            "8站",
            "(15分钟)",
            "下车站东街",
            "东街",
            "12路转46路",
            "46路",
            "师范学院下车",
            "<font color=\"@Color_Text_L2\"><font color=@Color_Text_Brand>师范学院</font>下车</font>",
            "结束导航",
        )

        val res = AmapAccessibilityParser.parse(lines, state, nowMs = 50_000L)
        assertTrue(res is AmapAccessibilityParser.ScreenResult.TransitUpdate)
        val update = res as AmapAccessibilityParser.ScreenResult.TransitUpdate
        assertEquals(TransitCodes.WAITING, update.status)
        assertEquals(false, update.isSubway)

        val trip = AmapTransitCard.Trip.parse(JSONObject(update.json))
        assertEquals("金菊街", trip.originStation)
        assertEquals("东街", trip.destStation)
        assertEquals(2, trip.navi.size)
        assertEquals("12路", trip.current?.lineName)
        assertEquals("46路", trip.navi[1].lineName)

        val card = AmapTransitCard.of(trip)!!
        assertEquals(AmapTransitCard.Card.KIND_WAITING, card.kind)
        assertEquals("金菊街", card.primary)
        assertEquals("6分钟", card.rightWhite)
        assertEquals("往富乐山九洲国际酒店", card.leftWhite)
        assertEquals("距4站 · 东街换46路", card.waiting!!.first().realtime2)

        // 随后切到后台后高德补发标准播报通知时，应保留金菊街/12路/富乐山九洲国际酒店上下文
        val notif = AmapNotificationParser.parseAmap(
            AmapNotificationParser.NotifSnapshot(
                id = 1147543813,
                title = "即将到达东街",
                text = "乘坐12路,还有1站下车",
                postedAt = 60_000L,
            ),
            state,
        ) as AmapNotificationParser.ParseResult.TransitEntity
        val notifCard = AmapTransitCard.of(AmapTransitCard.Trip.parse(JSONObject(notif.json)))!!
        assertEquals(TransitCodes.NEXT_DESTINATION, notif.status)
        assertEquals("准备下车", notifCard.leftWhite)
        assertEquals("东街", notifCard.rightWhite)
        assertEquals(listOf("金菊街", "东街"), notifCard.stations?.map { it.name })
    }

    @Test
    fun `ignores bus route detail before user starts navigation and emits NavEnded when ended`() {
        val state = AmapNotificationParser.SessionState()
        val unstarted = listOf(
            "公交详情页面",
            "上车站金菊街",
            "12路富乐山九洲国际酒店方向",
            "下车站东街",
            "开始导航，开启下车提醒",
            "开始导航",
        )
        val res = AmapAccessibilityParser.parse(unstarted, state)
        assertEquals(AmapAccessibilityParser.ScreenResult.NavEndedOnDetails, res)
    }

    @Test
    fun `parses real amap chengdu subway folded detail screen without subway prefix`() {
        val state = AmapNotificationParser.SessionState()
        val lines = listOf(
            "公交详情页面",
            "1小时7分",
            "上车站成都东客站",
            "成都东客站",
            "7号线内环大观方向",
            "7号线内环",
            "大观方向",
            "到站时刻表",
            "行程剩1小时3分",
            "13:43 到达",
            "7号线内环转10号线",
            "10号线",
            "<font color=@Color_Text_Brand>9站</font>后后 太平园换乘 10号线(新平(宝墩)方向)",
            "<font color=\"@Color_Text_L2\"><font color=@Color_Text_Brand>9站</font>后</font><font color=\"@Color_Text_L4\"> · </font><font color=\"@Color_Text_L2\"><font color=@Color_Text_Brand>太平园</font>换乘</font><font color=\"@Color_Text_L4\"> · </font><font color=\"@Color_Text_L2\">10号线(新平(宝墩)方向)</font>",
            "结束导航",
        )
        val res = AmapAccessibilityParser.parse(lines, state, nowMs = 90_000L)
        assertTrue(res is AmapAccessibilityParser.ScreenResult.TransitUpdate)
        val update = res as AmapAccessibilityParser.ScreenResult.TransitUpdate
        assertEquals(TransitCodes.WAITING, update.status)
        assertEquals(true, update.isSubway)

        val trip = AmapTransitCard.Trip.parse(JSONObject(update.json))
        assertEquals("成都东客站", trip.originStation)
        assertEquals("太平园", trip.destStation)
        assertEquals("7号线内环", trip.current?.lineName)
        assertEquals("10号线", trip.navi[1].lineName)
        assertEquals(63, trip.remainMinutes)
        assertEquals("13:43", trip.arrivalClock)

        val card = AmapTransitCard.of(trip)!!
        assertEquals("7", card.leftLine)
        assertEquals("往大观", card.leftWhite)
        assertEquals("候车中", card.rightWhite)
        assertEquals("成都东客站", card.primary)
        assertEquals("9站 · 太平园换10号线 · 13:43到达", card.waiting!!.first().realtime2)
    }

    @Test
    fun `parses subway navigation detail with exit port`() {
        val state = AmapNotificationParser.SessionState()
        val lines = listOf(
            "公交详情页面",
            "上车站西直门",
            "地铁2号线外环方向",
            "下车站复兴门",
            "地铁2号线转地铁1号线",
            "B口出站",
            "天安门东下车",
            "结束导航",
        )
        val res = AmapAccessibilityParser.parse(lines, state, nowMs = 80_000L)
        assertTrue(res is AmapAccessibilityParser.ScreenResult.TransitUpdate)
        val update = res as AmapAccessibilityParser.ScreenResult.TransitUpdate
        assertEquals(true, update.isSubway)
        val card = AmapTransitCard.of(AmapTransitCard.Trip.parse(JSONObject(update.json)))
        assertNotNull(card)
        assertEquals("西直门", card!!.primary)
        assertEquals("地铁2号线", card.line)
    }
}
