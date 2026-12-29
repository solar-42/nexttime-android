package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class JournalTest {
    private val today = ZonedDateTime.parse("2026-12-29T00:45:00+08:00[Asia/Shanghai]").toLocalDate()
    private val m = Memory(id="b", title="测试", date="2026-12-31", wish=true, city=" 昆明 ", eventId="show")
    @Test fun datePrecision() {
        listOf("", "2026", "2026-02", "2024-02-29").forEach { assertTrue(validDate(it)) }
        listOf("0000", "2023-02-29", "2026-04-31", "2025-13", "12月").forEach { assertFalse(validDate(it)) }
    }
    @Test fun countdown() {
        assertEquals(2L, m.days(today))
        assertEquals(0L, m.copy(date=today.toString()).days(today))
        listOf(m.copy(wish=false),m.copy(date="2026-12"),m.copy(date="2026-12-28"),m.copy(offline=true),m.copy(online=true)).forEach { assertNull(it.days(today)) }
        assertEquals("a", Journal(listOf(m,m.copy(id="a"))).upcoming(today).first().id)
    }
    @Test fun footprintDeduplication() {
        val seen = m.copy(offline=true)
        val j = Journal(listOf(seen,seen.copy(id="a",online=true),seen.copy(id="c",eventId="",city=" ",date="")))
        assertEquals(2,j.visits(false).size); assertEquals(1,j.visits(true).size)
        assertEquals(setOf("昆明"),j.cities); assertEquals(setOf("2026"),j.years)
    }
    @Test fun roundTripAndTrash() {
        val j = Journal(listOf(m.copy(offline=true,note="A\n🎵")),setOf("show"),2,1)
        val trash = j.save(j.memories.single().copy(deletedAt=1L))
        assertEquals(trash, Journal.decode(trash.encode())); assertTrue(trash.visits(false).isEmpty())
        assertEquals(j,trash.save(j.memories.single()).save(j.memories.single()))
        assertEquals(trash,trash.purge(30L*86400000)); assertTrue(trash.purge(30L*86400000+1).memories.isEmpty())
        assertTrue(runCatching { Journal.decode("{}") }.isFailure)
    }
    @Test fun searchBySongAndFilters() {
        val s = Show("show","音乐节","2026-12-31","昆明","场馆","歌手",songs=listOf("云烟成雨"))
        val f = Filters("云烟","歌手","2026","昆明",true)
        assertTrue(f.matches(s,setOf("show"))); assertFalse(f.matches(s,emptySet()))
        assertFalse(f.copy(year="2025").matches(s,setOf("show")))
        assertEquals("线上", s.copy(online=true).place); assertEquals("位置未知",s.copy(city="").place)
    }
}
