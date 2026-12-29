package cc.solar42.nexttime

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class MediaGroupTest {
    private fun asset(key:String,kind:String="photo")=obj("id" to newId(),"blobSha256" to key.repeat(64),"kind" to kind)
    private fun Journal.withShelf(vararg photos:org.json.JSONObject)=configure {
        put("shelf",JSONArray(photos.map { obj("asset" to it) }))
    }
    @Test fun pendingFirstThenEachShowKeepsItsOwnCopyInUsageOrder() {
        val photo=asset("a"); val dup=asset("a"); val movie=asset("b","video"); val pending=asset("c")
        val recent=Memory(title="晚场",date="2025").withClips(listOf(clip("","",listOf(movie,photo,dup))),listOf(photo,dup,movie))
        val earlier=Memory(title="早场",date="2024").withClips(listOf(clip("","",listOf(photo))),listOf(photo))
        val j=Journal(listOf(earlier,recent)).withShelf(photo,pending,pending)
        val all=j.mediaGroups(MediaFilter.All)
        assertEquals(listOf(null,recent.id,earlier.id),all.map { it.memory?.id })
        assertEquals(listOf(movie.uid,photo.uid),all[1].assets.map { it.uid })
        assertEquals(listOf(pending.uid),j.mediaGroups(MediaFilter.Pending).single().assets.map { it.uid })
        assertEquals(3,j.mediaGroups(MediaFilter.Photo).size)
        assertEquals(movie.uid,j.mediaGroups(MediaFilter.Video).single().assets.single().uid)
    }
    @Test fun ignoredDeletedAndPublicOnlyDoNotTurnIntoPersonalGroups() {
        val photo=asset("a"); val ignored=asset("b"); val shared=asset("c")
        val deleted=Memory(title="移除",deletedAt=1).withClips(listOf(clip("","",listOf(photo))),listOf(photo))
        val publicOnly=Memory(title="档案").editDetails {
            put("assets",JSONArray(listOf(shared))); put("publicMedia",JSONArray(listOf(usage(shared))))
        }
        val j=Journal(listOf(deleted,publicOnly)).configure {
            put("shelf",JSONArray(listOf(obj("asset" to photo),obj("asset" to ignored,"ignored" to true))))
        }
        assertTrue(j.mediaGroups(MediaFilter.All).isEmpty())
    }
}
