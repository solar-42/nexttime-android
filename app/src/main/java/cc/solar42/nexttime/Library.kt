package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class LibraryProblem(val reason: String): Exception()
internal fun support(ok: Boolean, reason: String) { if (!ok) throw LibraryProblem(reason) }
internal const val unsupported = "这份文件包含暂不支持的内容，未导入。请保留原件。"
internal const val sizeLimit = "超出本版容量限制，请分批导出（每份最多 2,000 场，清单最多 8 MiB）。"
internal const val maxManifest = 8 * 1024 * 1024
internal fun obj(vararg fields: Pair<String,Any?>) = JSONObject().apply {
    for ((k,v) in fields) put(k,v ?: JSONObject.NULL)
}
// The journal is currently persisted and verified as a whole. Bound cumulative
// imports before building a second full JSON tree, including trash and letters.
internal fun Journal.checkImportBudget() {
    val reason = "导入后将超过本版容量（含收件和最近删除共 5,000 条，记录内容 8 MiB）。本次未写入，请保留原件。"
    support(memories.size + inbox.size <= 5000, reason)
    var remaining = 8 * 1024 * 1024
    fun count(row: JSONObject) {
        remaining -= row.toString().encodeToByteArray().size
        support(remaining >= 0, reason)
    }
    for (memory in memories) count(memory.json())
    for (letter in inbox) count(letter.item.json().put("sender",letter.sender))
}

private fun String.nonempty() = ifEmpty { null }
internal fun JSONObject.value(key:String) = if (isNull(key)) "" else get(key) as String
internal fun JSONObject.rows(key:String) = getJSONArray(key).objects()
internal fun checkId(id:String) { require(id.length == 36 && UUID.fromString(id).toString() == id) }

// Mirrors the iOS 1.1.0 library projection for the pinned r8 dataset only. A public
// record UUID is NOT the private event UUID. Never manufacture a snapshot from UI text.
internal fun eventFields(m: Memory, record: JSONObject?): JSONObject {
    val data = record?.getJSONObject("data")
    val time = data?.getJSONObject("time") ?: obj("startsAt" to null,"timeZone" to null)
    if (time.value("date") != m.date) time.put("startsAt",JSONObject.NULL)
    time.put("date",m.date.nonempty() ?: JSONObject.NULL)
    val location = data?.getJSONObject("location") ?: obj("mode" to "physical","address" to null,
        "countryCode" to null,"region" to null,"coordinates" to null,"mapUrl" to null)
    if (location.value("city") != m.city || location.value("venue") != m.venue) {
        location.put("coordinates",JSONObject.NULL).put("mapUrl",JSONObject.NULL).put("address",JSONObject.NULL)
    }
    location.put("city",m.city.nonempty() ?: JSONObject.NULL).put("venue",m.venue.nonempty() ?: JSONObject.NULL)
    val links = data?.rows("links").orEmpty().map { obj("title" to it.getString("label"),"url" to it.getString("url")) }
    val songs = data?.rows("setlist").orEmpty().map {
        obj("id" to it.get("id"),"position" to it.get("position"),"section" to it.get("section"),
            "note" to it.get("note"),"performerNames" to JSONArray(),"parts" to it.getJSONArray("parts"))
    }
    return obj("title" to m.title,"time" to time,"location" to location,"artistNames" to JSONArray(),
        "performanceType" to data?.get("performanceType"),"originalType" to data?.get("originalType"),
        "status" to (data?.get("status") ?: "unknown"),"setlistStatus" to (data?.get("setlistStatus") ?: "unknown"),
        "links" to JSONArray(links),"setlist" to JSONArray(songs))
}

private fun checkItem(m:Memory) {
    listOf(m.id,m.localEvent,m.revision,m.eventRevision).forEach(::checkId)
    Instant.parse(m.created); Instant.parse(m.updated)
    require(m.title.isNotBlank() && validDate(m.date) && m.deletedAt==0L)
    support(m.title.length<=256 && m.city.length<=100 && m.venue.length<=256 && m.note.length<=20000,unsupported)
}

internal fun partition(plan:Library,shows:List<Show>):String {
    checkId(plan.sender)
    val catalog = shows.associateBy { it.id }
    val linked = mutableSetOf<String>()
    val roots = linkedSetOf<String>(); val ids = mutableSetOf<String>()
    val events = mutableListOf<String>(); val memories = mutableListOf<String>(); val snapshots = mutableListOf<String>()
    var size = 0
    support(plan.items.size in 1..2000,sizeLimit)
    for (m in plan.items) {
        checkItem(m); require(roots.add(m.localEvent) && ids.add(m.id))
        var ref: JSONObject? = null
        var record: JSONObject? = null
        if (m.eventId.isNotEmpty() && !m.eventId.startsWith("local:")) {
            support(linked.add(m.eventId),"同一演出关联了多条回忆，请分开导出或恢复，以免另一端跳过重复场次。")
            val show = catalog[m.eventId]
            val pinned = JSONObject(m.extra).optJSONObject("baseline")
            if (pinned==null && (show==null || show.version!=8)) throw LibraryProblem("缺少匹配的 r8 演出档案，不能完整还原。请保留原文件。")
            record = pinned ?: JSONObject(show!!.baseline)
            ref = obj("datasetId" to "fddm","recordId" to m.eventId,"revision" to record.getInt("revision"),
                "releaseVersion" to JSONObject(m.extra).optInt("release",8),"recordSha256" to canonical(record).encodeToByteArray().sha256())
            // Serialize before projecting private overrides onto the disposable record.
            snapshots += canonical(obj("record" to record,"reference" to ref)); size += snapshots.last().length
        }
        events += canonical(obj("id" to m.localEvent,"revisionId" to m.eventRevision,"authorId" to plan.sender,
            "createdAt" to m.created,"updatedAt" to m.updated,"publicRef" to ref,"publicMedia" to JSONArray(),
            "coverAssetId" to null,"fields" to eventFields(m,record)))
        memories += canonical(obj("id" to m.id,"eventId" to m.localEvent,"authorId" to plan.sender,
            "createdAt" to m.created,"updatedAt" to m.updated,"revisionId" to m.revision,"extent" to "full",
            "personalTitle" to null,"coverAssetId" to null,"derivedFromRevisionId" to null,"note" to m.note.nonempty(),
            "flags" to obj("wish" to m.wish,"offline" to m.offline,"online" to m.online,"organized" to m.organized),
            "fragments" to JSONArray(),"pendingMedia" to JSONArray(),"attribution" to JSONArray()))
        size += events.last().length + memories.last().length
        support(size <= maxManifest,sizeLimit)
    }
    val author = obj("displayName" to "NextTime 用户","id" to plan.sender)
    // Join already canonicalized records; do not hold two full JSON trees for a large library.
    return buildString {
        append("""{"content":{"assets":[],"authors":[${canonical(author)}],"eventBindings":[],"events":[""")
        events.joinTo(this,","); append("""],"format":"nexttime.content","memories":[""")
        memories.joinTo(this,","); append("""],"overrides":[],"publicSnapshots":[""")
        snapshots.joinTo(this,","); append("""],"schemaVersion":2},"exporterId":"${plan.sender}","format":"nexttime.private-partition","rootEventIds":${canonical(JSONArray(roots))},"schemaVersion":1,"scope":"library_export"}""")
    }
}

private fun manifest(plan:Library,shows:List<Show>,id:String,created:String,generator:JSONObject):ByteArray {
    checkId(id); Instant.parse(created)
    require(generator.length()==2 && listOf("name","version").all { (generator.get(it) as String).length in 1..300 })
    val part = partition(plan,shows)
    val content = """{"format":"nexttime.content","private":$part,"public":null,"schemaVersion":4}"""
    val hash = content.encodeToByteArray().sha256()
    val privateHash = part.encodeToByteArray().sha256()
    return """{"containerVersion":2,"content":$content,"contentSchemaVersion":4,"contentSha256":"$hash","createdAt":${canonical(created)},"entries":[],"format":"nexttime.package","generator":${canonical(generator)},"packageId":"$id","partitionsSha256":{"private":"$privateHash","public":null},"scope":"private_content"}"""
        .encodeToByteArray(throwOnInvalidSequence=true).also { support(it.size<=maxManifest,sizeLimit) }
}

fun exportLibrary(j:Journal,selected:List<Memory>,shows:List<Show>,notes:Boolean):ByteArray {
    val active = j.active.associateBy { it.id }
    require(selected.isNotEmpty() && selected.all { active[it.id]==it })
    val items = selected.map { if (notes || it.note.isEmpty()) it else it.copy(note="",revision=newId()) }
    return envelope(manifest(Library(j.owner,items),shows,newId(),Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
        obj("name" to "NextTime Android","version" to BuildConfig.VERSION_NAME)))
}

fun readLibrary(input: java.io.InputStream, shows:List<Show>):Library {
    val raw = readEnvelope(input)
    val root = strictManifest(raw)
    support(root.getInt("contentSchemaVersion")==4 && root.getJSONArray("entries").length()==0,unsupported)
    val part = root.getJSONObject("content").getJSONObject("private")
    support(part.getString("scope")=="library_export",unsupported)
    val body = part.getJSONObject("content")
    support(body.getJSONArray("memories").length() in 1..2000,sizeLimit)
    val events = body.rows("events").associateBy { it.getString("id") }
    val items = body.rows("memories").map { row ->
        val event = events.getValue(row.getString("eventId"))
        val fields = event.getJSONObject("fields"); val place = fields.getJSONObject("location")
        val flags = row.getJSONObject("flags")
        Memory(id=row.getString("id"),localEvent=event.getString("id"),eventRevision=event.getString("revisionId"),
            eventId=event.optJSONObject("publicRef")?.getString("recordId").orEmpty(),revision=row.getString("revisionId"),
            created=row.getString("createdAt"),updated=row.getString("updatedAt"),title=fields.getString("title"),
            city=place.value("city"),venue=place.value("venue"),date=fields.getJSONObject("time").value("date"),note=row.value("note"),
            offline=flags.getBoolean("offline"),online=flags.getBoolean("online"),wish=flags.getBoolean("wish"),organized=flags.getBoolean("organized"))
    }
    val plan = Library(part.getString("exporterId"),items)
    // Fail closed: every byte, including hashes, author bindings, references, snapshots,
    // field types and order, must be reproducible from the data we actually retain.
    val rebuilt = manifest(plan,shows,root.getString("packageId"),root.getString("createdAt"),root.getJSONObject("generator"))
    support(raw.contentEquals(rebuilt),"文件校验不一致，或包含本版无法完整还原的字段、片段或其他作者的回忆。未导入，请保留原件。")
    return plan
}
