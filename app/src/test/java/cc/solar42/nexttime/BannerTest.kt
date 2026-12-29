package cc.solar42.nexttime

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BannerTest {
    @Test fun originalSixteenNineIsNotCropped() {
        for (width in listOf(282f,354f,640f)) {
            val box=BannerCrop().frame(1600,900,width)
            assertEquals(0f,box.left,.001f); assertEquals(0f,box.top,.001f)
            assertEquals(width,box.width,.001f); assertEquals(width*9/16,box.height,.001f)
        }
    }
    @Test fun portraitAndPanoramaCanBeShownWholeOrReframed() {
        for ((w,h) in listOf(900 to 1600,3000 to 500,1200 to 900)) {
            val fit=BannerCrop(fit=true).frame(w,h,320f)
            assertTrue(fit.left>=0 && fit.top>=0 && fit.width<=320 && fit.height<=180)
            for(dir in listOf(-1f,1f)) {
                val c=BannerCrop().adjust(w,h,320f,dir*8000,dir*8000,10f)
                assertEquals(4f,c.zoom,0f)
                val b=c.frame(w,h,320f)
                assertTrue(b.left<=.001f && b.top<=.001f && b.left+b.width>=319.99f && b.top+b.height>=179.99f)
                val resized=c.frame(w,h,640f)
                assertEquals(b.top*2,resized.top,.001f); assertEquals(b.left*2,resized.left,.001f)
                assertEquals(c,BannerCrop.read(c.write(JSONObject())))
            }
        }
    }
    @Test fun legacyBannerAndUnrelatedPagesSurviveReframing() {
        val old=obj("id" to newId(),"blobSha256" to "e".repeat(64),"kind" to "photo")
        assertEquals(BannerCrop(),BannerCrop.read(old))
        val j=Journal().configure { put("banner1",old); put("banner2",old) }
        val updated=j.configure { put("banner1",BannerCrop(fit=true).write(old)) }
        val x=Journal.decode(updated.encode()).settings()
        assertTrue(BannerCrop.read(x.getJSONObject("banner1")).fit)
        assertFalse(BannerCrop.read(x.getJSONObject("banner2")).fit)
        assertEquals(old.hash,x.getJSONObject("banner1").hash)
    }
    @Test fun calendarOnlyExpandsPartialDatesForDisplay() {
        val today=LocalDate.of(2026,12,29)
        assertEquals(today,calendarStart("",today)); assertEquals(today,calendarStart("2026-02-30",today))
        assertEquals("2024-02-29",calendarStart("2024-02-29",today).toString())
        assertEquals("2024-02-01",calendarStart("2024-02",today).toString())
        assertEquals("2024-01-01",calendarStart("2024",today).toString())
    }
}
