package cc.solar42.nexttime

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ShareAndConsentTest {
    @get:Rule val folder = TemporaryFolder()
    private val short="https://b23.tv/sample"
    private val long="https://www.bilibili.com/video/BV1T6KD66EYH"

    @Test fun separateAndroidFields() {
        assertEquals(Video(short,"演出现场"), sharedVideo(listOf(short),listOf("演出现场 - 哔哩哔哩","其他")))
        assertEquals(Video(long,"第二场"), sharedVideo(listOf(long,long),listOf("哔哩哔哩","第二场")))
        assertEquals(Video(short,"巡演"), sharedVideo(listOf("巡演",short)))
        assertEquals(Video(short,"现场"), sharedVideo(listOf(short,"【现场】 $short?share_source=test"),listOf("分享视频")))
    }
    @Test fun shareWrappersAndNestedTags() {
        for (s in listOf("【现场-哔哩哔哩】", "【现场】_哔哩哔哩_bilibili", "现场 - 哔哩哔哩", "【现场】 复制打开哔哩哔哩","现场"))
            assertEquals("现场",parseVideo("$s\n$short")?.title)
        assertEquals("【全场】返场",parseVideo("【【全场】返场-哔哩哔哩】 $short")?.title)
        assertEquals("【甲】【乙】",parseVideo("【甲】【乙】 $short")?.title)
        assertEquals("【全场】返场",parseVideo("【全场】返场 $short")?.title)
    }
    @Test fun refusesAmbiguousOrInvalidInput() {
        for (other in listOf(long,"https://example.org",short+"?p=1&p=2", "x".repeat(8193)))
            assertNull(sharedVideo(listOf(short,other)))
        assertNull(sharedVideo(listOf("没有链接"),listOf(short)))
        assertNull(sharedVideo(listOf("$short $short")))
        assertNull(sharedVideo(listOf("$long?p=2","$long?p=3")))
    }
    @Test fun noTitleFromQueryOrGenericMetadata() {
        for (title in listOf("哔哩哔哩", "bilibili", "分享视频", "https://example.org", "x".repeat(181), "两\n行"))
            assertEquals(Video(short,"B 站视频"),sharedVideo(listOf("$short?name=【不是标题】"),listOf(title)))
    }
    @Test fun enrichesPlaceholderWithoutOverwritingMyTitle() {
        val saved=Journal().fileVideo(parseVideo(short)!!,null)
        val titled=saved.fileVideo(Video(short,"我的标题"),null)
        assertEquals("我的标题",Journal.decode(titled.encode()).settings().list("videos").single().getString("title"))
        assertEquals(titled,titled.fileVideo(Video(short,"另一个标题"),null))
    }
    @Test fun fillsExistingShortLinkButDoesNotDuplicateOrOverwriteIt() {
        val first=Journal().fileVideo(parseVideo(short)!!,Memory(title="演出"))
        val updated=first.fileVideo(Video(short,"现场"),null)
        assertEquals("现场",updated.active.single().details().list("links").single().getString("title"))
        assertTrue(updated.settings().list("videos").isEmpty())
        assertEquals(updated,updated.fileVideo(Video(short,"不同标题"),null))
    }
    @Test fun localLabelsRequireAnExactLinkAndUnambiguousTitle() {
        fun show(title:String)=Show("id","演出","","","","",baseline=obj("data" to obj("links" to
            org.json.JSONArray(listOf(obj("url" to "$long?p=2&share_source=sample","label" to title))))).toString())
        val shows=listOf(show("现场"),show("现场"))
        assertEquals("现场",catalogVideoTitle("$long?p=2",shows))
        assertNull(catalogVideoTitle(long,shows))
        assertNull(catalogVideoTitle("$long?p=2",shows+show("返场")))
    }
    @Test fun mapChoiceIsLocalVersionedAndRevocable() {
        val file=folder.root.resolve("consent")
        val choice=MapConsent(file)
        assertFalse(choice.granted())
        choice.accept()
        assertTrue(MapConsent(file).granted())
        choice.clear()
        assertFalse(MapConsent(file).granted())
        file.writeText("obsolete")
        assertFalse(choice.granted())
    }
}
