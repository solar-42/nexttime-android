package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID

fun newId() = UUID.randomUUID().toString()
internal fun timestamp() = java.time.Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

internal fun calendarStart(value:String,today:LocalDate):LocalDate {
    if(value.isEmpty() || !validDate(value)) return today
    return LocalDate.parse(value+when(value.length) { 4 -> "-01-01"; 7 -> "-01"; else -> "" })
}

fun validDate(value: String): Boolean {
    if (value.isEmpty()) return true
    if (!value.matches(Regex("[0-9]{4}(-[0-9]{2}){0,2}")) || value.startsWith("0000")) return false
    return when (value.length) {
        4 -> true
        7 -> runCatching { YearMonth.parse(value) }.isSuccess
        else -> runCatching { LocalDate.parse(value) }.isSuccess
    }
}

data class Memory(
    val id: String = UUID.randomUUID().toString(), val eventId: String = "",
    val title: String = "", val date: String = "", val city: String = "", val venue: String = "",
    val note: String = "", val wish: Boolean = false, val offline: Boolean = false,
    val online: Boolean = false, val organized: Boolean = false, val deletedAt: Long = 0,
    val localEvent: String = newId(), val revision: String = newId(), val eventRevision: String = newId(),
    val created: String = timestamp(), val updated: String = created, val extra: String = "{}"
) {
    fun days(today: LocalDate): Long? {
        if (!wish || online || offline || date.length != 10 || !validDate(date)) return null
        return ChronoUnit.DAYS.between(today, LocalDate.parse(date)).takeIf { it >= 0 }
    }
    val stamp get() = listOfNotNull(if (offline) "线下看过" else null, if (online) "线上看过" else null,
        if (wish && !offline && !online) "想去" else null, if (!organized) "待整理" else null).joinToString(" · ")

    fun json() = JSONObject().put("id", id).put("eventId", eventId).put("title", title).put("date", date)
        .put("city", city).put("venue", venue).put("note", note).put("wish", wish).put("offline", offline)
        .put("online", online).put("organized", organized).put("deletedAt", deletedAt)
        .put("localEvent",localEvent).put("revision",revision).put("eventRevision",eventRevision)
        .put("created",created).put("updated",updated).put("extra",extra)

    companion object {
        fun read(o: JSONObject, legacy: Boolean = false) = with(o) {
            val start = if (legacy) timestamp() else getString("created")
            Memory(getString("id"), getString("eventId"), getString("title"), getString("date"),
                getString("city"), getString("venue"), getString("note"), getBoolean("wish"),
                getBoolean("offline"), getBoolean("online"), getBoolean("organized"), getLong("deletedAt"),
                if (legacy) newId() else getString("localEvent"), if (legacy) newId() else getString("revision"),
                if (legacy) newId() else getString("eventRevision"), start, if (legacy) start else getString("updated"),optString("extra","{}"))
        }
    }
}

// Saved instance state may outlive the 0.2 editor. Recover draft text without
// allocating a new event identity for an existing record. Never relax disk decoding.
internal fun restoreEditor(text: String, originals: List<Memory>): Memory? = try {
    val json = JSONObject(text)
    val legacy = listOf("localEvent", "revision", "eventRevision", "created", "updated").none(json::has)
    val draft = Memory.read(json, legacy)
    val original = originals.firstOrNull { it.id == draft.id }
    if (original == null) draft else draft.copy(
        localEvent=original.localEvent, revision=original.revision, eventRevision=original.eventRevision,
        created=original.created, updated=original.updated)
} catch (_: Exception) { null }

data class Journal(val memories: List<Memory> = emptyList(), val favorites: Set<String> = emptySet(),
                   val theme: Int = 0, val appearance: Int = 0, val owner: String = newId(),
                   val inbox: List<Letter> = emptyList(), val desk: String = "{}", val manual:List<ManualCatalog> = emptyList()) {
    private val media by lazy { collectMediaHashes() }
    internal fun mediaHashes() = media
    val active get() = memories.filter { it.deletedAt == 0L }.sortedByDescending { it.date }
    fun upcoming(today: LocalDate) = active.filter { it.days(today) != null }.sortedWith(compareBy({ it.date },{ it.id }))
    fun visits(online: Boolean) = active.filter { if (online) it.online else it.offline }
        .groupBy { it.visitKey }.map { (key,group) -> group.firstOrNull { it.eventId==key } ?: group.first() }
    val cities get() = visits(false).map { it.city.trim() }.filter { it.isNotEmpty() }.toSet()
    val years get() = visits(false).map { it.date.take(4) }.filter { it.isNotEmpty() }.toSet()
    fun save(m: Memory): Journal {
        val prior = memories.find { it.id == m.id }
        val changed = prior != null && prior.copy(deletedAt=m.deletedAt) != m
        val next = if (changed) m.copy(revision=newId(), eventRevision=newId(), updated=timestamp()) else m
        val result=copy(memories=memories.filterNot { it.id == m.id } + next)
        return if(prior!=null && prior!=next) result.forgetUndo(setOf(m.id)) else result
    }
    private fun forgetUndo(ids:Set<String>):Journal {
        if(ids.isEmpty() || !desk.contains("\"undo\"")) return this
        val keep=settings().list("undo").filterNot { it.getJSONObject("before").uid in ids }
        return configure { if(keep.isEmpty()) remove("undo") else put("undo",JSONArray(keep)) }
    }
    fun purge(now:Long):Journal {
        val expired=memories.filter { it.deletedAt>0 && now-it.deletedAt>=30L*86400000 }.map { it.id }.toSet()
        return copy(memories=memories.filterNot { it.id in expired }).forgetUndo(expired).purgeBin(now,expired)
    }
    fun encode() = JSONObject().put("version",4).put("manual",JSONArray(manual.map { it.raw })).put("desk",desk).put("owner",owner)
        .put("inbox",JSONArray(inbox.map { it.item.json().put("sender",it.sender).put("target",it.target) })).put("memories", JSONArray(memories.map { it.json() }))
        .put("favorites",JSONArray(favorites)).put("theme",theme).put("appearance",appearance).toString()
    companion object {
        fun decode(input: String, verified:List<ManualCatalog> = emptyList()): Journal {
            val o = JSONObject(input)
            val legacy = o.getInt("version") == 1
            require(legacy || o.getInt("version") in 2..4)
            val v3=o.getInt("version")>=3
            fun decodeRow(row:JSONObject):Memory {
                if(v3) require(row.get("extra") is String)
                return Memory.read(row,legacy)
            }
            if(v3) require(o.get("desk") is String)
            val records = o.getJSONArray("memories").objects().map(::decodeRow)
            require(records.distinctBy { it.id }.size == records.size)
            require(records.all { it.id.isNotBlank() && it.title.isNotBlank() && validDate(it.date) && it.deletedAt >= 0 })
            val ids = o.getJSONArray("favorites")
            val j = Journal(records, List(ids.length()) { ids.getString(it) }.toSet(),o.getInt("theme"),o.getInt("appearance"),
                if (legacy) newId() else o.getString("owner"),
                if (legacy) emptyList() else o.getJSONArray("inbox").objects().map { Letter(it.getString("sender"), decodeRow(it),it.optString("target","")) },if (v3) o.getString("desk") else "{}",
                if(o.getInt("version")<4) emptyList() else o.getJSONArray("manual").let { list ->
                    val cache=verified.associateBy { it.raw }
                    List(list.length()) { i ->
                        val raw=list.getString(i)
                        cache[raw] ?: ManualCatalog(raw).also { it.verify() }
                    }
                })
            require(j.manual.distinctBy { it.dataset }.size==j.manual.size)
            require(j.inbox.distinctBy { it.item.inboxKey }.size == j.inbox.size)
            require(j.theme in 0..3 && j.appearance in 0..2)
            if(v3) j.mediaHashes() // Never treat malformed references as an empty media library.
            return j
        }
    }
}

fun JSONArray.objects() = List(length()) { getJSONObject(it) }
