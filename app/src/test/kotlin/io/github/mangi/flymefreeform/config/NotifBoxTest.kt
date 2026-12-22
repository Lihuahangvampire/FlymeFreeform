package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 通知收纳箱的纯逻辑：入箱顺序、上限、过期、去重、编码回环。
 *
 * 这些用例守的是「换了手机、Settings 里出现脏数据之后，收纳箱还能显示得体面」，
 * 所以脏输入与字段里的换行/分隔符都要覆盖。
 */
internal class NotifBoxTest {

    private val now = 1_700_000_000_000L

    private fun entry(timeMs: Long, pkg: String = "com.example.chat", title: String = "新消息") =
        NotifBox.entry(timeMs = timeMs, pkg = pkg, title = title, text = "正文")

    @Test
    fun `record 把最新的一条放在最前`() {
        val existing = listOf(entry(now - 1000, title = "旧"), entry(now - 2000, title = "更旧"))
        val next = NotifBox.record(existing, entry(now, title = "新"), now)
        assertEquals(listOf("新", "旧", "更旧"), next.map { it.title })
    }

    @Test
    fun `record 超过上限就丢掉最旧的`() {
        var entries = emptyList<NotifBoxEntry>()
        repeat(NotifBox.MAX_ENTRIES + 5) { index ->
            entries = NotifBox.record(entries, entry(now + index, title = "第$index"), now + index)
        }
        assertEquals(NotifBox.MAX_ENTRIES, entries.size)
        assertEquals("第${NotifBox.MAX_ENTRIES + 4}", entries.first().title)
        assertTrue(entries.none { it.title == "第0" })
    }

    @Test
    fun `record 顺手淘汰超过保留期的记录`() {
        val expired = entry(now - NotifBox.RETENTION_MS - 1, title = "过期")
        val alive = entry(now - NotifBox.RETENTION_MS + 1, title = "还在")
        val next = NotifBox.record(listOf(expired, alive), entry(now, title = "新"), now)
        assertEquals(listOf("新", "还在"), next.map { it.title })
    }

    @Test
    fun `同包同标题同正文只留最新的一条`() {
        val first = NotifBox.entry(now - 500, "com.example.chat", "张三", "同一句话")
        val second = NotifBox.entry(now, "com.example.chat", "张三", "同一句话")
        val next = NotifBox.record(listOf(first), second, now)
        assertEquals(1, next.size)
        assertEquals(now, next.first().timeMs)
    }

    @Test
    fun `同包同标题但正文不同，两条都留着`() {
        val first = NotifBox.entry(now - 500, "com.example.chat", "张三", "第一条")
        val second = NotifBox.entry(now, "com.example.chat", "张三", "第二条")
        val next = NotifBox.record(listOf(first), second, now)
        assertEquals(listOf("第二条", "第一条"), next.map { it.text })
    }

    @Test
    fun `包名读不出来的一条不占位置`() {
        val blank = NotifBox.entry(now, "", "标题", "正文")
        assertEquals(emptyList<NotifBoxEntry>(), NotifBox.record(emptyList(), blank, now))
    }

    @Test
    fun `编码解码回环，文本里的换行与分隔符不会撑坏结构`() {
        val tricky = NotifBox.entry(now, "com.example.chat", "标题\n带换行\u0001带分隔符", "正文\r\n两行")
        val restored = NotifBox.decode(NotifBox.encode(listOf(tricky)))
        assertEquals(1, restored.size)
        assertEquals("com.example.chat", restored.first().pkg)
        // 控制字符被换成空格，标题里的换行不会变回两行。
        assertEquals("标题 带换行 带分隔符", restored.first().title)
        assertEquals("正文  两行", restored.first().text)
    }

    @Test
    fun `字段超长会被截断`() {
        val long = "字".repeat(NotifBox.MAX_TITLE_LENGTH + 20)
        val trimmed = NotifBox.entry(now, "com.example.chat", long, null)
        assertEquals(NotifBox.MAX_TITLE_LENGTH, trimmed.title.length)
    }

    @Test
    fun `解码遇到脏数据只丢那一行`() {
        val good = NotifBox.encode(listOf(entry(now)))
        val raw = "这不是一行记录\n" + good + "\n" + "123\u0001com.example"
        val restored = NotifBox.decode(raw)
        assertEquals(1, restored.size)
        assertEquals("com.example.chat", restored.first().pkg)
    }

    @Test
    fun `merge 恢复旧快照并保留清空后新到的通知`() {
        val old = entry(now - 2000, title = "旧")
        val fresh = entry(now, title = "新")
        val merged = NotifBox.merge(existing = listOf(fresh), restored = listOf(old), nowMs = now)
        assertEquals(listOf("新", "旧"), merged.map { it.title })
    }

    @Test
    fun `merge 去重保留较新的一条并淘汰过期`() {
        val old = entry(now - 2000, title = "同一条")
        val fresh = entry(now, title = "同一条")
        val expired = entry(now - NotifBox.RETENTION_MS - 1, title = "过期")
        val merged =
            NotifBox.merge(
                existing = listOf(fresh),
                restored = listOf(old, expired),
                nowMs = now,
            )
        assertEquals(1, merged.size)
        assertEquals(now, merged.first().timeMs)
    }

    @Test
    fun `merge 仍受最大条数限制`() {
        val existing = (0 until NotifBox.MAX_ENTRIES).map { entry(now - it, title = "新$it") }
        val restored = (0 until NotifBox.MAX_ENTRIES).map { entry(now - 100 - it, title = "旧$it") }
        val merged = NotifBox.merge(existing, restored, now)
        assertEquals(NotifBox.MAX_ENTRIES, merged.size)
        assertTrue(merged.none { it.title.startsWith("旧") })
    }

    @Test
    fun `空值与空串都解成空列表`() {
        assertEquals(emptyList<NotifBoxEntry>(), NotifBox.decode(null))
        assertEquals(emptyList<NotifBoxEntry>(), NotifBox.decode(""))
    }
}
