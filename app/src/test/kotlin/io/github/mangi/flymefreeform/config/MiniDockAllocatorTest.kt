package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 一批收起的落点记账：等价于「一扇收好再收下一扇」，但没有延迟。
 *
 * 两个必须守住的点：
 * 1. 同批不同窗依次往左排开（现场：4 扇叠在同一片区域）；
 * 2. **同一扇窗被反复问时位置不能漂**（原厂会拿同一 Task 问两次：动画目标 + finalize）。
 */
internal class MiniDockAllocatorTest {

    private val metrics =
        MiniDockLayout.Metrics(
            screenWidth = 1240,
            screenHeight = 2772,
            sideLimit = 60,
            topLimit = 140,
            gapPx = 16,
        )

    private val anchor = MiniDockLayout.Box(0, 0, 1240, 2204)

    /** 系统迷你窗可见宽（本机量级）。 */
    private val visualWidth = 300
    private val visualHeight = 400

    private fun compute(width: Int = visualWidth, height: Int = visualHeight) =
        { taken: List<MiniDockLayout.Box> ->
            MiniDockLayout.dock(anchor, width, height, taken, metrics)
        }

    private class FakeTask(val name: String)

    @Test
    fun `同批四扇依次往左排开`() {
        val allocator = MiniDockAllocator()
        val a = FakeTask("a")
        val b = FakeTask("b")
        val c = FakeTask("c")
        val d = FakeTask("d")
        val step = visualWidth + metrics.gapPx

        val first = allocator.allocate(a, emptyList(), visualWidth, visualHeight, compute())
        val second = allocator.allocate(b, emptyList(), visualWidth, visualHeight, compute())
        val third = allocator.allocate(c, emptyList(), visualWidth, visualHeight, compute())
        val fourth = allocator.allocate(d, emptyList(), visualWidth, visualHeight, compute())

        val rightmost = metrics.screenWidth - metrics.sideLimit - visualWidth
        assertEquals(rightmost, first.left)
        assertEquals(rightmost - step, second.left)
        assertEquals(rightmost - 2 * step, third.left)
        assertEquals("第四扇排满一行后换行、回到最右", rightmost, fourth.left)
        assertEquals(first.top + visualHeight + metrics.gapPx, fourth.top)
    }

    @Test
    fun `同一扇窗反复问位置不漂`() {
        val allocator = MiniDockAllocator()
        val a = FakeTask("a")
        val b = FakeTask("b")

        val firstA = allocator.allocate(a, emptyList(), visualWidth, visualHeight, compute())
        allocator.allocate(b, emptyList(), visualWidth, visualHeight, compute())
        val againA = allocator.allocate(a, emptyList(), visualWidth, visualHeight, compute())

        assertEquals("第二次问必须回第一次的位置", firstA.left, againA.left)
        assertEquals(firstA.top, againA.top)
        assertEquals("两扇只占两个格", 2, allocator.size())
    }

    @Test
    fun `原厂已给的占位也参与避让`() {
        val allocator = MiniDockAllocator()
        val takenBySystem =
            listOf(
                MiniDockLayout.Box(
                    metrics.screenWidth - metrics.sideLimit - visualWidth,
                    metrics.topLimit,
                    metrics.screenWidth - metrics.sideLimit,
                    metrics.topLimit + visualHeight,
                ),
            )
        val box =
            allocator.allocate(FakeTask("a"), takenBySystem, visualWidth, visualHeight, compute())
        assertEquals(
            "右上角已被系统占用，本扇要让到左边一格",
            metrics.screenWidth - metrics.sideLimit - visualWidth - (visualWidth + metrics.gapPx),
            box.left,
        )
    }

    @Test
    fun `reset 后重新从右上角开始`() {
        val allocator = MiniDockAllocator()
        allocator.allocate(FakeTask("a"), emptyList(), visualWidth, visualHeight, compute())
        allocator.reset()
        val box = allocator.allocate(FakeTask("b"), emptyList(), visualWidth, visualHeight, compute())
        assertEquals(metrics.screenWidth - metrics.sideLimit - visualWidth, box.left)
        assertEquals(1, allocator.size())
    }

    @Test
    fun `四扇挤在同一行时不重叠`() {
        val allocator = MiniDockAllocator()
        val boxes =
            (1..4).map { index ->
                allocator.allocate(FakeTask("t$index"), emptyList(), visualWidth, visualHeight, compute())
            }
        boxes.forEachIndexed { i, left ->
            boxes.drop(i + 1).forEach { right ->
                assertTrue(
                    "两扇迷你窗不能重叠",
                    !MiniDockLayout.Box(left.left, left.top, left.left + visualWidth, left.top + visualHeight)
                        .intersectsGap(
                            MiniDockLayout.Box(right.left, right.top, right.left + visualWidth, right.top + visualHeight),
                            0,
                        ),
                )
            }
        }
    }
}
