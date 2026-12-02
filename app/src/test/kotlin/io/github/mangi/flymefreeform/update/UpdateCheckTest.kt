package io.github.mangi.flymefreeform.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 更新检查的纯逻辑：版本比较 + GitHub 响应取值。
 *
 * 用真实 gh 响应的结构（含 assets 里重复的 `html_url`）来验证「不会取到资源链接」，
 * 这条坑很容易复发：GitHub 的 release 响应里 `html_url` 至少出现三次。
 */
class UpdateCheckTest {

    @Test
    fun `版本比较按数字段逐段进行`() {
        assertEquals(0, UpdateCheck.compare("v0.3.0-p3.33", "0.3.0-p3.33"))
        assertTrue(UpdateCheck.compare("v0.3.0-p3.34", "0.3.0-p3.33") > 0)
        assertTrue(UpdateCheck.compare("v0.3.0-p3.9", "0.3.0-p3.33") < 0)
        assertTrue("次版本号更优先", UpdateCheck.compare("0.3.1-p1.1", "0.3.0-p3.33") > 0)
        assertTrue("补上缺失段也按 0 处理", UpdateCheck.compare("0.3.1", "0.3.0-p3.33") > 0)
    }

    @Test
    fun `解析取 tag 与发布页而不是资源链接`() {
        val json =
            """
            {
              "url": "https://api.github.com/repos/Lihuahangvampire/FlymeFreeform/releases/1",
              "html_url": "https://github.com/Lihuahangvampire/FlymeFreeform/releases/tag/v0.3.0-p3.33",
              "tag_name": "v0.3.0-p3.33",
              "body": "第一行\n第二行",
              "assets": [
                { "name": "app.apk", "html_url": "https://github.com/x/y/releases/download/v0.3.0-p3.33/app.apk" }
              ]
            }
            """.trimIndent()

        val release = UpdateCheck.parse(json)
        assertNotNull(release)
        assertEquals("v0.3.0-p3.33", release!!.tag)
        assertEquals(
            "https://github.com/Lihuahangvampire/FlymeFreeform/releases/tag/v0.3.0-p3.33",
            release.pageUrl,
        )
        assertTrue(release.notes.contains("第一行"))
    }

    @Test
    fun `没有 tag 时返回 null`() {
        assertNull(UpdateCheck.parse("{}"))
        assertNull(UpdateCheck.parse("not json at all"))
        assertNull(UpdateCheck.parse(""))
    }
}
