package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import org.json.JSONObject

class LibraryTest {
    private val first = Memory(title="测试 🎸", date="2026-12", city="上海", venue="A/B", offline=true, note="私人\n备忘")
    private val second = Memory(title="第二场", wish=true, date="2027")
    private val source = Journal(listOf(first,second,Memory(title="不可导出",deletedAt=1)))
    private fun load(bytes:ByteArray) = readLibrary(bytes.inputStream(),emptyList())
    private fun export(notes:Boolean=true) = exportLibrary(source,source.active,emptyList(),notes)

    @Test fun roundTripAndPromotion() {
        val plan = load(export())
        assertEquals(source.active,plan.items)
        val received = Journal().accept(plan,restore=false)
        assertEquals(2,received.inbox.size); assertTrue(received.active.isEmpty()); assertTrue(received.cities.isEmpty())
        assertEquals(received,received.accept(plan,false)); assertEquals(received, Journal.decode(received.encode()))
        val restored = received.accept(plan,true)
        assertEquals(source.active,restored.active); assertEquals(received.owner,restored.owner)
        assertEquals(source.owner,Journal().accept(plan,true).owner)
        assertTrue(restored.inbox.isEmpty()); assertEquals(restored, restored.accept(plan,true))
        assertEquals(restored,restored.accept(plan,false)); assertEquals(restored,Journal.decode(restored.encode()))
    }
    @Test fun existingTrashAndDifferentRevisionsWin() {
        val plan = load(export())
        val local = Journal(listOf(first.copy(note="本地修改"),second.copy(deletedAt=1)),setOf("favorite"),2,1)
        assertEquals(local,local.accept(plan,true))
        val edited = source.save(first.copy(note="改动"))
        assertNotEquals(first.revision,edited.active.single { it.id==first.id }.revision)
        val old = Journal().accept(plan,false)
        val update = load(exportLibrary(edited,listOf(edited.active.single { it.id==first.id }),emptyList(),true))
        assertEquals(old,old.accept(update,true)); assertEquals(old,old.accept(update,false))
        val partial = Journal(listOf(first)).accept(plan,true)
        assertEquals(source.active,partial.active)
    }
    @Test fun selectedOnlyAndNotesSwitch() {
        val bytes = exportLibrary(source,listOf(first),emptyList(),false)
        val raw = bytes.decodeToString()
        for (s in listOf("私人","不可导出","第二场",second.id)) assertFalse(raw.contains(s))
        assertEquals("",load(bytes).items.single().note)
        assertNotEquals(first.revision,load(bytes).items.single().revision)
    }
    @Test fun rejectCorruptionAndUnsupportedData() {
        val bytes = export()
        for (broken in listOf(bytes.copyOf(14),bytes.copyOf(bytes.size-1),bytes+1.toByte(),bytes.clone().apply { this[55]++ },
            bytes.clone().apply { this[8]=1 },checkNotNull(javaClass.getResourceAsStream("/swift-library.nexttime")).readBytes())) {
            assertTrue(runCatching { load(broken) }.isFailure)
        }
    }
    @Test fun oldJournalKeepsRecordsAndAppearance() {
        val old = JSONObject(source.encode()).put("version",1)
        old.remove("owner"); old.remove("inbox")
        for (m in old.getJSONArray("memories").objects()) for(k in listOf("localEvent","revision","eventRevision","created","updated")) m.remove(k)
        val migrated = Journal.decode(old.toString())
        assertEquals(source.memories.map { it.id to it.note },migrated.memories.map { it.id to it.note })
        assertEquals(migrated,Journal.decode(migrated.encode()))
    }
    @Test fun legacyDraftUsesCurrentPrivateIdentity() {
        val draft = first.copy(note="未保存的修改")
        val old = draft.json()
        for (key in listOf("localEvent","revision","eventRevision","created","updated")) old.remove(key)
        assertEquals(draft, restoreEditor(old.toString(),listOf(first)))
        assertEquals(draft, restoreEditor(draft.json().toString(),listOf(first)))
        assertNull(restoreEditor("{",listOf(first)))
        assertNull(restoreEditor(draft.json().apply { remove("created") }.toString(),listOf(first)))
    }
    @Test fun importBudgetIncludesInboxAndTrash() {
        source.checkImportBudget()
        val large = first.copy(note="文".repeat(20000))
        val inbox = List(150) { Letter(source.owner,large.copy(id=newId())) }
        assertThrows(LibraryProblem::class.java) { source.copy(inbox=inbox).checkImportBudget() }
        val trash = List(5000) { first.copy(id=newId(),deletedAt=1) }
        assertThrows(LibraryProblem::class.java) { Journal(trash,inbox=inbox.take(1)).checkImportBudget() }
    }
    @Test fun rejectResealedUnknownFieldsAndBrokenReferences() {
        val raw = readEnvelope(export().inputStream()).decodeToString()
        for (bad in listOf(raw.replace("\"fragments\":[]","\"fragments\":[{}]"),raw.replace(first.localEvent,second.localEvent),
            raw.replace("\"flags\":", "\"unexpected\":null,\"flags\":"),raw.replace("私人","修改"),
            raw.replace("\"containerVersion\":", "\"containerVersion\":2,\"containerVersion\":"),"[".repeat(10000))) {
            assertNotEquals(raw,bad)
            assertTrue(runCatching { load(envelope(bad.encodeToByteArray())) }.isFailure)
        }
    }
    @Test fun swiftTextFixture() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/text/swift-text.nexttime")).use { it.readBytes() }
        val m = load(bytes).items.single()
        assertTrue(m.offline); assertEquals("来自 iOS 🎵",m.title); assertEquals("2026-12",m.date); assertEquals("仅合成数据",m.note)
    }
    @Test fun internalCatalogRoundTrip() {
        val path = File("src/internal/assets")
        assumeTrue(path.resolve("fddm-seed-channel.bin").exists())
        val shows = readCatalog { path.resolve("fddm-seed-$it.bin").readBytes() }
        val all = Journal(shows.mapIndexed { i,s -> s.draft().copy(online=s.online,offline=!s.online,note="合成 $i") })
        val bytes = exportLibrary(all,all.active,shows,true)
        val restored = Journal().accept(readLibrary(bytes.inputStream(),shows),true)
        assertEquals(597,restored.active.size); assertEquals(all.active,restored.active)
        val io = File("build/interop").apply { mkdirs() }
        io.resolve("android-r8.nexttime").writeBytes(bytes)
        io.resolve("android-text.nexttime").writeBytes(export())
        io.resolve("android-without-notes.nexttime").writeBytes(export(false))
    }
    @Test fun swiftCatalogRoundTrip() {
        val path = File("src/internal/assets")
        val file = File("build/interop/swift-r8.nexttime")
        assumeTrue(path.resolve("fddm-seed-channel.bin").exists() && file.exists())
        val shows = readCatalog { path.resolve("fddm-seed-$it.bin").readBytes() }
        val swift = file.inputStream().use { readLibrary(it,shows) }
        assertEquals(597,swift.items.size)
        assertEquals(shows.map { it.id }.toSet(),swift.items.map { it.eventId }.toSet())
        swift.items.forEachIndexed { i,m -> assertTrue(m.wish); assertEquals("Swift $i",m.note) }
    }
}
