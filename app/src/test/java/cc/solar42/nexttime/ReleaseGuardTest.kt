package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.io.File

class ReleaseGuardTest {
    @Test fun movieMetadata() {
        val zone=ZoneId.of("Asia/Shanghai")
        assertEquals("",movieDay("19040101T000000.000Z",zone))
        assertEquals("",movieDay("19700101T000000.000Z",zone))
        assertEquals("2026-12-30",movieDay("20261229T220000.000Z",zone))
        assertEquals("video/quicktime",movieMime("xxxxftypqt  ".toByteArray(),"video/mp4"))
        assertEquals("video/mp4",movieMime("xxxxftypisom".toByteArray(),"video/mp4"))
    }
    @Test fun damagedJournalIsNotAnEmptyVault() {
        val good=Journal(listOf(Memory(title="演出"))).encode()
        for(extra in listOf(null,"[]","{\"assets\":{}}","{\"assets\":[{\"blobSha256\":\"broken\"}]}","{\"pendingMedia\":[{\"assetId\":\"missing\"}]}")) {
            val root=JSONObject(good); root.getJSONArray("memories").getJSONObject(0).put("extra",extra)
            assertThrows(Exception::class.java) { Journal.decode(root.toString()) }
        }
        assertThrows(Exception::class.java) { Journal.decode(JSONObject(good).put("desk","{\"shelf\":{}}").toString()) }
    }
    @Test fun shortLinksAlreadyFiledAreNotRequeued() {
        val v=Video("https://b23.tv/demo","已关联")
        val j=Journal().fileVideo(v,Memory(title="演出"))
        assertEquals(j,j.fileVideo(v,null))
    }
    @Test fun deletingOrEditingDropsObsoleteUndo() {
        val m=Memory(title="演出"); val a=obj("id" to newId(),"blobSha256" to "a".repeat(64))
        val linked=Journal(listOf(m)).attach(mapOf(m.id to listOf(a)))
        val row=linked.active.single()
        for(change in listOf(row.copy(deletedAt=1),row.copy(note="edit"))) {
            assertTrue(linked.save(change).settings().list("undo").isEmpty())
        }
    }
    @Test fun privateLinksDoNotBecomePublicAfterRestore() {
        val dir=File("build/interop/visibility").apply { mkdirs() }
        val m=Memory(title="分享").withClips(listOf(clip("标题","片段"))).editDetails {
            put("links",JSONArray(listOf(obj("title" to "私藏","url" to "https://example.org/private"))))
        }
        val file=File(dir,"single.nexttime")
        writePackage(Journal(listOf(m)),listOf(m),emptyList(),true,"library_export",emptySet(),dir,file)
        val j=Journal().accept(file.inputStream().use { readPackage(it,dir) },true)
        for(scope in listOf("public_event","fragments","full_event")) {
            writePackage(j,j.active,emptyList(),true,scope,setOf(m.fragments.single().uid),dir,file)
            assertEquals(scope=="full_event",file.readBytes().decodeToString().contains("example.org/private"))
        }
    }
}

class PhotoInteropTest {
    private val dir=File("build/interop")
    private val vault=File(dir,"photos").apply { mkdirs() }
    private fun load(name:String)=javaClass.getResourceAsStream("/$name.nexttime")!!.use { readPackage(it,vault) }
    @Test fun jsPrivateFiles() {
        for(name in listOf("js-single-event","js-library")) {
            val p=load(name); assertTrue(p.items.single().assets.isNotEmpty())
            val j=Journal().accept(p,false); assertEquals(j,Journal.decode(j.encode()))
        }
    }
    @Test fun mixedConcertBackupKeepsPublicPhotoAndItsSource() {
        val source=load("swift-library-with-public-photo")
        val j=Journal().accept(source,true).save(Memory(title="私人场次"))
        val file=File(dir,"android-public-photo.nexttime")
        writePackage(j,j.active,emptyList(),true,"library_export",emptySet(),vault,file)
        val album=file.inputStream().use { readPackage(it,vault) }
        val m=album.items.single { it.eventId.isNotEmpty() }
        assertEquals(source.items.single().assets.single().hash,m.assets.single().hash)
        assertEquals(1,m.details().list("otherSnapshots").size)
        assertTrue(album.items.single { it.eventId.isEmpty() }.assets.isEmpty())
    }
}

class CardTest {
    @Test fun cardContainsOnlyTheVisibleEventFields() {
        val m=Memory(title="夜场",date="2026-12-29",city="北京",venue="剧院",note="不发",offline=true)
        val card=m.card()
        assertEquals(EventCard("夜场","2026.12.29","北京 · 剧院"),card)
        assertEquals(card,m.copy(note="改了",offline=false,extra="{\"author\":\"A\"}").card())
    }
}
