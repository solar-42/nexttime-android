package cc.solar42.nexttime

import org.json.JSONObject
import java.io.*
import java.net.URL
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

internal const val catalogCap=16*1024*1024
internal fun InputStream.bounded(limit:Int):ByteArray {
    val out=ByteArrayOutputStream(); val buffer=ByteArray(32768)
    while(true) {
        val n=read(buffer); if(n<0) break
        require(n>0 && out.size()+n<=limit); out.write(buffer,0,n)
    }
    return out.toByteArray()
}
internal class Mirror(val version:Int,val hash:String,val rows:Map<String,String>) {
    init {
        val state=rows.toSortedMap().entries.joinToString("") { (id,json) -> "$id\t${json.toByteArray().sha256()}\n" }
        require(state.toByteArray().sha256()==hash)
    }
    fun shows()=projectShows(rows.values.map(::JSONObject),version)
    fun bytes()=("$version\n$hash\n"+rows.values.joinToString("\n")).toByteArray().also { require(it.size<=catalogCap+128) }
    companion object {
        fun decode(bytes:ByteArray):Mirror {
            val lines=bytes.decodeToString(throwOnInvalidSequence=true).lines()
            return Mirror(lines[0].toInt(),lines[1],lines.drop(2).associateBy { JSONObject(it).uid })
        }
    }
}
internal fun refresh(old:Mirror?,get:(String)->ByteArray):Mirror {
    val channel=strictManifest(get("latest.json").also { require(it.size<=65536) })
    val v=channel.getInt("releaseVersion")
    fun verify(doc:JSONObject,type:String) {
        require(doc.getString("datasetId")=="fddm" && doc.getInt("protocolVersion")==3 && doc.getString("documentType")==type &&
            v in 1..999999999 && doc.getInt("releaseVersion")==v)
    }
    verify(channel,"channel")
    if(old!=null && v<=old.version) return old
    fun checked(ref:JSONObject,name:String,max:Int):ByteArray {
        val path="releases/$v/$name"; val size=ref.getInt("bytes")
        require(size in 1..max && ref.getString("path")==path)
        return get(path).also { require(it.size==size && it.sha256()==ref.getString("sha256")) }
    }
    val m=strictManifest(checked(channel.getJSONObject("manifest"),"manifest.json",1048576)); verify(m,"manifest")
    require(m.getInt("recordSchemaVersion")==1 && m.getJSONObject("media").getInt("fileCount")==0)
    fun apply(ref:JSONObject,name:String,base:Map<String,String>,count:Int):Mirror {
        val n=ref.getInt("uncompressedBytes"); require(n in 1..catalogCap)
        val data=GZIPInputStream(checked(ref,name,catalogCap).inputStream()).use { it.bounded(n) }; require(data.size==n)
        val rows=base.toMutableMap(); val changed=mutableSetOf<String>()
        data.decodeToString(throwOnInvalidSequence=true).trimEnd().lineSequence().forEach { line ->
            val row=strictManifest(line.toByteArray()); val id=row.uid; checkId(id)
            require(changed.add(id) && row.getInt("revision")>0)
            base[id]?.let { require(row.getInt("revision")>JSONObject(it).getInt("revision")) }
            rows[id]=canonical(row)
        }
        require(changed.size==count && rows.size==m.getInt("recordCount"))
        require(rows.values.count { JSONObject(it).getString("kind")!="tombstone" }==m.getInt("activeRecordCount"))
        return Mirror(v,m.getString("stateSha256"),rows)
    }
    if(old!=null) {
        val delta=m.rows("deltas").singleOrNull { it.getInt("fromVersion")==old.version && it.getString("fromStateSha256")==old.hash }
        if(delta!=null) try { return apply(delta.getJSONObject("file"),"delta-from-${old.version}.ndjson.gz",old.rows,delta.getInt("changedRecordCount")) }
        catch (_:Exception) { /* Retry from the verified snapshot, never from a partial merge. */ }
    }
    return apply(m.getJSONObject("snapshot"),"snapshot.ndjson.gz",emptyMap(),m.getInt("recordCount"))
}
internal fun downloadCatalog(path:String):ByteArray {
    check(BuildConfig.ONLINE)
    val limit=when { path=="latest.json" -> 65536; path.endsWith(".json") -> 1048576; else -> catalogCap }
    val request=URL("https://fddm.pyln.fun/catalog/$path").openConnection() as HttpsURLConnection
    return try {
        request.instanceFollowRedirects=false; request.connectTimeout=8000; request.readTimeout=15000
        request.setRequestProperty("Accept-Encoding","identity")
        require(request.responseCode==200 && request.contentLengthLong<=limit)
        request.inputStream.use { it.bounded(limit) }
    } finally { request.disconnect() }
}
