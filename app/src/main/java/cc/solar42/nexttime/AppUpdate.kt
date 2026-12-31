package cc.solar42.nexttime

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal const val updateSite="https://nexttime.solar42.cc/downloads/"
internal const val releasePackage="cc.solar42.nexttime"
internal const val updateManifestLimit=16384
internal fun checkDue(enabled:Boolean,last:Long,now:Long)=enabled && (last==0L || last>now || now-last>=86400000L)

internal data class ApkIdentity(val pkg:String,val code:Long,val name:String,val signer:String)
internal data class AppRelease(val code:Int,val name:String,val size:Int,val sha256:String,val notes:String) {
    // Only a three-component version can affect the path. No remote URL or redirects.
    val url get()="${updateSite}NextTime-$name.apk"
    fun newerThan(current:Long)=code>current
    fun requireUpgrade(installed:ApkIdentity,candidate:ApkIdentity) {
        require(installed.pkg==releasePackage && newerThan(installed.code))
        require(installed.signer.isNotBlank() && candidate==ApkIdentity(releasePackage,code.toLong(),name,installed.signer))
    }
    fun verifyBytes(input:InputStream,out:OutputStream?=null,progress:(Int)->Unit={}) {
        val digest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(65536)
        var total=0
        while(true) {
            val n=input.read(buffer)
            if(n<0) break
            require(n>0 && n<=size-total)
            out?.write(buffer,0,n); digest.update(buffer,0,n); total+=n
            progress((total*100L/size).toInt())
        }
        require(total==size && digest.digest().joinToString("") { "%02x".format(it) }==sha256)
    }
}
internal fun parseAppRelease(raw:ByteArray):AppRelease {
    require(raw.size in 1..updateManifestLimit)
    val json=strictManifest(raw)
    fun integer(key:String,max:Int):Int {
        val n=json.get(key) as Double
        require(n in 1.0..max.toDouble() && n==n.toInt().toDouble())
        return n.toInt()
    }
    require(json.length()==6 && json.get("packageName")==releasePackage)
    val name=json.get("versionName") as String
    require(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}").matches(name))
    val digest=json.get("sha256") as String
    require(Regex("[a-f0-9]{64}").matches(digest))
    val notes=json.get("notes") as String
    require(notes.length<=1000)
    return AppRelease(integer("versionCode",2100000000),name,integer("size",256*1024*1024),digest,notes)
}
