package cc.solar42.nexttime

import java.nio.ByteBuffer
import java.security.MessageDigest
import org.json.JSONObject

// Test-only envelope reader for small, synthetic Swift and JS fixtures. Not an importer.
fun inspectArchive(data: ByteArray): JSONObject {
    require(data.size >= 48)
    val buf = ByteBuffer.wrap(data)
    require(ByteArray(8).also { buf.get(it) }.decodeToString() == "NTIME002")
    val length = buf.long
    require(length in 1L..(16L shl 20) && length <= buf.remaining()-32)
    val manifest = JSONObject(ByteArray(length.toInt()).also { buf.get(it) }.decodeToString(throwOnInvalidSequence=true))
    require(manifest.getString("format") == "nexttime.package" && manifest.getInt("containerVersion") == 2)
    val version = manifest.getInt("contentSchemaVersion")
    val content = manifest.getJSONObject("content")
    require(version in 3..4 && version == content.getInt("schemaVersion"))
    require(version != 4 || content.getJSONObject("private").getString("scope") == "library_export")
    for (entry in manifest.getJSONArray("entries").objects()) {
        val size = entry.getLong("bytes")
        require(size in 0L..(buf.remaining()-32).toLong())
        val media = ByteArray(size.toInt()).also { buf.get(it) }
        require(media.sha256() == entry.getString("sha256"))
    }
    require(buf.remaining() == 32)
    val hash = MessageDigest.getInstance("SHA-256").apply { update(data,0,buf.position()) }.digest()
    require(hash.contentEquals(ByteArray(32).also { buf.get(it) }))
    return manifest
}
