package cc.solar42.nexttime

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

private val magic = "NTIME002".encodeToByteArray()
internal fun envelope(raw:ByteArray):ByteArray {
    require(raw.size in 1..maxManifest)
    val buffer = ByteBuffer.allocate(raw.size+48).put(magic).putLong(raw.size.toLong()).put(raw)
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(buffer.array(),0,buffer.position())
    return buffer.put(digest.digest()).array()
}

// Text-only profile: no payload is allowed, so never read an arbitrary-size media stream.
internal fun readEnvelope(stream:InputStream):ByteArray {
    val input = DataInputStream(stream.buffered())
    val prefix = ByteArray(16).also { input.readFully(it) }
    require(prefix.copyOf(8).contentEquals(magic))
    val length = ByteBuffer.wrap(prefix).getLong(8)
    support(length in 1L..maxManifest.toLong(),sizeLimit)
    val raw = ByteArray(length.toInt()).also { input.readFully(it) }
    val tail = ByteArray(32).also { input.readFully(it) }
    support(input.read()==-1,"文件包含媒体或额外数据，暂不能完整导入。请保留原件。")
    val digest = MessageDigest.getInstance("SHA-256").apply { update(prefix) }.digest(raw)
    require(tail.contentEquals(digest))
    return raw
}

// org.json's Android tokenizer is permissive and unbounded. Limit structure before
// allocation and reject duplicate names, invalid UTF-8, comments and trailing tokens.
internal fun strictManifest(raw:ByteArray):JSONObject {
    val input = JsonReader(raw.decodeToString(throwOnInvalidSequence=true).reader()).apply { strictness=Strictness.STRICT }
    var remaining = 350_000
    fun read(depth:Int):Any {
        support(depth<=24 && --remaining>=0,sizeLimit)
        return when(input.peek()) {
            JsonToken.BEGIN_OBJECT -> JSONObject().apply {
                input.beginObject()
                while (input.hasNext()) {
                    val name = input.nextName(); require(name.length<=64 && !has(name) && length()<64)
                    put(name,read(depth+1))
                }
                input.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JSONArray().apply {
                input.beginArray(); while(input.hasNext()) { support(length()<20000,sizeLimit); put(read(depth+1)) }; input.endArray()
            }
            JsonToken.NULL -> { input.nextNull(); JSONObject.NULL }
            JsonToken.STRING -> input.nextString().also { require(it.length<=100000) }
            JsonToken.BOOLEAN -> input.nextBoolean()
            JsonToken.NUMBER -> input.nextDouble().also { require(it.isFinite()) }
            else -> error("Invalid JSON token")
        }
    }
    val root = read(0) as JSONObject
    require(input.peek()==JsonToken.END_DOCUMENT)
    return root
}

// Canonical JSON for the supported profile (integers and pinned r8 coordinates).
// Never use JSONObject.toString() here: Android escapes '/' and differs from the JVM.
internal fun canonical(value:Any):String = buildString {
    fun quote(s:String) {
        append('"')
        for (c in s) when(c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\b' -> append("\\b"); '\u000c' -> append("\\f")
            '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c<' ') append("\\u" + c.code.toString(16).padStart(4,'0')) else append(c)
        }
        append('"')
    }
    fun write(v:Any) {
        when(v) {
            JSONObject.NULL -> append("null")
            is String -> quote(v)
            is Boolean -> append(v)
            is Number -> append(v.toString().toBigDecimal().stripTrailingZeros().toPlainString())
            is JSONObject -> {
                append('{')
                v.keys().asSequence().sorted().forEachIndexed { i,key ->
                    if (i>0) append(','); quote(key); append(':'); write(v.get(key))
                }; append('}')
            }
            is JSONArray -> {
                append('['); for(i in 0 until v.length()) { if(i>0) append(','); write(v.get(i)) }; append(']')
            }
            else -> error("Invalid JSON value")
        }
    }
    write(value)
}
