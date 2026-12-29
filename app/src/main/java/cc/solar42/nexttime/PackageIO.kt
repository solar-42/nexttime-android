package cc.solar42.nexttime

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant

private const val packageLimit=4L*1024*1024*1024
private val hashPattern=Regex("[0-9a-f]{64}")
internal fun File.blob(hash:String) = File(this,hash.also { require(hashPattern.matches(it)) })
internal fun digest()=MessageDigest.getInstance("SHA-256")
internal fun MessageDigest.hex()=digest().joinToString("") { "%02x".format(it) }
internal fun InputStream.streamTo(out:OutputStream,limit:Long,exact:Boolean):String {
    val buffer=ByteArray(65536); val md=digest(); var left=limit
    while(left>0) {
        val read=read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
        if(read<0) { require(!exact); break }
        require(read>0); md.update(buffer,0,read); out.write(buffer,0,read); left-=read
    }
    if(!exact && left==0L) require(read()==-1)
    return md.hex()
}
internal fun File.fingerprint()=inputStream().use { it.streamTo(discard,length(),true) }
internal val discard=object:OutputStream() { override fun write(b:Int){}; override fun write(b:ByteArray,off:Int,len:Int){} }
private fun JSONObject.sum()=canonical(this).encodeToByteArray(throwOnInvalidSequence=true).sha256()
private fun JSONObject.keysAre(names:String) { require(keys().asSequence().toSet()==names.split(' ').toSet()) }
private fun List<JSONObject>.indexed()=associateBy { it.uid.also(::checkId) }.also { require(it.size==size) }
private fun JSONObject.revision(optionalTime:Boolean=false) {
    checkId(uid); checkId(getString("revisionId"))
    for(k in listOf("createdAt","updatedAt")) if(!optionalTime || !isNull(k)) Instant.parse(get(k) as String)
}
private fun JSONObject.isVersion(key:String,expected:Int) = (get(key) as? Number)?.toDouble()==expected.toDouble()
internal val mediaTypes=setOf("image/jpeg","image/png","image/webp","image/heic","image/heif","image/avif","video/mp4","video/webm","video/quicktime")
private fun entries(assets:List<JSONObject>):JSONArray {
    val files=sortedMapOf<String,JSONObject>()
    for(a in assets) {
        val mime=a.getString("mimeType"); val n=a.getLong("bytes")
        require(mime in mediaTypes && a.getString("kind")==if(mime.startsWith("video")) "video" else "photo")
        require(n in 1..packageLimit && a.getDouble("bytes")==n.toDouble() && hashPattern.matches(a.hash))
        val entry=obj("partition" to "private","sha256" to a.hash,"mimeType" to mime,"bytes" to n)
        val existing=files.put(a.hash,entry); require(existing==null || canonical(existing)==canonical(entry))
    }
    return JSONArray(files.values.toList())
}

private fun validate(root:JSONObject):Library {
    root.keysAre("format containerVersion content contentSchemaVersion contentSha256 createdAt entries generator packageId partitionsSha256 scope")
    require(root.getString("format")=="nexttime.package" && root.isVersion("containerVersion",2))
    checkId(root.getString("packageId")); Instant.parse(root.getString("createdAt")); root.getJSONObject("generator").keysAre("name version")
    val content=root.getJSONObject("content")
    content.keysAre("format schemaVersion private public")
    val pub=content.optJSONObject("public"); val part=content.optJSONObject("private")
    require(content.value("format")=="nexttime.content" && (pub!=null || content.isNull("public")) && (part!=null || content.isNull("private")))
    require(root.value("scope")==when { pub==null -> "private_content"; part==null -> "public_catalog"; else -> "combined" })
    require(content.sum()==root.value("contentSha256") && canonical(root.getJSONObject("partitionsSha256"))==canonical(obj("public" to pub?.sum(),"private" to part?.sum())))
    val catalog=pub?.let { ManualCatalog(canonical(it)).also { c -> c.verify() } }
    val publicEntries=catalog?.files.orEmpty()
    require(root.rows("entries").size<=20000)
    if(part==null) {
        require(catalog!=null && content.isVersion("schemaVersion",3) && root.isVersion("contentSchemaVersion",3))
        require(canonical(JSONArray(publicEntries))==canonical(root.getJSONArray("entries")))
        return Library("",emptyList(),"public_catalog",catalog)
    }
    val body=part.getJSONObject("content")
    val scope=part.getString("scope"); val lib=scope=="library_export"; val eventOnly=scope=="public_event"; val clips=scope=="fragments"
    support(lib || eventOnly || clips || scope=="full_event","暂不支持这种分享范围，请保留原文件。")
    val version=if(lib) 4 else 3
    require(content.isVersion("schemaVersion",version) && root.isVersion("contentSchemaVersion",version))
    require(content.getString("format")=="nexttime.content" && part.getString("format")=="nexttime.private-partition" && part.isVersion("schemaVersion",1))
    part.keysAre("format schemaVersion scope rootEventIds content"+if(lib) " exporterId" else "")
    body.keysAre("format schemaVersion events memories authors assets publicSnapshots overrides eventBindings")
    require(body.isVersion("schemaVersion",2) && body.getString("format")=="nexttime.content" && body.rows("overrides").isEmpty())
    val authors=body.rows("authors").indexed(); val events=body.rows("events").indexed(); val assets=body.rows("assets").indexed()
    val sender=when { lib -> part.getString("exporterId"); eventOnly -> ""; else -> body.rows("memories").single().value("authorId") }
    if(eventOnly) require(authors.isEmpty()) else checkId(sender)
    for(a in authors.values) { a.keysAre("id displayName"); require(a.get("displayName") is String) }
    val roots=part.getJSONArray("rootEventIds")
    require(events.size in 1..(if(lib) 2000 else 1) && roots.length()==events.size && List(roots.length()){roots.getString(it)}.toSet()==events.keys)
    val memories=body.rows("memories").indexed()
    require(memories.size<=5000 && assets.size<=20000)
    require(if(eventOnly) memories.isEmpty() else memories.values.map { it.value("eventId") }.toSet()==events.keys)
    val bindings=mutableMapOf<String,String>()
    for(b in body.rows("eventBindings")) {
        b.keysAre("authorId memoryId eventId")
        require(b.value("authorId") in authors && b.value("memoryId") in memories && b.value("eventId") in events)
        if(b.value("authorId")==sender) require(bindings.put(b.value("memoryId"),b.value("eventId"))==null)
    }
    val snapshots=body.rows("publicSnapshots").associateBy {
        it.keysAre("reference record"); val ref=it.getJSONObject("reference"); val record=it.getJSONObject("record")
        ref.keysAre("datasetId recordId recordSha256 releaseVersion revision")
        require(ref.value("datasetId")=="fddm" && ref.getInt("releaseVersion")>0)
        require(record.uid==ref.getString("recordId") && record.getInt("revision")==ref.getInt("revision") && record.sum()==ref.getString("recordSha256"))
        checkId(record.uid); canonical(ref)
    }
    require(snapshots.size==body.rows("publicSnapshots").size)
    val sources=snapshots.filterValues { it.getJSONObject("record").value("kind")=="source" }
        .entries.associate { it.value.getJSONObject("record").uid to it.key }
    val referenced=mutableSetOf<String>()
    for(a in assets.values) {
        a.keysAre("id revisionId authorId createdAt updatedAt name kind mimeType blobSha256 bytes width height durationMs occurredAt attribution publicSource")
        a.revision(optionalTime=true); a.rows("attribution"); a.value("name")
        if(a.isNull("publicSource")) require(!eventOnly && a.value("authorId") in authors)
        else {
            require(a.isNull("authorId"))
            val source=a.getJSONObject("publicSource"); source.keysAre("reference variant")
            val record=snapshots.getValue(canonical(source.getJSONObject("reference"))).getJSONObject("record")
            require(record.value("kind")=="media" && record.getJSONObject("data").rows("files").any {
                it.value("role")==source.value("variant") && it.value("sha256")==a.hash && it.value("mimeType")==a.value("mimeType") && it.getLong("bytes")==a.getLong("bytes")
            })
        }
    }
    require(canonical(JSONArray(entries(assets.values.toList()).objects()+publicEntries))==canonical(root.getJSONArray("entries")))
    val allUsed=mutableSetOf<String>(); val ids=mutableSetOf<String>(); var budget=maxManifest
    val rows:List<JSONObject?> = if(eventOnly) listOf(null) else memories.values.toList()
    val items=rows.map { m ->
        val e=if(m==null) events.values.single() else events.getValue(m.value("eventId"))
        val author=m?.value("authorId").orEmpty()
        val partial=m?.value("extent")=="fragments"
        e.keysAre("id authorId createdAt updatedAt revisionId publicRef publicMedia coverAssetId fields"); e.revision(optionalTime=eventOnly); require(if(eventOnly) e.isNull("authorId") else e.value("authorId") in authors && author in authors)
        val fields=e.getJSONObject("fields"); val loc=fields.getJSONObject("location"); val ref=e.optJSONObject("publicRef")
        fields.keysAre("title time location artistNames performanceType originalType status setlistStatus links setlist")
        fields.rows("setlist").indexed(); fields.rows("links").forEach { it.getString("url"); it.getString("title") }
        val baseline=ref?.let { snapshots.getValue(canonical(it)).getJSONObject("record").also { row -> require(row.getString("kind")=="event") } }
        val flags=m?.optJSONObject("flags"); val used=mutableSetOf<String>()
        fun use(rows:List<JSONObject>) { rows.indexed(); for(u in rows) { u.keysAre("id assetId caption"); u.value("caption"); used+=u.getString("assetId") } }
        use(e.rows("publicMedia")); require(used.all { !assets.getValue(it).isNull("publicSource") }); if(!e.isNull("coverAssetId")) require(e.getString("coverAssetId") in used)
        if(m!=null) {
            m.keysAre("id revisionId eventId authorId createdAt updatedAt extent derivedFromRevisionId personalTitle flags note coverAssetId fragments pendingMedia attribution")
            m.revision(); require(m.value("extent") in setOf("fragments","full") && (lib || clips==partial))
            if(lib && author==sender && !partial) require(e.value("authorId")==sender)
            if(partial) require(flags==null && m.isNull("note") && m.rows("pendingMedia").isEmpty() && m.rows("fragments").isNotEmpty() && ref==null && used.isEmpty())
            else {
                requireNotNull(flags).keysAre("offline online organized wish")
                require(flags.keys().asSequence().all { flags.get(it) is Boolean })
            }
            use(m.rows("pendingMedia"))
            for(f in m.rows("fragments")) {
                f.keysAre("id revisionId createdAt updatedAt title text stage place occurredAt links media coverAssetId attribution")
                f.revision(); require(ids.add(f.uid)); require(f.get("title") is String && f.get("text") is String)
                f.rows("links").forEach { it.value("url") }; use(f.rows("media"))
                if(!f.isNull("coverAssetId")) require(f.rows("media").any { it.getString("assetId")==f.getString("coverAssetId") })
            }
            if(!m.isNull("coverAssetId")) require(m.getString("coverAssetId") in used)
        }
        allUsed+=used
        val extra=obj("scope" to scope,"fields" to fields,"author" to authors[author]?.getString("displayName").orEmpty(),
            "publicMedia" to e.getJSONArray("publicMedia"),"publicCover" to e.get("coverAssetId"),"eventCreated" to e.get("createdAt"),
            "eventUpdated" to e.get("updatedAt"),"assets" to JSONArray(used.map { assets.getValue(it) }))
        if(m!=null) {
            for(k in listOf("fragments","pendingMedia","personalTitle","coverAssetId","attribution","derivedFromRevisionId","extent")) extra.put(k,m.get(k))
            if(author!=sender) extra.put("writer",author)
            if(e.value("authorId")!=author) extra.put("eventWriter",e.value("authorId"))
            val owners=listOf(m)+m.rows("fragments")+used.map(assets::getValue)
            val credited=owners.flatMap { it.rows("attribution") }.map { it.value("authorId") }+used.map { assets.getValue(it).value("authorId") }+e.value("authorId")
            val names=credited.filter { it.isNotBlank() && it!=author }.distinct().map(authors::getValue)
            if(names.isNotEmpty()) extra.put("credits",JSONArray(names))
            if(lib && author==sender && !partial) require(used.all { assets.getValue(it).value("authorId") in setOf("",sender) })
        }
        if(baseline!=null) { require(ref.getString("datasetId")=="fddm"); extra.put("baseline",baseline).put("release",ref.getInt("releaseVersion")) }
        // Retain only the public provenance reachable from this event and its media.
        val refs=linkedSetOf<String>()
        val eventRef=ref?.let(::canonical)
        if(eventRef!=null) refs+=eventRef
        for(id in used) assets.getValue(id).optJSONObject("publicSource")?.let { refs+=canonical(it.getJSONObject("reference")) }
        for(key in refs.toList()) for(src in snapshots.getValue(key).getJSONObject("record").list("sources")) {
            sources[src.value("sourceId")]?.let { refs+=it }
        }
        referenced+=refs
        val others=refs.filterNot { it==eventRef }.map(snapshots::getValue)
        if(others.isNotEmpty()) extra.put("otherSnapshots",JSONArray(others))
        val row=m ?: e
        val item=Memory(id=row.uid,eventId=baseline?.uid.orEmpty(),localEvent=e.uid,title=fields.getString("title"),city=loc.value("city"),venue=loc.value("venue"),
            date=fields.getJSONObject("time").value("date"),note=m?.value("note").orEmpty(),wish=flags?.getBoolean("wish")==true,offline=flags?.getBoolean("offline")==true,
            online=flags?.getBoolean("online")==true,organized=flags?.getBoolean("organized")==true,eventRevision=e.getString("revisionId"),revision=row.getString("revisionId"),
            created=row.value("createdAt"),updated=row.value("updatedAt"),extra=canonical(extra))
        require(item.title.isNotBlank() && item.title.length<=256 && validDate(item.date) && item.note.length<=20000)
        budget-=item.extra.toByteArray().size; support(budget>=0,sizeLimit); item
    }
    require(allUsed==assets.keys && referenced==snapshots.keys)
    return Library(sender,items,scope,catalog,bindings)
}

internal fun readPackage(source:InputStream,stage:File):Library {
    val md=digest(); val input=DataInputStream(DigestInputStream(source.buffered(),md))
    require(ByteArray(8).also { input.readFully(it) }.decodeToString()=="NTIME002")
    val size=input.readLong(); support(size in 1L..maxManifest.toLong(),sizeLimit)
    val raw=ByteArray(size.toInt()).also { input.readFully(it) }; val root=strictManifest(raw)
    require(raw.contentEquals(canonical(root).encodeToByteArray(throwOnInvalidSequence=true)))
    val plan=validate(root); val files=root.rows("entries")
    require(files.sumOf { it.getLong("bytes") }+size+48<=packageLimit)
    stage.mkdirs(); val tmp=File(stage,newId()).also { check(it.mkdir()) }
    try {
        for(entry in files) {
            val hash=entry.getString("sha256"); val n=entry.getLong("bytes")
            require(tmp.blob(hash).outputStream().use { input.streamTo(it,n,true) }==hash)
        }
        val expected=md.digest(); require(ByteArray(32).also { input.readFully(it) }.contentEquals(expected) && input.read()==-1)
        tmp.listFiles().orEmpty().forEach { check(it.renameTo(stage.blob(it.name))) }
        return plan
    } finally { tmp.deleteRecursively() }
}

internal fun writePackage(j:Journal,items:List<Memory>,seed:List<Show>,notes:Boolean,scope:String,chosen:Set<String>,vault:File,file:File,media:Boolean=true,letters:List<Letter> = emptyList()):Int {
    val active=j.active.associateBy { it.id }; require(items.all { active[it.id]==it })
    val lib=scope=="library_export"; val public=scope=="public_event"; val partial=scope=="fragments"
    require(lib || (items.size==1 && (public || partial || scope=="full_event")))
    require(lib || (letters.isEmpty() && media))
    require(items.isNotEmpty() || letters.isNotEmpty())
    val selected=items.map { if(notes || it.note.isEmpty()) it else it.copy(note="",revision=newId()) }
    val part=if(selected.isNotEmpty()) JSONObject(partition(Library(j.owner,selected),seed)).put("scope",scope)
        else emptyLibrary(j.owner)
    if(!lib) part.remove("exporterId")
    val body=part.getJSONObject("content"); val authors=body.rows("authors")
    val settings=j.settings(); val name=settings.optString("nickname").takeUnless { settings.optBoolean("anonymous",true) || it.isBlank() } ?: "NextTime 用户"
    authors.singleOrNull()?.put("displayName",name)
    val assets=linkedMapOf<String,JSONObject>(); val events=body.rows("events"); val memories=body.rows("memories")
    for((i,item) in selected.withIndex()) {
        val x=item.details(); val e=events[i]; val m=memories[i]; val fields=x.optJSONObject("fields") ?: e.getJSONObject("fields")
        val loc=fields.getJSONObject("location"); val time=fields.getJSONObject("time")
        if(loc.value("city")!=item.city || loc.value("venue")!=item.venue) for(k in listOf("coordinates","mapUrl","address")) loc.put(k,JSONObject.NULL)
        if(time.value("date")!=item.date) time.put("startsAt",JSONObject.NULL)
        loc.put("city",item.city.ifEmpty { JSONObject.NULL }).put("venue",item.venue.ifEmpty { JSONObject.NULL }); time.put("date",item.date.ifEmpty { JSONObject.NULL })
        fields.put("title",item.title)
        // Imported fields can contain private links merged into an earlier full export.
        // Rebuild the restricted projection from the pinned public event only.
        if(public || partial) fields.put("links",eventFields(item,x.optJSONObject("baseline")).getJSONArray("links").takeIf { x.has("baseline") } ?: e.getJSONObject("fields").getJSONArray("links"))
        else fields.put("links",JSONArray((fields.rows("links")+x.list("links")).distinctBy { it.getString("url") }))
        e.put("fields",fields).put("createdAt",x.optString("eventCreated",item.created)).put("updatedAt",item.updated)
        if(public) e.put("authorId",JSONObject.NULL)
        if(partial) { e.put("publicRef",JSONObject.NULL); body.put("publicSnapshots",JSONArray()) }
        else {
            e.put("publicMedia",JSONArray(x.list("publicMedia"))).put("coverAssetId",x.opt("publicCover") ?: JSONObject.NULL)
            x.list("otherSnapshots").forEach { body.getJSONArray("publicSnapshots").put(it) }
        }
        val fragments=when { public -> emptyList(); partial -> item.fragments.filter { it.uid in chosen }; else -> item.fragments }
        m.put("fragments",JSONArray(fragments))
        if(partial) {
            require(fragments.isNotEmpty()); m.put("flags",JSONObject.NULL).put("note",JSONObject.NULL).put("extent","fragments").put("derivedFromRevisionId",item.revision)
        } else if(!public) for(k in listOf("pendingMedia","coverAssetId","personalTitle","attribution")) if(x.has(k)) m.put(k,x.get(k))
        val ids=(fragments.flatMap { it.rows("media") }+m.rows("pendingMedia")+e.rows("publicMedia")).map { it.getString("assetId") }.toSet()
        for(a in item.assets.filter { it.uid in ids }) {
            if(!a.isNull("authorId")) a.put("authorId",j.owner)
            val prev=assets.put(a.uid,a); require(prev==null || canonical(prev)==canonical(a))
        }
    }
    body.put("publicSnapshots",JSONArray(body.rows("publicSnapshots").distinctBy { canonical(it.getJSONObject("reference")) }))
    if(public) body.put("authors",JSONArray()).put("memories",JSONArray())
    body.put("assets",JSONArray(assets.values.toList()))
    finishProjection(part,j,selected,letters,media,notes)
    val files=entries(body.rows("assets")); val v=if(lib) 4 else 3
    val content=obj("format" to "nexttime.content","schemaVersion" to v,"public" to null,"private" to part)
    val root=obj("containerVersion" to 2,"content" to content,"contentSchemaVersion" to v,"contentSha256" to content.sum(),
        "createdAt" to timestamp(),"entries" to files,"format" to "nexttime.package","generator" to obj("name" to "NextTime Android","version" to BuildConfig.VERSION_NAME),
        "packageId" to newId(),"partitionsSha256" to obj("private" to part.sum(),"public" to null),"scope" to "private_content")
    val raw=canonical(root).encodeToByteArray(throwOnInvalidSequence=true); support(raw.size<=maxManifest,sizeLimit)
    require(files.objects().sumOf { it.getLong("bytes") }+raw.size+48<=packageLimit)
    validate(root)
    val md=digest()
    try {
        DataOutputStream(DigestOutputStream(file.outputStream().buffered(),md)).use { out ->
            out.writeBytes("NTIME002"); out.writeLong(raw.size.toLong()); out.write(raw)
            for(entry in files.objects()) {
                val hash=entry.getString("sha256"); val src=vault.blob(hash); require(src.length()==entry.getLong("bytes"))
                require(src.inputStream().use { it.streamTo(out,src.length(),true) }==hash)
            }
            out.write(md.digest())
        }
    } catch(e:Exception) { file.delete(); throw e }
    return files.length()
}
