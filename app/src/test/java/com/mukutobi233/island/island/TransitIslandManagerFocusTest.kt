package com.mukutobi233.island.island

import com.mukutobi233.island.amap.AmapTransitCard
import com.mukutobi233.island.amap.TransitSamples
import com.mukutobi233.island.prefs.CardRenderMode
import com.mukutobi233.island.prefs.TransitConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitIslandManagerFocusTest {

    @Test
    fun `custom hyper mode degrades to system template when hook is inactive`() {
        assertEquals(
            CardRenderMode.SYSTEM_TEMPLATE,
            TransitIslandManager.resolveEffectiveRenderMode(CardRenderMode.CUSTOM_HYPER, customHookActive = false),
        )
        assertEquals(
            CardRenderMode.CUSTOM_HYPER,
            TransitIslandManager.resolveEffectiveRenderMode(CardRenderMode.CUSTOM_HYPER, customHookActive = true),
        )
        assertEquals(
            CardRenderMode.SYSTEM_TEMPLATE,
            TransitIslandManager.resolveEffectiveRenderMode(CardRenderMode.SYSTEM_TEMPLATE, customHookActive = true),
        )
    }

    @Test
    fun `standard focus json populates business field and qr action when eligible`() {
        val waitTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_WAITING))
        val waitCard = AmapTransitCard.of(waitTrip)!!
        val cfg = TransitConfig(cardRenderMode = CardRenderMode.SYSTEM_TEMPLATE, showQrShortcut = true)

        assertTrue(TransitIslandManager.isQrShortcutEligible(waitTrip, waitCard))
        val waitJson = TransitIslandManager.buildFocusParamJson(
            trip = waitTrip,
            c = waitCard,
            cfg = cfg,
            title = waitCard.lockTitle,
            content = waitCard.lockSubtitle,
            lineRow = waitCard.line,
            milestone = true,
            shouldFloat = false,
        )
        assertEquals("transit", waitJson.getString("business"))
        val waitActions = waitJson.optJSONArray("actions")
        assertNotNull(waitActions)
        assertEquals(1, waitActions!!.length())
        assertEquals("miui.focus.action_qr", waitActions.getJSONObject(0).getString("action"))
        assertEquals("乘车码", waitActions.getJSONObject(0).getString("actionTitle"))

        // 乘车码开关关闭时不得生成 Action
        val noQrJson = TransitIslandManager.buildFocusParamJson(
            trip = waitTrip,
            c = waitCard,
            cfg = cfg.copy(showQrShortcut = false),
            title = waitCard.lockTitle,
            content = waitCard.lockSubtitle,
            lineRow = waitCard.line,
            milestone = false,
            shouldFloat = false,
        )
        assertFalse(noQrJson.has("actions"))

        // 到站出站态与最后一段末站接近出站态同样具备乘车码 Action，中途跨线乘车态不展示
        val arrivalTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_ARRIVAL))
        val arrivalCard = AmapTransitCard.of(arrivalTrip)!!
        assertTrue(TransitIslandManager.isQrShortcutEligible(arrivalTrip, arrivalCard))

        val busLastTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_LAST_STOP))
        val busLastCard = AmapTransitCard.of(busLastTrip)!!
        assertTrue(TransitIslandManager.isQrShortcutEligible(busLastTrip, busLastCard))

        val midRideTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_METRO_RIDING))
        val midRideCard = AmapTransitCard.of(midRideTrip)!!
        assertFalse(TransitIslandManager.isQrShortcutEligible(midRideTrip, midRideCard))
    }

    @Test
    fun `walk action takes precedence and avoids duplicate action buttons`() {
        val walkTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_WALK))
        val walkCard = AmapTransitCard.of(walkTrip)!!
        val cfg = TransitConfig(showWalkButton = true, showQrShortcut = true)
        val walkJson = TransitIslandManager.buildFocusParamJson(
            trip = walkTrip,
            c = walkCard,
            cfg = cfg,
            title = walkCard.lockTitle,
            content = walkCard.lockSubtitle,
            lineRow = walkCard.progressFrom,
            milestone = true,
            shouldFloat = false,
        )
        assertEquals("navigation", walkJson.getString("business"))
        val actions = walkJson.optJSONArray("actions")
        assertNotNull(actions)
        assertEquals(1, actions!!.length())
        assertEquals("miui.focus.action_mi_walk", actions.getJSONObject(0).getString("action"))
    }

    @Test
    fun `bus waiting standard template builds live progressInfo from distance and minutes`() {
        val busWaitTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_WAITING))
        val busWaitCard = AmapTransitCard.of(busWaitTrip)!!
        assertEquals(60, TransitIslandManager.resolveBusWaitProgressPercent(busWaitCard))

        val waitJson = TransitIslandManager.buildFocusParamJson(
            trip = busWaitTrip,
            c = busWaitCard,
            cfg = TransitConfig(cardRenderMode = CardRenderMode.SYSTEM_TEMPLATE, showQrShortcut = true),
            title = busWaitCard.primary,
            content = busWaitCard.waiting?.firstOrNull()?.realtime1.orEmpty(),
            lineRow = busWaitCard.waiting?.firstOrNull()?.direction.orEmpty(),
            milestone = true,
            shouldFloat = false,
        )
        val progress = waitJson.optJSONObject("progressInfo")
        assertNotNull(progress)
        assertEquals(60, progress!!.getInt("progress"))
        assertEquals("#4A86FF", progress.getString("colorProgress"))
        assertEquals("miui.focus.pic_mi_vehicle", progress.getString("picForward"))

        // 兜底从分钟文案计算候车进度，并在不在运营时返回 -1 不生成伪进度
        val minuteOnlyCard = busWaitCard.copy(
            waitBusRatio = -1f,
            rightGray = "",
            waiting = listOf(AmapTransitCard.WaitLine(name = "56路", realtime1 = "约5分钟", realtime2 = "")),
        )
        assertEquals(40, TransitIslandManager.resolveBusWaitProgressPercent(minuteOnlyCard))

        val outOfServiceCard = busWaitCard.copy(
            waitBusRatio = -1f,
            rightGray = "",
            waiting = listOf(AmapTransitCard.WaitLine(name = "56路", realtime1 = "不在运营时间", realtime2 = "")),
        )
        assertEquals(-1, TransitIslandManager.resolveBusWaitProgressPercent(outOfServiceCard))
    }
}
