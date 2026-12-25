/*
 * FlymeFreeform — 气泡通知的纯逻辑单测（P3-C5）。
 *
 * 只测三件不依赖窗口的事：同一条通知的更新替换、队列容量与剪枝、移除原因码的判定。
 * 窗口与触摸交互只能在真机上验证。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleQueueTest {

    private fun item(pkg: String, key: String, title: String = "t"): BubbleItem =
        BubbleItem(
            identityKey = pkg,
            packageName = pkg,
            userId = 0,
            notificationKey = key,
            payload = BubblePayload(pkg, title, "", null),
            contentIntent = null,
        )

    @Test
    fun newestItemBecomesHead() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1"))
        queue.add(item("b.app", "b1"))
        assertEquals("b1", queue.head?.notificationKey)
        assertEquals(2, queue.size)
    }

    @Test
    fun updatingSameNotificationReplacesInsteadOfStacking() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1", "first"))
        queue.add(item("a.app", "a2"))
        queue.add(item("a.app", "a1", "second"))

        assertEquals(2, queue.size)
        assertEquals("a1", queue.head?.notificationKey)
        assertEquals("second", queue.head?.payload?.title)
        // 同 key 的旧条目必须被摘掉，否则角标会把「更新」数成两条。
        assertEquals(1, queue.snapshot().count { it.notificationKey == "a1" })
    }

    @Test
    fun capacityDropsOldest() {
        val queue = BubbleQueue(capacity = 3)
        repeat(5) { index -> queue.add(item("a.app", "k$index")) }
        assertEquals(3, queue.size)
        assertEquals("k4", queue.head?.notificationKey)
        assertNull(queue.snapshot().firstOrNull { it.notificationKey == "k0" })
    }

    @Test
    fun removeDetachesByKeyAndReportsWhetherItWasHead() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1"))
        queue.add(item("b.app", "b1"))

        assertEquals("a1", queue.remove("a1")?.notificationKey)
        assertEquals(1, queue.size)
        assertNull(queue.remove("missing"))
    }

    @Test
    fun pruneKeepsOnlyAcceptedPackages() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1"))
        queue.add(item("b.app", "b1"))
        queue.prune { it.packageName == "a.app" }
        assertEquals(listOf("a1"), queue.snapshot().map { it.notificationKey })
    }

    @Test
    fun visibleReturnsOnlyFirstRowsInDisplayOrder() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1"))
        queue.add(item("a.app", "a2"))
        queue.add(item("a.app", "a3"))
        // LIFO：最新在队首；最多展开 2 条时 a3、a2 展示，a1 排队。
        assertEquals(listOf("a3", "a2"), queue.visible(2).map { it.notificationKey })
        assertEquals(emptyList<String>(), queue.visible(0).map { it.notificationKey })
        assertEquals(3, queue.visible(99).size)
    }

    @Test
    fun removeAtDropsExactRowAndPromotesQueuedItem() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1"))
        queue.add(item("a.app", "a2"))
        queue.add(item("a.app", "a3"))

        assertEquals("a2", queue.removeAt(1)?.notificationKey)
        assertEquals(listOf("a3", "a1"), queue.visible(2).map { it.notificationKey })
        assertEquals(null, queue.removeAt(-1))
        assertEquals(null, queue.removeAt(99))
        assertEquals(2, queue.size)
    }

    @Test
    fun removingHeadByKeyLeavesQueueOrderStable() {
        val queue = BubbleQueue()
        queue.add(item("a.app", "a1"))
        queue.add(item("b.app", "b1"))
        queue.add(item("c.app", "c1"))
        assertEquals("c1", queue.remove("c1")?.notificationKey)
        assertEquals(listOf("b1", "a1"), queue.snapshot().map { it.notificationKey })
    }
}

class BubbleRemovalPolicyTest {

    @Test
    fun userInitiatedReasonsDropTheBubble() {
        // 点击、手动划掉、清空全部、监听侧取消、频道被禁、超时、清数据。
        listOf(1, 2, 3, 6, 7, 10, 11, 12, 15, 16, 18, 19, 20, 21).forEach { reason ->
            assertTrue("reason=$reason 应当收起气泡", BubbleRemovalPolicy.shouldDrop(reason))
        }
    }

    @Test
    fun appSideUpdatesKeepTheBubble() {
        // 应用自己 cancel 一条临时通知（进度、提示）不代表用户看过，气泡要留着。
        listOf(0, 4, 5, 8, 9, 13, 14, 17, 22, 99).forEach { reason ->
            assertFalse("reason=$reason 不应收起气泡", BubbleRemovalPolicy.shouldDrop(reason))
        }
    }

    @Test
    fun missingReasonIsTreatedAsUserClear() {
        assertTrue(BubbleRemovalPolicy.shouldDrop(-1))
    }
}
