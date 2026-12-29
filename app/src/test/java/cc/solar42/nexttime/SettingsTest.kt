package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SettingsTest {
    @Test fun legacyIdentityAndBannerSurviveChangingAvatar() {
        val image=obj("id" to newId(),"blobSha256" to "d".repeat(64),"kind" to "photo")
        val old=Journal(theme=2,appearance=2).configure {
            put("nickname","观众"); put("avatar",image); put("banner1",image)
        }
        val changed=Journal.decode(old.withEmoji("🎧").encode())
        assertEquals("观众",changed.settings().displayName)
        assertEquals("🎧",changed.settings().avatarEmoji)
        assertFalse(changed.settings().has("avatar"))
        assertEquals(image.hash,changed.settings().getJSONObject("banner1").hash)
        assertEquals(old.mediaHashes(),changed.mediaHashes())
        assertEquals(2,changed.theme); assertEquals(2,changed.appearance)
        assertEquals("听歌的人",Journal().settings().displayName)
        assertEquals("🌿",Journal().settings().avatarEmoji)
    }
    @Test fun displayIdentityDoesNotDefeatAnonymousExport() {
        val dir=File("build/interop/identity").apply { mkdirs() }
        val m=Memory(title="演出")
        val j=Journal(listOf(m)).withEmoji("🎧").configure { put("nickname","仅限本机") }
        for(hide in listOf(true,false)) {
            val out=File(dir,"identity.nexttime")
            writePackage(if(hide) j else j.configure { put("anonymous",false) },j.active,emptyList(),true,"library_export",emptySet(),dir,out)
            val text=out.readBytes().decodeToString()
            assertEquals(!hide,"仅限本机" in text)
            assertEquals(hide,"NextTime 用户" in text)
            assertFalse("🎧" in text)
        }
    }
}
