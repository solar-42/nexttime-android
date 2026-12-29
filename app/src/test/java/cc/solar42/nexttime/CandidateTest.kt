package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import org.json.JSONObject

class CandidateTest {
    private val out = File("build/interop").apply { mkdirs() }
    private val vault = File(out,"vault").apply { mkdirs() }
    private fun fixture(name:String) = javaClass.getResourceAsStream("/swift-$name.nexttime")!!.use { readPackage(it,vault) }

    @Test fun swiftMediaAndProjection() {
        val incoming = fixture("library")
        val journal = Journal().accept(incoming,true)
        assertEquals(2,journal.active.size)
        assertEquals(journal,Journal.decode(journal.encode()))
        val event = journal.active.first { it.fragments.isNotEmpty() }.copy(note="私人备注")
        val j = journal.save(event)
        val saved = j.active.single { it.id==event.id }
        val modes = listOf("library_export","public_event","full_event","fragments")
        for (mode in modes) {
            val output = File(out,"android-$mode.nexttime")
            writePackage(j,if (mode==modes.first()) j.active else listOf(saved),emptyList(),true,mode,
                setOf(saved.fragments.first().getString("id")),vault,output)
            val data = output.readBytes()
            val result = readPackage(data.inputStream(),vault)
            assertEquals(mode,result.scope)
            assertEquals(if(mode=="public_event") 0 else 1,result.items.flatMap { it.assets }.distinctBy { it.getString("blobSha256") }.size)
            if (mode=="public_event" || mode=="fragments") assertFalse(data.decodeToString().contains("私人备注"))
            if (mode!="library_export") assertTrue(Journal().accept(result,true).active.isEmpty())
            for (bad in listOf(data+1.toByte(),data.copyOf(data.size-1),data.clone().apply { this[size-33]++ })) {
                assertThrows(Exception::class.java) { readPackage(bad.inputStream(),vault) }
            }
        }
    }
    @Test fun singleScopeInboxOnly() {
        for (mode in listOf("public_event","fragments","full_event","reshared-event")) {
            val p=fixture(mode); val j=Journal().accept(p,false)
            assertEquals(1,j.inbox.size); assertEquals(j,j.accept(p,false)); assertEquals(j,Journal.decode(j.encode()))
        }
    }
    @Test fun links() {
        val url="https://www.bilibili.com/video/BV1T6KD66EYH?p=3"
        val link=parseVideo("【现场】 - 哔哩哔哩 $url&share_source=test")!!
        assertEquals(url,link.url); assertEquals("现场",link.title)
        for (bad in listOf("$url&p=4","$url $url","https://evil.test/$url",url.replace("?p=3","?p=0"))) assertNull(parseVideo(bad))
        assertNull(matchVideo(parseVideo("https://b23.tv/abc")!!,listOf("x"),emptyList()))
        assertNull(matchVideo(link,listOf("x","y"),emptyList()))
        assertEquals("x",matchVideo(link,listOf("x"),emptyList()))
    }
    @Test fun mirrorUpdates() {
        val root=File("build/interop/releases"); assumeTrue(root.exists())
        var old:Mirror?=null
        for(n in 6..8) {
            val paths=mutableListOf<String>()
            fun get(path:String):ByteArray { paths+=path; return File(root,"r$n/"+path.substringAfterLast('/')).readBytes() }
            val next=refresh(old,::get)
            assertEquals(n,next.version)
            if (old!=null) assertTrue(paths.last().contains("delta"))
            assertEquals(next.hash,refresh(null,::get).hash)
            assertEquals(next.hash,refresh(old) { if ("delta" in it) byteArrayOf(1) else get(it) }.hash)
            assertThrows(Exception::class.java) { refresh(old) { if (it.endsWith(".gz")) byteArrayOf(1) else get(it) } }
            old=next
        }
        assertEquals(597,old!!.shows().size)
    }
}

class DeskTest {
    @Test fun batchMatchAndUndoDoesNotOverwriteLaterEdits() {
        val m=Memory(title="夜场",date="2026-12-29")
        val a=obj("id" to newId(),"blobSha256" to "a".repeat(64))
        val source=Journal(listOf(m)).configure { put("shelf",org.json.JSONArray(listOf(obj("asset" to a,"day" to m.date)))) }
        assertEquals(1,source.suggestions().size)
        assertTrue(source.save(m.copy(id=newId())).suggestions().isEmpty())
        val linked=source.attach(source.suggestions())
        assertEquals(1,linked.active.single().assets.size); assertTrue(linked.suggestions().isEmpty())
        assertEquals(m,linked.undoBatch().active.single())
        val edited=linked.save(linked.active.single().copy(note="保留"))
        assertEquals(edited.active,edited.undoBatch().active)
    }
    @Test fun linkDedupAndNoAttendance() {
        val video=Video("https://b23.tv/demo","B 站视频")
        val j=Journal().fileVideo(video,null)
        assertEquals(j,j.fileVideo(video,null)); assertTrue(j.active.isEmpty())
        val m=Memory(title="待整理")
        val next=j.fileVideo(video,m)
        assertEquals(0,next.settings().list("videos").size); assertTrue(next.visits(true).isEmpty())
        assertEquals(next,next.fileVideo(video,next.active.single()))
    }
}

class ScaleTest {
    @Test fun swiftBulk() {
        val file=File("build/interop/swift-r8.nexttime"); assumeTrue(file.exists())
        val folder=File(file.parentFile,"bulk")
        val pkg=file.inputStream().use { readPackage(it,folder) }
        val j=Journal().accept(pkg,true); j.checkImportBudget(); assertEquals(597,j.active.size)
        assertEquals(j,Journal.decode(j.encode()))
        val output=File(file.parentFile,"android-bulk.nexttime")
        writePackage(j,j.active,emptyList(),true,"library_export",emptySet(),folder,output)
        val restored=output.inputStream().use { readPackage(it,folder) }; assertEquals(pkg.items.toSet(),restored.items.toSet())
    }
}
