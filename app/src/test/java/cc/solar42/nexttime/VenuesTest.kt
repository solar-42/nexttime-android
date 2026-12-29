package cc.solar42.nexttime

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VenuesTest {
    private fun location(system: String = "GCJ02", lat: Any = 31.2, lon: Double = 121.5,
                         mode: String = "physical", precision: String = "venue") = JSONObject()
        .put("mode", mode).put("coordinates", JSONObject().put("latitude", lat).put("longitude", lon)
            .put("system", system).put("precision", precision))
    private val show = Show("A", "演出", "2025", "上海", "剧院", "歌手", point = venuePoint(location()))

    @Test fun coordinatesAreStrictAndKeepTheirOriginalSystem() {
        assertEquals(VenuePoint(31.2,121.5,"GCJ02"), venuePoint(location()))
        assertEquals(VenuePoint(-33.0,151.0,"WGS84"), venuePoint(location("WGS84",-33.0,151.0)))
        assertNull(venuePoint(location("GCJ02",-33.0,151.0)))
        assertNull(venuePoint(location("WGS84",91.0)))
        assertNull(venuePoint(location("WGS84",31.0,181.0)))
        assertNull(venuePoint(location("BD09")))
        assertNull(venuePoint(location(lat="31.2")))
        assertNull(venuePoint(location(precision="city")))
        assertNull(venuePoint(location(mode="online")))
        assertNull(venuePoint(JSONObject()))
    }

    @Test fun venueGroupsRetainIndividualEventsAndMissingCount() {
        val pins = catalogPins(listOf(show, show.copy(id="B",point=venuePoint(location(lat=31.20001))),
            show.copy(id="C",point=null),show.copy(id="D",online=true)))
        assertEquals(listOf("A","B"), pins.groups.single().events.map { it.id })
        assertEquals(2,pins.missing)
    }

    @Test fun differentNamesAtSamePointStaySelectable() {
        val pins = catalogPins(listOf(show, show.copy(id="B",venue="剧院二厅"),
            show.copy(id="C",point=venuePoint(location("WGS84")))))
        assertEquals(3,pins.venueCount)
        assertEquals(2,pins.groups.size)
        assertEquals(listOf("剧院","剧院二厅"),pins.groups.first().events.map { it.venue })
        assertEquals(2,pins.groups.first().marker.count)
    }

    @Test fun onlyUnchangedDeduplicatedPhysicalVisitsGetPins() {
        val m = show.draft().copy(offline=true)
        val shows = listOf(show,show.copy(id="B"),show.copy(id="C"),show.copy(id="D",online=true))
        val j = Journal(listOf(m, m.copy(id="dup"),m.copy(id="manual",eventId=""),
            m.copy(id="city",eventId="B",city="北京"),m.copy(id="venue",eventId="C",venue="别处"),
            m.copy(id="stream",eventId="D"),m.copy(id="hidden",eventId="E",deletedAt=123),
            m.copy(id="wish",eventId="F",offline=false,wish=true)))
        val pins = visitPins(j.visits(false),shows)
        assertEquals(m.id,pins.groups.single().events.single().id)
        assertEquals(4,pins.missing)
        assertTrue(visitPins(j.visits(false),emptyList()).groups.isEmpty())
    }
}
