package cc.solar42.nexttime

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class CatalogTest {
    @Test fun invalidChannelStopsBeforeManifest() {
        val calls = mutableListOf<String>()
        assertTrue(runCatching { readCatalog { calls.add(it); byteArrayOf() } }.isFailure)
        assertEquals(listOf("channel"),calls)
    }

    @Test fun internalR8WhenStaged() {
        val dir = File("src/internal/assets")
        fun asset(name: String) = File(dir,"fddm-seed-$name.bin")
        assumeTrue(asset("channel").exists())
        val shows = readCatalog { asset(it).readBytes() }
        assertEquals(597,shows.size)
        assertEquals(7,shows.count { it.online })
        assertEquals(277, shows.count { it.point?.system == "GCJ02" })
        val pins = catalogPins(shows)
        assertEquals(320,pins.missing)
        assertEquals(246,pins.venueCount)
        assertEquals(238,pins.groups.size)
        assertTrue(shows.all { validDate(it.date) && it.artist=="房东的猫" })
        assertTrue(shows.any { Filters("云烟成雨").matches(it,emptySet()) })
        assertTrue(shows.any { Filters("", "房东的猫", "2026", "昆明").matches(it,emptySet()) })
        for (part in listOf("channel","manifest","snapshot")) {
            val result = runCatching { readCatalog { name -> asset(name).readBytes().apply { if (part==name) this[0]++ } } }
            assertTrue(result.isFailure)
        }
    }
}
