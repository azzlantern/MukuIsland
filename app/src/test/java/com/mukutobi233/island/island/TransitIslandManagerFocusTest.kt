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
    fun `all trip stages enforce strict mutual exclusion between progress and actions`() {
        val samples = listOf(
            TransitSamples.DEMO_METRO_RIDING,
            TransitSamples.DEMO_TRANSFER,
            TransitSamples.DEMO_WAITING,
            TransitSamples.DEMO_BUS_WAITING,
            TransitSamples.DEMO_ARRIVAL,
            TransitSamples.DEMO_WALK,
            TransitSamples.DEMO_BUS_LAST_STOP,
        )
        val cfg = TransitConfig(
            cardRenderMode = CardRenderMode.SYSTEM_TEMPLATE,
            showQrShortcut = true,
            showWalkButton = true,
            showProgressNodes = true,
        )

        for (raw in samples) {
            val trip = AmapTransitCard.Trip.parse(JSONObject(raw))
            val card = requireNotNull(AmapTransitCard.of(trip))
            val json = TransitIslandManager.buildFocusParamJson(
                trip = trip,
                c = card,
                cfg = cfg,
                title = card.primary.ifEmpty { card.lockTitle },
                content = card.lockSubtitle,
                lineRow = card.line.ifEmpty { card.progressFrom },
                milestone = true,
                shouldFloat = false,
            )

            val hasProgress = json.has("progressInfo") || json.has("multiProgressInfo")
            val hasActionArea = json.has("actions") || json.has("hintInfo")
            assertFalse("卡片类型 ${card.kind} 不允许同时出现进度组件与按钮组件: $json", hasProgress && hasActionArea)
            assertFalse("标准模版不再使用旧版 progressInfo", json.has("progressInfo"))

            val serialized = json.toString()
            assertFalse(serialized.contains("picForward"))
            assertFalse(serialized.contains("picMiddle"))
            assertFalse(serialized.contains("picEnd"))
            assertFalse(serialized.contains("pic_mi_vehicle"))
            assertFalse(serialized.contains("pic_mi_pin"))
            assertFalse(serialized.contains("pic_mi_flag"))
            assertFalse(serialized.contains("pic_mi_walker"))
        }
    }

    @Test
    fun `riding and transfer stages conform to template 20 with multiProgressInfo and near highlight`() {
        val rideTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_METRO_RIDING))
        val rideCard = requireNotNull(AmapTransitCard.of(rideTrip))
        val cfg = TransitConfig(
            cardRenderMode = CardRenderMode.SYSTEM_TEMPLATE,
            nearStopHighlight = 2,
            showProgressNodes = true,
            showQrShortcut = true,
        )

        val rideTransfer = TransitIslandManager.resolveNextTransferBadge(rideTrip)
        assertNotNull(rideTransfer)
        assertEquals("1", rideTransfer!!.first)
        assertEquals(0xFFA4343A.toInt(), rideTransfer.second)
        assertTrue(TransitIslandManager.resolveRideProgressPercent(rideTrip, rideCard, 3) >= 50)

        val rideJson = TransitIslandManager.buildFocusParamJson(
            trip = rideTrip,
            c = rideCard,
            cfg = cfg,
            title = rideCard.primary,
            content = rideCard.secondary,
            lineRow = "${rideCard.line} ${rideCard.direction}",
            milestone = false,
            shouldFloat = false,
        )
        assertEquals("transit", rideJson.getString("business"))
        val baseInfo = rideJson.getJSONObject("baseInfo")
        assertEquals(2, baseInfo.getInt("type"))
        assertEquals("下一站 阜成门", baseInfo.getString("title"))
        assertEquals("#F59E0B", baseInfo.getString("colorTitle"))
        assertEquals("2号线", baseInfo.getString("specialTitle"))
        assertTrue(baseInfo.getString("content").contains("往积水潭"))
        assertTrue(baseInfo.getString("content").contains("换乘1号线"))
        assertFalse(baseInfo.getString("content").contains("到达"))

        assertEquals(1, rideJson.getJSONObject("picInfo").getInt("type"))
        val paramIsland = rideJson.getJSONObject("param_island")
        val bigIsland = paramIsland.getJSONObject("bigIslandArea")
        assertFalse(bigIsland.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getBoolean("narrowFont"))
        assertFalse(bigIsland.getJSONObject("imageTextInfoRight").getJSONObject("textInfo").getBoolean("narrowFont"))
        val smallIsland = paramIsland.getJSONObject("smallIslandArea")
        assertTrue(smallIsland.has("imageTextInfoRight"))
        assertFalse(smallIsland.getJSONObject("imageTextInfoRight").getJSONObject("textInfo").getBoolean("narrowFont"))
        val multiProgress = rideJson.optJSONObject("multiProgressInfo")
        assertNotNull(multiProgress)
        requireNotNull(multiProgress)
        assertTrue(multiProgress.getInt("progress") >= 50)
        assertEquals("#004B87", multiProgress.getString("color"))
        assertTrue(multiProgress.getInt("points") in 1..4)
        assertTrue(multiProgress.getString("title").contains("余 2 站"))
        assertFalse(rideJson.has("actions"))
        assertFalse(rideJson.has("hintInfo"))

        // 关闭节点显示时，points 归 0
        val noNodesJson = TransitIslandManager.buildFocusParamJson(
            trip = rideTrip,
            c = rideCard,
            cfg = cfg.copy(showProgressNodes = false),
            title = rideCard.primary,
            content = rideCard.secondary,
            lineRow = rideCard.line,
            milestone = false,
            shouldFloat = false,
        )
        assertEquals(0, noNodesJson.getJSONObject("multiProgressInfo").getInt("points"))

        // 公交最后 1 站仍在乘车阶段，必须保持模版 20 互斥，绝不叠加乘车码按钮
        val busLastTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_LAST_STOP))
        val busLastCard = requireNotNull(AmapTransitCard.of(busLastTrip))
        val busLastJson = TransitIslandManager.buildFocusParamJson(
            trip = busLastTrip,
            c = busLastCard,
            cfg = cfg,
            title = busLastCard.primary,
            content = busLastCard.secondary,
            lineRow = busLastCard.line,
            milestone = true,
            shouldFloat = true,
        )
        assertEquals("#F59E0B", busLastJson.getJSONObject("baseInfo").getString("colorTitle"))
        assertTrue(busLastJson.has("multiProgressInfo"))
        assertFalse(busLastJson.has("actions"))
        assertFalse(busLastJson.has("hintInfo"))

        // 换乘提示阶段走模版 20（满进度条 + 琥珀黄警示 + 无按钮）
        val transferTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_TRANSFER))
        val transferCard = requireNotNull(AmapTransitCard.of(transferTrip))
        val transferJson = TransitIslandManager.buildFocusParamJson(
            trip = transferTrip,
            c = transferCard,
            cfg = cfg,
            title = transferCard.lockTitle,
            content = transferCard.lockSubtitle,
            lineRow = transferCard.rightLine,
            milestone = true,
            shouldFloat = true,
        )
        assertEquals("#F59E0B", transferJson.getJSONObject("baseInfo").getString("colorTitle"))
        assertEquals(100, transferJson.getJSONObject("multiProgressInfo").getInt("progress"))
        assertFalse(transferJson.has("actions"))
        assertFalse(transferJson.has("hintInfo"))
    }

    @Test
    fun `waiting arrival and walk stages conform to template 10 with hintInfo actions and emerald highlight`() {
        val busWaitTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_WAITING))
        val busWaitCard = requireNotNull(AmapTransitCard.of(busWaitTrip))
        val cfg = TransitConfig(cardRenderMode = CardRenderMode.SYSTEM_TEMPLATE, showQrShortcut = true)

        assertTrue(TransitIslandManager.isWaitArrivingSoon(busWaitCard))
        val waitJson = TransitIslandManager.buildFocusParamJson(
            trip = busWaitTrip,
            c = busWaitCard,
            cfg = cfg,
            title = busWaitCard.primary,
            content = busWaitCard.waiting?.firstOrNull()?.realtime1.orEmpty(),
            lineRow = busWaitCard.lockSubtitle,
            milestone = true,
            shouldFloat = false,
        )
        assertEquals("transit", waitJson.getString("business"))
        val waitBase = waitJson.getJSONObject("baseInfo")
        assertEquals(2, waitBase.getInt("type"))
        assertEquals("56路", waitBase.getString("specialTitle"))
        assertEquals("#34D399", waitBase.getString("colorTitle"))

        val hint = waitJson.optJSONObject("hintInfo")
        assertNotNull(hint)
        requireNotNull(hint)
        assertEquals(1, hint.getInt("type"))
        assertTrue(hint.getString("title").contains("距 2 站"))
        assertTrue(hint.getString("title").contains("约 3 分钟"))
        val waitActionInfo = hint.optJSONObject("actionInfo")
        assertNotNull(waitActionInfo)
        requireNotNull(waitActionInfo)
        assertEquals("miui.focus.action_qr", waitActionInfo.getString("action"))
        assertEquals("乘车码", waitActionInfo.getString("actionTitle"))
        // 模版 10 通过 hintInfo.actionInfo 呈现唯一底栏胶囊，不在顶层重复挂载 actions 数组
        assertFalse(waitJson.has("actions"))
        assertFalse(waitJson.has("progressInfo"))
        assertFalse(waitJson.has("multiProgressInfo"))

        // 方案 A 仅有“候车中”而无实时站数时，底栏回退展示候车指引（如“请乘56路 · 海赋长兴下车”）
        val planABusCard = busWaitCard.copy(
            rightGray = "",
            rightWhite = "",
            waiting = listOf(AmapTransitCard.WaitLine(name = "56路", realtime1 = "候车中", realtime2 = "请乘56路 · 海赋长兴下车")),
        )
        val planABusJson = TransitIslandManager.buildFocusParamJson(
            trip = busWaitTrip,
            c = planABusCard,
            cfg = cfg,
            title = planABusCard.primary,
            content = "候车中",
            lineRow = "56路 南湖汽车站方向",
            milestone = true,
            shouldFloat = true,
        )
        assertTrue(planABusJson.getJSONObject("hintInfo").getString("title").contains("海赋长兴"))

        // 关闭乘车码快捷入口时不得生成 actionInfo 或 actions，且仍保留提示文案且不含进度条
        val noQrJson = TransitIslandManager.buildFocusParamJson(
            trip = busWaitTrip,
            c = busWaitCard,
            cfg = cfg.copy(showQrShortcut = false),
            title = busWaitCard.primary,
            content = busWaitCard.lockSubtitle,
            lineRow = busWaitCard.lockSubtitle,
            milestone = false,
            shouldFloat = false,
        )
        assertFalse(noQrJson.has("actions"))
        assertFalse(noQrJson.getJSONObject("hintInfo").has("actionInfo"))
        assertFalse(noQrJson.has("multiProgressInfo"))

        // 大于 3 分钟且 > 1 站不高亮翡翠绿；距 1 站或即将进站触发翡翠绿
        val farWaitCard = busWaitCard.copy(
            rightGray = "距5站",
            waiting = listOf(AmapTransitCard.WaitLine(name = "56路", realtime1 = "8分钟")),
        )
        assertFalse(TransitIslandManager.isWaitArrivingSoon(farWaitCard))
        val farJson = TransitIslandManager.buildFocusParamJson(
            trip = busWaitTrip,
            c = farWaitCard,
            cfg = cfg,
            title = farWaitCard.primary,
            content = farWaitCard.lockSubtitle,
            lineRow = farWaitCard.lockSubtitle,
            milestone = false,
            shouldFloat = false,
        )
        assertFalse(farJson.getJSONObject("baseInfo").has("colorTitle"))

        val oneStopCard = busWaitCard.copy(
            rightGray = "距1站",
            waiting = listOf(AmapTransitCard.WaitLine(name = "56路", realtime1 = "5分钟")),
        )
        assertTrue(TransitIslandManager.isWaitArrivingSoon(oneStopCard))

        // 地铁出站台：B口出站 + 乘车码按钮（仅通过 hintInfo.actionInfo，不重复渲染顶部按钮）
        val arrivalTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_ARRIVAL))
        val arrivalCard = requireNotNull(AmapTransitCard.of(arrivalTrip))
        val arrivalJson = TransitIslandManager.buildFocusParamJson(
            trip = arrivalTrip,
            c = arrivalCard,
            cfg = cfg,
            title = arrivalCard.primary,
            content = arrivalCard.lockSubtitle,
            lineRow = arrivalCard.secondaryLine,
            milestone = true,
            shouldFloat = true,
        )
        val arrivalHint = arrivalJson.getJSONObject("hintInfo")
        assertEquals("B口出站", arrivalHint.getString("title"))
        assertEquals("乘车码", arrivalHint.getJSONObject("actionInfo").getString("actionTitle"))
        assertFalse(arrivalJson.has("actions"))
        assertFalse(arrivalJson.has("progressInfo"))
        assertFalse(arrivalJson.has("multiProgressInfo"))

        // 步行阶段：步行信息 + 步行导航唯一按钮
        val walkTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_WALK))
        val walkCard = requireNotNull(AmapTransitCard.of(walkTrip))
        val walkJson = TransitIslandManager.buildFocusParamJson(
            trip = walkTrip,
            c = walkCard,
            cfg = cfg.copy(showWalkButton = true),
            title = walkCard.lockTitle,
            content = walkCard.lockSubtitle,
            lineRow = walkCard.progressFrom,
            milestone = true,
            shouldFloat = false,
        )
        assertEquals("navigation", walkJson.getString("business"))
        assertEquals("步行", walkJson.getJSONObject("baseInfo").getString("specialTitle"))
        val walkHint = walkJson.getJSONObject("hintInfo")
        assertTrue(walkHint.getString("title").contains("420"))
        assertEquals("miui.focus.action_mi_walk", walkHint.getJSONObject("actionInfo").getString("action"))
        assertEquals("步行导航", walkHint.getJSONObject("actionInfo").getString("actionTitle"))
        assertFalse(walkJson.has("actions"))
        assertFalse(walkJson.has("progressInfo"))
        assertFalse(walkJson.has("multiProgressInfo"))
    }

    @Test
    fun `wait helper calculates distance percentages and handles out of service`() {
        val busWaitTrip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_BUS_WAITING))
        val busWaitCard = requireNotNull(AmapTransitCard.of(busWaitTrip))
        assertEquals(60, TransitIslandManager.resolveBusWaitProgressPercent(busWaitCard))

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
