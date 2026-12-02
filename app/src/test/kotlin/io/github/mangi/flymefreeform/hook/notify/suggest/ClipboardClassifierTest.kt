package io.github.mangi.flymefreeform.hook.notify.suggest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 剪贴板分类器（P3-C7b）：移植过来的判定规则逐类钉住。
 *
 * 这些用例的价值在于「剪贴板这种东西没法用 adb 造」：真机上复制什么由人手决定，
 * 规则跑偏了只能靠用例挡住。用例里只用纯文本，不碰 Android 框架。
 */
class ClipboardClassifierTest {

    @Test
    fun mobileNumberIsPhone() {
        val results = ClipboardClassifier.classifyAll("13800138000")
        assertEquals(ClipboardClassifier.KIND_PHONE, results.first().kind)
        assertEquals("13800138000", results.first().value)
    }

    @Test
    fun spacedLandlineIsNormalisedToDigits() {
        val results = ClipboardClassifier.classifyAll("0571-8888 6666")
        assertEquals("057188886666", results.first().value)
    }

    @Test
    fun ordinarySentenceIsNotPhone() {
        val results = ClipboardClassifier.classifyAll("明天下午三点开会，记得带上材料")
        assertTrue(results.none { it.kind == ClipboardClassifier.KIND_PHONE })
    }

    @Test
    fun httpUrlStripsTrailingPunctuation() {
        val results = ClipboardClassifier.classifyAll("看这个 https://www.bilibili.com/video/BV1xx411c7mD。")
        val link = results.first { it.kind == ClipboardClassifier.KIND_LINK }
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD", link.value)
        assertEquals("tv.danmaku.bili", link.appPackage)
    }

    @Test
    fun shoppingHostIsShoppingKind() {
        val results = ClipboardClassifier.classifyAll("https://item.taobao.com/item.htm?id=1")
        assertEquals(ClipboardClassifier.KIND_SHOPPING, results.first().kind)
        assertEquals("com.taobao.taobao", results.first().appPackage)
    }

    @Test
    fun bareHostIsLiftedToHttps() {
        val results = ClipboardClassifier.classifyAll("github.com/Lihuahangvampire/FlymeFreeform")
        assertEquals(
            "https://github.com/Lihuahangvampire/FlymeFreeform",
            results.first { it.kind == ClipboardClassifier.KIND_LINK }.value,
        )
    }

    @Test
    fun expressNumberIsExpress() {
        val results = ClipboardClassifier.classifyAll("SF1234567890123")
        assertEquals(ClipboardClassifier.KIND_EXPRESS, results.first().kind)
    }

    @Test
    fun longDigitsAreExpressButPhoneWins() {
        // 11 位手机号不该被当成运单号：电话的优先级在前，且同值去重。
        val results = ClipboardClassifier.classifyAll("13800138000")
        assertEquals(1, results.size)
        assertEquals(ClipboardClassifier.KIND_PHONE, results.first().kind)
    }

    @Test
    fun chineseAddressIsDetected() {
        val text = "浙江省杭州市余杭区文一西路969号阿里巴巴西溪园区"
        val results = ClipboardClassifier.classifyAll(text)
        assertEquals(ClipboardClassifier.KIND_ADDRESS, results.first().kind)
    }

    @Test
    fun mapCardYieldsCoordinatesAsLatLng() {
        val results = ClipboardClassifier.classifyAll("120.026, 30.279")
        val coords = results.first { it.kind == ClipboardClassifier.KIND_COORDINATES }
        assertEquals("30.279000,120.026000", coords.value)
    }

    @Test
    fun mapMetadataLineIsNotAddress() {
        val text = "电话：057188886666\n营业时间：09:00-21:00\n评分：4.8"
        val results = ClipboardClassifier.classifyAll(text)
        assertTrue(results.none { it.kind == ClipboardClassifier.KIND_ADDRESS })
    }

    @Test
    fun blankAndOverlongTextYieldNothing() {
        assertTrue(ClipboardClassifier.classifyAll(null).isEmpty())
        assertTrue(ClipboardClassifier.classifyAll("   ").isEmpty())
        assertTrue(ClipboardClassifier.classifyAll("a".repeat(5000)).isEmpty())
    }

    @Test
    fun kindTagIsStable() {
        assertEquals("phone", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_PHONE))
        assertEquals("express", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_EXPRESS))
        assertEquals("link", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_LINK))
        assertEquals("shopping", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_SHOPPING))
        assertEquals("app_link", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_APP_LINK))
        assertEquals("address", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_ADDRESS))
        assertEquals("coordinates", ClipboardClassifier.kindTag(ClipboardClassifier.KIND_COORDINATES))
    }

    @Test
    fun resultsAreCappedAndUnique() {
        val text = "https://a.example.com/x https://a.example.com/x https://b.example.com/y " +
            "https://c.example.com/z https://d.example.com/w https://e.example.com/v"
        assertTrue(ClipboardClassifier.classifyAll(text).size <= ClipboardClassifier.MAX_RESULTS)
    }

    @Test
    fun hostOfDropsSchemePortAndPath() {
        assertEquals("example.com", ClipboardClassifier.hostOf("https://user@Example.com:8443/a?b=c"))
        assertNull(ClipboardClassifier.hostOf(null))
    }
}
