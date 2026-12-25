package io.github.mangi.flymefreeform.hook.notify.bubble

import android.graphics.drawable.ColorDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleModelTest {
    private fun item(
        pkg: String,
        key: String,
        user: Int = 0,
        appName: String = pkg,
        icon: ColorDrawable? = null,
    ): BubbleItem =
        BubbleItem(
            identityKey = if (user == 0) pkg else "$pkg#$user",
            packageName = pkg,
            userId = user,
            notificationKey = key,
            payload = BubblePayload(appName, "title-$key", "body", icon),
            contentIntent = null,
        )

    @Test
    fun groupsBySourceKeepingNewestSourceOrder() {
        val items =
            listOf(
                item("chat", "chat2"),
                item("mail", "mail1"),
                item("chat", "chat1"),
                item("work", "work1", user = 10),
            )

        val sources = groupBubbleSources(items)

        assertEquals(listOf("chat", "mail", "work#10"), sources.map { it.key })
        assertEquals(listOf("chat2", "chat1"), sources[0].items.map { it.notificationKey })
        assertEquals(2, sources[0].count)
        assertEquals("chat2", sources[0].latestKey)
        assertEquals(1, sources[1].count)
        assertEquals("work", sources[2].packageName)
        assertEquals(10, sources[2].userId)
    }

    @Test
    fun groupFallsBackToPackageNameAndKeepsFirstIcon() {
        val icon = ColorDrawable(0xFF112233.toInt())
        val items =
            listOf(
                item("chat", "chat2", appName = "", icon = null),
                item("chat", "chat1", appName = "Chat", icon = icon),
            )

        val source = groupBubbleSources(items).single()

        assertEquals("chat", source.appName)
        assertEquals(icon, source.icon)
    }

    @Test
    fun emptyQueueProducesNoSources() {
        assertTrue(groupBubbleSources(emptyList()).isEmpty())
    }

    @Test
    fun notificationKeysCoversAllItemsOfSource() {
        val source =
            groupBubbleSources(
                listOf(item("chat", "k2"), item("chat", "k1"), item("mail", "m1")),
            ).first()
        assertEquals(listOf("k2", "k1"), source.notificationKeys())
    }

    @Test
    fun dockSliceShowsAllUpToFour() {
        val sources = (1..4).map { groupBubbleSources(listOf(item("p$it", "k$it"))).single() }
        val slice = sliceDockGroup(sources)
        assertEquals(4, slice.visible.size)
        assertEquals(0, slice.overflow)
        assertEquals(4, slice.cells)
    }

    @Test
    fun dockSliceKeepsFirstThreeAndCountsOverflowAboveFour() {
        val sources = (1..6).map { groupBubbleSources(listOf(item("p$it", "k$it"))).single() }
        val slice = sliceDockGroup(sources)
        assertEquals(listOf("p1", "p2", "p3"), slice.visible.map { it.key })
        assertEquals(3, slice.overflow)
        assertEquals(4, slice.cells)
    }

    @Test
    fun totalDockCountSumsAllMessagesAcrossSources() {
        val sources =
            groupBubbleSources(
                listOf(
                    item("chat", "chat3"),
                    item("mail", "mail1"),
                    item("chat", "chat2"),
                    item("chat", "chat1"),
                ),
            )
        assertEquals(4, totalDockCount(sources))
        assertFalse(totalDockCount(emptyList()) > 0)
    }
}