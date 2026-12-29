package cc.solar42.nexttime

import java.nio.ByteBuffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ArchiveTest {
    private fun fixture(name: String) = checkNotNull(javaClass.getResourceAsStream("/$name")).use { it.readBytes() }

    @Test fun swiftAndJavaScriptFixtures() {
        val all = JSONObject(fixture("manifest.json").decodeToString()).getJSONArray("fixtures")
        assertEquals(10, all.length())
        for (i in 0 until all.length()) {
            val spec = all.getJSONObject(i)
            val data = fixture(spec.getString("file"))
            assertEquals(spec.getInt("bytes"), data.size)
            assertEquals(spec.getString("sha256"), data.sha256())
            val meta = inspectArchive(data)
            val content = meta.getJSONObject("content")
            val personal = content.optJSONObject("private")
            assertEquals(spec.getString("scope"),meta.getString("scope"))
            assertEquals(spec.getInt("contentVersion"),content.getInt("schemaVersion"))
            assertEquals(spec.optString("privateScope", ""),personal?.getString("scope").orEmpty())
            assertEquals(spec.getInt("rootEvents"),personal?.getJSONArray("rootEventIds")?.length() ?: 0)
            assertEquals(spec.getInt("publicRecords"),content.optJSONObject("public")?.getJSONArray("records")?.length() ?: 0)
            assertEquals(spec.getInt("mediaEntries"),meta.getJSONArray("entries").length())
        }
    }
    @Test fun invalidContainers() {
        val data = fixture("swift-library.nexttime")
        listOf(data.dropLast(1).toByteArray(),data+0.toByte(),data.clone().apply { this[lastIndex-35]++ },
            data.clone().apply { ByteBuffer.wrap(this).putLong(8,16777217L) },byteArrayOf()).forEach {
            assertTrue(runCatching { inspectArchive(it) }.isFailure)
        }
    }
}
