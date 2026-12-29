package cc.solar42.nexttime

import android.content.Context
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.OffsetDateTime

private val movieTime = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss[.SSS]X", java.util.Locale.ROOT)
    .withResolverStyle(java.time.format.ResolverStyle.STRICT)

internal fun movieDay(raw:String,zone:ZoneId):String {
    val instant=runCatching { OffsetDateTime.parse(raw,movieTime).toInstant() }.getOrNull() ?: return ""
    // A zero timestamp in a QuickTime or Unix container denotes an unspecified date.
    if(instant==Instant.parse("1904-01-01T00:00:00Z") || instant==Instant.EPOCH) return ""
    return instant.atZone(zone).toLocalDate().toString()
}
internal fun movieMime(header:ByteArray,reported:String):String =
    if(header.size>=12 && header.decodeToString(4,12)=="ftypqt  ") "video/quicktime" else reported

internal fun importAsset(context:Context,uri:Uri,folder:File,owner:String):JSONObject {
    require(uri.scheme=="content")
    folder.mkdirs()
    val tmp=File.createTempFile("take-",".tmp",folder)
    try {
        val hash=checkNotNull(context.contentResolver.openInputStream(uri)).use { source ->
            tmp.outputStream().use { source.streamTo(it, minOf(2L shl 30,folder.usableSpace-16*1024*1024),false) }
        }
        var mime=""; var width=0; var height=0; var duration:Long?=null; var day=""
        require(tmp.length()>0)
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(tmp)) { decoder,info,_ ->
                mime=info.mimeType; width=info.size.width; height=info.size.height; decoder.setTargetSize(32,32)
            }.recycle()
            day=runCatching { ExifInterface(tmp).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.take(10)?.replace(':','-') }.getOrNull().orEmpty()
        } catch (_:Exception) {
            val r=MediaMetadataRetriever()
            try {
                r.setDataSource(tmp.absolutePath)
                fun meta(k:Int)=r.extractMetadata(k).orEmpty()
                require(meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes")
                val header=ByteArray(12)
                tmp.inputStream().use { java.io.DataInputStream(it).readFully(header) }
                mime=movieMime(header,meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE))
                width=meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); height=meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
                duration=meta(MediaMetadataRetriever.METADATA_KEY_DURATION).toLong(); require(duration>0)
                val date=meta(MediaMetadataRetriever.METADATA_KEY_DATE)
                day=movieDay(date,ZoneId.systemDefault())
                checkNotNull(r.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,96,96)).recycle()
            } finally { r.release() }
        }
        require(mime in mediaTypes && width>0 && height>0)
        val now=timestamp(); val photo=duration==null
        val suffix=when(mime) { "image/jpeg" -> "jpg"; "video/quicktime" -> "mov"; else -> mime.substringAfter('/') }
        val a=obj("id" to newId(),"revisionId" to newId(),"authorId" to owner,"createdAt" to now,"updatedAt" to now,
            "name" to (if(photo) "照片.$suffix" else "视频.$suffix"),"kind" to if(photo) "photo" else "video","mimeType" to mime,
            "blobSha256" to hash,"bytes" to tmp.length(),"width" to width,"height" to height,"durationMs" to duration,
            "occurredAt" to unknownTime(),"attribution" to org.json.JSONArray(),"publicSource" to null)
        val dest=folder.blob(hash); check(tmp.renameTo(dest))
        return obj("asset" to a,"day" to day.takeIf { it.length==10 && validDate(it) }.orEmpty())
    } finally { tmp.delete() }
}
