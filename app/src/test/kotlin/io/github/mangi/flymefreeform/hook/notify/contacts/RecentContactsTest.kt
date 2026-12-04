package io.github.mangi.flymefreeform.hook.notify.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 联系人条的纯策略：认哪个应用、uri 能不能进会话、怎么去重排序、怎么落盘。
 *
 * 这部分错了在真机上表现为「条子不出现」或「点了跳错页面」，都很难分辨是数据问题还是宿主问题，
 * 所以先把判断钉在单测里。
 */
internal class RecentContactsTest {

    private val now = 1_700_000_000_000L

    private fun contact(
        chat: String,
        timeMs: Long = now,
        pkg: String = "com.tencent.mm",
        user: Int = 0,
        uri: String = "",
        uid: Int = 0,
    ) = RecentContact(
        timeMs = timeMs,
        pkg = pkg,
        uid = uid,
        user = user,
        chat = chat,
        name = chat,
        text = "在吗",
        uri = uri,
    )

    @Test
    fun `只认微信 QQ TIM`() {
        assertTrue(RecentContacts.wanted("com.tencent.mm"))
        assertTrue(RecentContacts.wanted("com.tencent.mobileqq"))
        assertTrue(RecentContacts.wanted("com.tencent.tim"))
        assertFalse(RecentContacts.wanted("com.tencent.mobileqq.lite"))
        assertFalse(RecentContacts.wanted(null))
    }

    @Test
    fun `会话名等于应用名时不算会话`() {
        assertTrue(RecentContacts.isGenericName("微信", "微信"))
        assertTrue(RecentContacts.isGenericName("", "微信"))
        assertFalse(RecentContacts.isGenericName("文件传输助手", "微信"))
    }

    @Test
    fun `会话 uri 放行 网页与朋友圈不放行`() {
        assertEquals(
            "mqq://im/chat?chat_type=0&uin=123",
            RecentContacts.chatUriOf("mqq://im/chat?chat_type=0&uin=123"),
        )
        assertNull(RecentContacts.chatUriOf("https://m.qq.com/a"))
        assertNull(RecentContacts.chatUriOf("weixin://sns/moments"))
        assertNull(RecentContacts.chatUriOf(""))
        assertNull(RecentContacts.chatUriOf(null))
    }

    @Test
    fun `同一会话覆盖而不是并排`() {
        val first = RecentContacts.record(emptyList(), contact("老板", timeMs = now - 1000))
        val next = RecentContacts.record(first, contact("老板", timeMs = now, pkg = "com.tencent.mm"))
        assertEquals(1, next.size)
        assertEquals(now, next.first().timeMs)
    }

    @Test
    fun `按时间倒序且最多 MAX_CONTACTS 条`() {
        var list = emptyList<RecentContact>()
        val total = RecentContacts.MAX_CONTACTS + 5
        for (index in 0 until total) {
            list = RecentContacts.record(list, contact("会话$index", timeMs = now + index))
        }
        assertEquals(RecentContacts.MAX_CONTACTS, list.size)
        assertEquals("会话${total - 1}", list.first().chat)
        assertEquals(
            list.map { it.timeMs }.sortedDescending(),
            list.map { it.timeMs },
        )
    }

    @Test
    fun `过期会话被清掉`() {
        val old = contact("很久以前", timeMs = now - RecentContacts.RETENTION_MS - 1)
        val fresh = contact("刚刚", timeMs = now)
        val list = RecentContacts.record(listOf(old, fresh), contact("现在", timeMs = now))
        assertTrue(list.none { it.chat == "很久以前" })
        assertEquals(2, list.size)
    }

    @Test
    fun `空会话名不入库`() {
        val list = RecentContacts.record(emptyList(), contact(""))
        assertTrue(list.isEmpty())
    }

    @Test
    fun `编码解码能往返`() {
        val list = listOf(
            contact("妈妈", timeMs = now, uri = "mqq://im/chat?uin=1"),
            contact("项目群", timeMs = now - 1000, pkg = "com.tencent.mobileqq", user = 999),
        )
        assertEquals(list, RecentContacts.decode(RecentContacts.encode(list)))
    }

    @Test
    fun `主应用与分身同名会话并存`() {
        val main = contact("文件传输助手", uid = 10045)
        val clone = contact("文件传输助手", timeMs = now - 1, uid = 10123)
        assertNotEquals(main.key, clone.key)
        val list = RecentContacts.record(RecentContacts.record(emptyList(), main), clone)
        assertEquals(2, list.size)
        // 同一个分身再来一条才覆盖
        val again = clone.copy(timeMs = now + 5)
        assertEquals(2, RecentContacts.record(list, again).size)
        assertEquals(now + 5, RecentContacts.record(list, again).first().timeMs)
    }

    @Test
    fun `老格式没有 uid 也能读`() {
        val legacy = listOf(now, "com.tencent.mm", 0, "妈妈", "妈妈", "在吗", "")
            .joinToString("\u0001")
        val decoded = RecentContacts.decode(legacy)
        assertEquals(1, decoded.size)
        assertEquals(0, decoded.first().uid)
        assertEquals("妈妈", decoded.first().chat)
    }

    @Test
    fun `脏行只丢自己`() {
        val good = contact("同事", timeMs = now)
        val raw = RecentContacts.encode(listOf(good)) + "\n坏行\u0001没有时间\n" + "123\u0001com.other\u0001x"
        val decoded = RecentContacts.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals("同事", decoded.first().chat)
    }

    @Test
    fun `签名只随内容与顺序变化`() {
        val list = listOf(contact("A"), contact("B", timeMs = now - 1))
        assertEquals(RecentContacts.signature(list), RecentContacts.signature(list.toList()))
        assertNotEquals(RecentContacts.signature(list), RecentContacts.signature(list.reversed()))
    }

    @Test
    fun `头像文件名同会话稳定 跨会话不同`() {
        val a = contact("A")
        val b = contact("B")
        assertEquals(RecentContacts.avatarName(a), RecentContacts.avatarName(contact("A")))
        assertNotEquals(RecentContacts.avatarName(a), RecentContacts.avatarName(b))
    }

    @Test
    fun `控制字符被换成空格并裁长`() {
        val value = RecentContacts.sanitize("a\nb\tc", 10)
        assertEquals("a b c", value)
        assertEquals(3, RecentContacts.sanitize("abcdef", 3).length)
    }

    @Test
    fun `聚合通知正文抽出会话名`() {
        assertEquals("张三", RecentContacts.senderFromText("张三发来 3 条消息"))
        assertEquals("张三", RecentContacts.senderFromText("张三给你发来 1 条新消息"))
        assertEquals("设计组", RecentContacts.senderFromText("设计组: [图片]"))
        assertEquals("Alice", RecentContacts.senderFromText("Alice：晚上见"))
    }

    @Test
    fun `正文没有署名时不瞎猜`() {
        assertNull(RecentContacts.senderFromText(""))
        assertNull(RecentContacts.senderFromText("你收到了一条新消息"))
        assertNull(RecentContacts.senderFromText("3 条新消息"))
        // 冒号前面没内容（正文以冒号开头的畸形文案）不该产出一个空名字。
        assertNull(RecentContacts.senderFromText("：内容"))
    }
}
