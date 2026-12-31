package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class AppUpdateTest {
    private val payload=ByteArray(150000) { it.toByte() }
    private val json="""{"packageName":"cc.solar42.nexttime","versionCode":17,"versionName":"1.0.2","size":150000,"sha256":"${payload.sha256()}","notes":"修复"}"""
    private fun parse(text:String=json)=parseAppRelease(text.toByteArray())
    private fun reject(block:()->Unit) { assertTrue(runCatching(block).isFailure) }

    @Test fun fixedSiteAndNewerBuildOnly() {
        val r=parse()
        assertEquals("https://nexttime.solar42.cc/downloads/NextTime-1.0.2.apk",r.url)
        assertTrue(r.newerThan(16)); assertFalse(r.newerThan(17)); assertFalse(r.newerThan(18))
    }
    @Test fun strictMetadata() {
        for(bad in listOf(json.replace("nexttime","other"),json.replace("1.0.2","../evil"),json.replace("17,","17.1,"),
            json.replace(":17,",":\"17\","),json.replace("150000,","0,"),json.replace("150000,","999999999,"),
            json.replace(payload.sha256(),"bad"),json.replace("{","{\"size\":1,"),json.replace("{","{\"url\":\"https://other\","),json+" ".repeat(65536))) reject { parse(bad) }
    }
    @Test fun bytesMustMatchBeforeInstallation() {
        val sink=ByteArrayOutputStream(); val percents=mutableListOf<Int>()
        parse().verifyBytes(payload.inputStream(),sink) { percents.add(it) }
        assertArrayEquals(payload,sink.toByteArray()); assertEquals(100,percents.last())
        for(bad in listOf(payload+1.toByte(),payload.copyOf(payload.size-1),payload.clone().apply { this[1]=2 }))
            reject { parse().verifyBytes(bad.inputStream()) }
        reject { parse().verifyBytes(payload.inputStream()) { error("cancel") } }
    }
    @Test fun checkBothIdentitiesAndSignatures() {
        val old=ApkIdentity("cc.solar42.nexttime",16,"1.0.1","signer")
        val next=old.copy(code=17,name="1.0.2")
        parse().requireUpgrade(old,next)
        for(bad in listOf(next.copy(pkg="other"),next.copy(code=18),next.copy(name="1.0.3"),next.copy(signer="other")))
            reject { parse().requireUpgrade(old,bad) }
        reject { parse().requireUpgrade(next,next) }
        reject { parse().requireUpgrade(old.copy(pkg="cc.solar42.nexttime.debug"),next) }
    }
    @Test fun autoCheckIsOptInAndThrottledEvenAfterFailure() {
        val now=200000000L
        assertFalse(checkDue(false,0,now)); assertTrue(checkDue(true,0,now))
        assertFalse(checkDue(true,now-86399999,now)); assertTrue(checkDue(true,now-86400000,now))
        assertTrue(checkDue(true,now+1,now))
    }
}
