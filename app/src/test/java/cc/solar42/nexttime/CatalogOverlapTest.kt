package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test

class CatalogOverlapTest {
    private val id=newId()
    private val local="local:fddm:$id"
    private val show=Show(id,"巡演","2026-12-01","上海","剧场","歌手",point=VenuePoint(31.2,121.5,"GCJ02"))
    private val old=show.copy(id=local,title="旧标题",version=0)
    private val mine=Memory(eventId=local,title="手动回忆",offline=true,online=true,city=show.city,venue=show.venue)
    private val official=show.draft().copy(offline=true,online=true)
    private val url="https://www.bilibili.com/video/BV1T6KD66EYH"

    @Test fun existingFavoritesAndVisitsCountOneEventNotOnePerSource() {
        val j=Journal.decode(Journal(listOf(mine,official),setOf(local,id)).encode())
        assertEquals(2,j.active.size)
        assertEquals(1,j.visits(false).size)
        assertEquals(1,j.visits(true).size)
        assertEquals(2,j.favorites.size)
    }
    @Test fun oldFavoriteVisibleOnOfficialShow() {
        assertTrue(Filters(favoritesOnly=true).matches(show,setOf(local)))
        assertTrue(Filters(favoritesOnly=true).matches(old,setOf(id)))
    }
    @Test fun videoMatchesAcrossCatalogs() {
        assertEquals(id,matchVideo(parseVideo(url)!!,listOf(id),listOf(local)))
    }
    @Test fun inboxCanLinkSingleLocalMemoryWithoutChangingItsKey() {
        val incoming=Library(newId(),listOf(show.draft()),"full_event")
        val j=Journal(listOf(mine)).accept(incoming,false)
        assertEquals(mine.id,j.inbox.single().target)
        assertEquals(local,j.active.single().eventId)
    }
    @Test fun overlapOnlyHidesMatchingManualIds() {
        val other=old.copy(id="local:other:$id")
        val unique=old.copy(id="local:fddm:${newId()}",title=show.title)
        val manual=listOf(old,other,unique)
        for(rows in listOf(manual+show,listOf(show)+manual)) {
            val listing=CatalogListing(rows)
            assertEquals(setOf(show,other,unique),listing.shows.toSet())
            assertEquals(show,listing.find(local))
            assertEquals(old,listing.localCopy(id))
            assertEquals(3,catalogPins(listing.shows).groups.single().marker.count)
            assertEquals(listOf(other),listing.shows.filter { Filters(query="旧标题").matches(it,emptySet()) })
        }
        val reverted=CatalogListing(manual)
        assertEquals(old,reverted.find(id)); assertNull(reverted.localCopy(local))
        assertFalse(other.isFavorite(setOf(id)))
        assertEquals("local:fddm:other",showKey("local:fddm:other"))
        assertEquals(setOf(other.id),Journal(favorites=setOf(local,id,other.id)).toggleFavorite(show).favorites)
        assertEquals(setOf(local),Journal().toggleFavorite(old).favorites)
    }
    @Test fun bothMemoriesSurviveDeleteRestoreAndIndependentVisitsAreSeparate() {
        val own=Memory(id=id,offline=true)
        val j=Journal(listOf(mine,official,own))
        assertEquals(listOf(official,mine),j.forShow(id))
        assertEquals(2,j.visits(false).size)
        val deleted=j.save(official.copy(deletedAt=1))
        assertEquals(listOf(mine),deleted.forShow(id))
        assertEquals(1,visitPins(deleted.visits(true),listOf(show)).groups.size)
        assertEquals(listOf(official,mine),deleted.save(official).forShow(local))
    }
    @Test fun onlyCurrentPublicLinksAndUniqueTargetsCanWrite() {
        val link=parseVideo(url)!!
        val match=show.copy(baseline="""{"data":{"links":[{"url":"$url"}]}}""")
        val inherited=mine.copy(extra="""{"fields":{"links":[{"url":"$url"}]}}""")
        val one=Journal(listOf(inherited))
        assertNull(one.videoTarget(link,listOf(show)))
        assertEquals(inherited,one.videoTarget(link,listOf(match)))
        assertNull(one.save(official).videoTarget(link,listOf(match)))
        assertNull(one.save(inherited.copy(deletedAt=1)).videoTarget(link,listOf(match)))
        assertEquals(1,one.fileVideo(link,null).settings().list("videos").size)
    }
    @Test fun ambiguousVideoAndInboxDoNotPickAMemoryByOrder() {
        val link=parseVideo(url)!!
        val j=Journal().fileVideo(link,mine).save(official)
        val target=j.videoTarget(link,emptyList())
        assertNull(target)
        val pending=j.fileVideo(link.copy(title="补全标题"),target)
        assertEquals(j.memories,pending.memories)
        assertEquals(1,pending.settings().list("videos").size)
        val incoming=Library(newId(),listOf(show.draft()),"full_event")
        assertEquals("",j.accept(incoming,false).inbox.single().target)
        val explicit=incoming.copy(bindings=mapOf(incoming.items.single().id to mine.localEvent))
        assertEquals(mine.id,j.accept(explicit,false).inbox.single().target)
    }
    @Test fun oldVideoOnlyBelongsToManualDetailWhileOfficialIsVisible() {
        val copy=old.copy(baseline="""{"data":{"links":[{"url":"$url","label":"旧版独有标题"}]}}""")
        val visible=CatalogListing(listOf(copy,show)).shows
        assertNull(catalogVideoTitle(url,visible))
        assertNull(Journal().videoTarget(parseVideo(url)!!,visible))
        assertEquals("旧版独有标题",catalogVideoTitle(url,CatalogListing(listOf(copy)).shows))
    }
    @Test fun realR6WithR8AndR9RoundTripsBothMemories() {
        val root=java.io.File("build/interop")
        org.junit.Assume.assumeTrue(listOf("fddm-public-r6.nexttime","releases/r8/latest.json","releases/r9/latest.json").all { root.resolve(it).isFile })
        val manual=root.resolve("fddm-public-r6.nexttime").inputStream().use { readPackage(it,root) }.catalog!!
        val base=refresh(null) { root.resolve("releases/r8/"+it.substringAfterLast('/')).readBytes() }
        val next=refresh(base) { root.resolve("releases/r9/"+it.substringAfterLast('/')).readBytes() }
        for(release in listOf(base,next)) {
            val rows=release.shows()+manual.shows
            val listing=CatalogListing(rows)
            assertEquals(1193,rows.size); assertEquals(597,listing.shows.size)
            val off=listing.shows.first { !it.online && listing.localCopy(it.id)!=null }
            val local=listing.localCopy(off.id)!!
            val j=Journal(listOf(local,off).map { it.draft().copy(note=it.id,offline=true) },setOf(local.id,off.id)).install(manual,false)
            assertEquals(1,listing.shows.count { it.isFavorite(j.favorites) }); assertEquals(1,j.visits(false).size)
            val out=java.io.File.createTempFile("overlap",".nexttime",root)
            try {
                writePackage(j,j.active,base.shows(),true,"library_export",emptySet(),root,out)
                val restored=Journal().accept(out.inputStream().use { readPackage(it,root) },true)
                assertEquals(j.active.associate { it.id to (it.localEvent to it.note) },restored.active.associate { it.id to (it.localEvent to it.note) })
            } finally { out.delete() }
        }
    }
}
