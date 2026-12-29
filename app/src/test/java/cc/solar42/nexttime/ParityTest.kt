package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ParityTest {
    private val folder=File("build/interop/rc05").apply { mkdirs() }
    private fun fixture(name:String)=javaClass.getResourceAsStream("/$name.nexttime")!!.use { readPackage(it,folder) }
    private fun round(j:Journal,media:Boolean=true,notes:Boolean=true,selected:List<Memory> = j.active,all:Boolean=true,label:String="multi"):Library {
        val file=File(folder,"$label-$media-$notes-$all.nexttime")
        writePackage(j,selected,emptyList(),notes,"library_export",emptySet(),folder,file,media,j.selectedLetters(selected,all))
        return file.inputStream().use { readPackage(it,folder) }
    }
    @Test fun mixedPartitionsIndependentAndPersistent() {
        val p=fixture("js-combined"); val j=Journal(); val c=p.catalog!!
        assertEquals(fixture("js-public").catalog,c)
        val public=j.install(c,false); assertTrue(public.inbox.isEmpty()); assertTrue(public.mediaHashes().isEmpty())
        val both=public.accept(p,false); assertEquals(1,both.inbox.size); assertEquals(both,Journal.decode(both.encode()))
        assertEquals(both,both.install(c,false)); assertTrue(j.accept(p,false).manual.isEmpty())
        assertTrue(j.manual.isEmpty())
    }
    @Test fun multipleAuthorsAndBindings() {
        val mine=Memory(title="我的演出",note="不外发",offline=true)
        val received=Journal(listOf(mine)).accept(fixture("swift-full_event"),false)
        val letter=received.inbox.single(); val j=received.adopt(letter,mine)
        val pkg=round(j); val saved=Journal().accept(pkg,true)
        assertEquals(mine.id,saved.active.single().id); assertEquals(letter.sender,saved.inbox.single().sender)
        assertEquals(mine.id,saved.inbox.single().target); assertEquals(saved,saved.accept(pkg,true))
        assertEquals(saved,Journal.decode(saved.encode())); assertEquals(1,saved.visits(false).size)
        val reduced=round(j,false,false); assertTrue(reduced.items.all { it.note.isEmpty() && it.assets.isEmpty() })
        assertEquals(2,Journal().accept(reduced,false).inbox.size)
        val forwarded=round(received,selected=emptyList(),label="only"); assertTrue(Journal().accept(forwarded,true).active.isEmpty())
        assertEquals(1,forwarded.items.size); assertTrue(received.selectedLetters(listOf(mine),false).isEmpty())
        assertEquals(1,j.selectedLetters(listOf(mine),false).size)
    }
    @Test fun copiedFragmentHasCreditAndIsIndependent() {
        val j=Journal().accept(fixture("swift-fragments"),false); val l=j.inbox.single()
        val f=l.item.fragments.first(); val next=j.adopt(l,Memory(title="新场次"),fragment=f.uid).copy(inbox=emptyList())
        val m=next.active.single(); assertFalse(m.offline); assertNotEquals(f.uid,m.fragments.first().uid)
        assertEquals(l.sender,m.fragments.first().rows("attribution").last().value("authorId"))
        assertEquals(next.mediaHashes(),j.mediaHashes()); assertEquals(next,Journal.decode(next.encode()))
        assertEquals(m.fragments.first().uid,Journal().accept(round(next,label="copied"),true).active.single().fragments.first().uid)
    }
    @Test fun fragmentAndMediaRecovery() {
        val base=Journal().accept(fixture("swift-library"),true); val m=base.active.first { it.assets.isNotEmpty() }
        val gone=base.saveEdit(m.withClips(emptyList()),100L); val bin=gone.bin.first()
        assertEquals(base.mediaHashes(),gone.mediaHashes()); assertEquals(gone,Journal.decode(gone.encode()))
        val restored=gone.recover(bin); assertTrue(restored.active.first { it.id==m.id }.fragments.isNotEmpty())
        assertEquals(gone.bin.size-1,restored.bin.size); assertTrue(gone.purge(100L+30L*86400000).bin.isEmpty())
        assertNull(gone.save(gone.active.first { it.id==m.id }.copy(deletedAt=150)).recoverOrNull(bin))
        val shelf=Journal().configure { put("shelf",JSONArray(listOf(obj("asset" to m.assets.first(),"day" to "")))) }
        val removed=shelf.discardShelf(m.assets.first().hash); assertTrue(removed.shelf.isEmpty()); assertEquals(shelf.mediaHashes(),removed.mediaHashes())
        assertEquals(shelf.shelf.first().asset.hash,removed.recover(removed.bin.single()).shelf.single().asset.hash)
        assertTrue(removed.erase(removed.bin.single().uid).mediaHashes().isEmpty())
    }
    @Test fun realPublicCatalogAndIsolatedUpdate() {
        val file=File("src/internal/assets/fddm-seed-snapshot.bin"); org.junit.Assume.assumeTrue(file.isFile)
        val records=java.util.zip.GZIPInputStream(file.inputStream()).bufferedReader().useLines { it.map(::JSONObject).toList() }.sortedBy { it.uid }
        val artist=records.single { it.value("kind")=="artist" }.getJSONObject("data")
        artist.put("name","合成歌手")
        fun make(title:String):ByteArray {
            artist.put("name",title)
            val state=records.joinToString("") { "${it.uid}\t${canonical(it).toByteArray().sha256()}\n" }.toByteArray().sha256()
            val raw=javaClass.getResourceAsStream("/js-public.nexttime")!!.readBytes()
            val root=JSONObject(raw.copyOfRange(16,raw.size-32).decodeToString()); val content=root.getJSONObject("content")
            val part=content.getJSONObject("public").put("records",JSONArray(records)).put("recordSetSha256",state)
            root.put("contentSha256",canonical(content).toByteArray().sha256()); root.getJSONObject("partitionsSha256").put("public",canonical(part).toByteArray().sha256())
            return envelope(canonical(root).toByteArray())
        }
        val bytes=make("合成歌手"); File(folder,"public.nexttime").writeBytes(bytes)
        val c=readPackage(bytes.inputStream(),folder).catalog!!; assertEquals(597,c.shows.size)
        val show=c.shows.first { it.songs.isNotEmpty() }; assertEquals("合成歌手",show.artist); assertTrue(show.id.startsWith("local:fddm:"))
        val j=Journal().install(c,false).save(show.draft()); assertEquals(j,Journal.decode(j.encode()))
        val newer=readPackage(make("另一位歌手").inputStream(),folder).catalog!!
        assertEquals(j,j.install(newer,false)); val updated=j.install(newer,true)
        assertEquals("另一位歌手",updated.manual.single().shows.first().artist); assertEquals(j.active,updated.active)
        val memory=round(updated,label="manual").items.single(); assertEquals("",memory.eventId)
        assertEquals("合成歌手",memory.details().getJSONObject("fields").getJSONArray("artistNames").getString(0))
        assertThrows(Exception::class.java) { ManualCatalog(c.raw.replace("合成歌手","篡改")).verify() }
    }
    @Test fun upgradeAndReplaceProtectedRows() {
        val library=fixture("swift-library"); val row=library.items.first(); val m=Memory(title="本机",note="保留",offline=true)
        val original=Journal(listOf(m),setOf("saved"),2,1).accept(library,false).configure { put("nickname","A") }
        val prior=JSONObject(original.encode()).put("version",3); prior.remove("manual"); prior.rows("inbox").forEach { it.remove("target") }
        val j=Journal.decode(prior.toString()); assertEquals(original,j); assertEquals(j,Journal.decode(j.encode()))
        val bound=j.adopt(j.inbox.first(),m); assertEquals(1,bound.accept(library,true).inbox.size)
        val changed=library.copy(items=listOf(row.copy(revision=newId(),note="变更")))
        assertEquals(bound,bound.accept(changed,false)); val replaced=bound.accept(changed,false,setOf(row.id))
        assertEquals(m.id,replaced.inbox.first().target); assertEquals("变更",replaced.inbox.first().item.note)
        assertEquals(bound,bound.accept(changed.copy(sender=newId()),false,setOf(row.id)))
        val hidden=Journal(listOf(row.copy(deletedAt=10))); assertEquals(1,hidden.accept(library,true).active.size)
        assertEquals(1,hidden.accept(library,true).memories.count { it.deletedAt>0 })
    }
    @Test fun pendingAssetAndParentPurge() {
        val source=Journal().accept(fixture("swift-full_event"),false); val letter=source.inbox.single(); val asset=letter.item.assets.first()
        val copied=source.adopt(letter,letter.newTarget(),asset=asset.uid); val m=copied.active.single()
        assertEquals(1,m.details().rows("pendingMedia").size); assertNotEquals(asset.uid,m.assets.single().uid)
        assertFalse(m.offline); assertTrue(m.note.isEmpty()); assertEquals(letter.sender,m.assets.single().rows("attribution").last().value("authorId"))
        val gone=copied.saveEdit(m.editDetails { put("pendingMedia",JSONArray()) }.withClips(emptyList()),20L)
        assertEquals("use",gone.bin.single().value("kind")); assertEquals(m.assets.single().hash,gone.recover(gone.bin.single()).active.single().assets.single().hash)
        val deleted=gone.save(gone.active.single().copy(deletedAt=30)); val cleared=deleted.eraseMemory(m.id)
        assertTrue(cleared.bin.isEmpty()); assertEquals("",cleared.inbox.single().target); assertTrue(asset.hash in cleared.mediaHashes())
        assertEquals(cleared,deleted.purge(30+30L*86400000))
        val v=Video("https://b23.tv/test","示例"); val intake=Journal().fileVideo(v,null); val cut=intake.discardVideo(v.url)
        assertEquals(intake,Journal.decode(cut.encode()).recover(cut.bin.single())); assertNull(cut.fileVideo(v,null).recoverOrNull(cut.bin.single()))
    }
    @Test fun restoreConflictsAreAtomicAndDoNotBlockReceiving() {
        val plan=fixture("swift-library")
        val original=plan.items.first { it.assets.isNotEmpty() }.assets.first()
        val different=JSONObject(original.toString()).put("blobSha256","0".repeat(64))
        val j=Journal().configure { put("shelf",JSONArray(listOf(obj("asset" to different,"day" to "")))) }
        for(base in listOf(j,j.discardShelf(different.hash))) {
            val before=base.encode()
            assertThrows(LibraryProblem::class.java) { base.accept(plan,true) }
            assertEquals(before,base.encode()); assertEquals(plan.items.size,base.accept(plan,false).inbox.size)
        }
        val pending=Journal().fileVideo(Video("https://b23.tv/test","测试"),null)
        assertEquals(pending.owner,pending.accept(plan,true).owner)
    }
    @Test fun partialLetterCannotOverwriteFullAndRestoreNeverReplaces() {
        val full=fixture("swift-full_event"); val item=full.items.single()
        val partial=fixture("swift-fragments").items.single().copy(id=item.id)
        val j=Journal().accept(full,false).accept(Library(full.sender,listOf(partial),"fragments"),false,setOf(item.id))
        assertEquals(2,j.inbox.size); assertEquals(item,j.inbox.first().item); assertEquals(j,Journal.decode(j.encode()))
        val mine=Memory(title="新场次"); val newer=item.copy(revision=newId()).editDetails { put("writer",full.sender) }
        val imported=j.accept(Library(newId(),listOf(mine,newer)),true,setOf(item.id))
        assertEquals(j.inbox,imported.inbox); assertEquals(mine,imported.active.single())
        val target=j.inbox.first().newTarget()
        assertEquals(canonical(item.details().getJSONObject("fields")),canonical(target.details().getJSONObject("fields")))
        assertTrue(target.note.isEmpty() && !target.offline && !target.online && target.assets.isEmpty())
    }
}
