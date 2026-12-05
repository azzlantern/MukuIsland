package com.mukutobi233.island.island

import com.mukutobi233.island.amap.AmapTransitCard
import com.mukutobi233.island.amap.TransitSamples
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LandmarkCatalogTest {

    @Test
    fun `nearest landmark matches within 800m using static png only`() {
        val m = LandmarkCatalog.near("010", 39.907463, 116.391652)
        assertNotNull(m)
        assertEquals("beijing", m!!.city)
        assertEquals("ForbiddenCity", m.name)
        assertTrue(m.stillUrl().endsWith(".png"))
    }

    @Test
    fun `pickFor returns static png urls without webp animation`() {
        val trip = AmapTransitCard.Trip.parse(JSONObject(TransitSamples.DEMO_ARRIVAL))
        val card = AmapTransitCard.of(trip)!!
        val pick = LandmarkCatalog.pickFor(trip, card, 1_760_000_000_000L)
        assertTrue(pick.urls.isNotEmpty())
        assertTrue(pick.urls.all { it.endsWith(".png") })
        assertTrue(pick.urls.any { it.contains("ForbiddenCity.png") })
    }
}
