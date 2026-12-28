package io.github.mangi.flymefreeform.config

import io.github.mangi.flymefreeform.hook.notify.bubble.BubbleAction
import io.github.mangi.flymefreeform.hook.notify.bubble.BubbleItem
import io.github.mangi.flymefreeform.hook.notify.bubble.BubblePayload
import io.github.mangi.flymefreeform.hook.notify.bubble.BubbleRemoteInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleV41ActionTest {
    private fun item(actions: List<BubbleAction>) =
        BubbleItem(
            identityKey = "com.demo",
            packageName = "com.demo",
            userId = 0,
            notificationKey = "0|com.demo|1|null|0",
            payload = BubblePayload("Demo", "Title", "Body", null),
            contentIntent = null,
            actions = actions,
        )

    @Test
    fun replyNeedsFreeFormRemoteInputAndPendingIntent() {
        val noPending = BubbleAction("回复", null, BubbleRemoteInput("reply", true))
        assertFalse(noPending.isReply)
        assertNull(item(listOf(noPending)).replyAction)

        val quickReply = BubbleAction("快捷回复", null, BubbleRemoteInput("reply", false))
        assertFalse(quickReply.isReply)
        assertNull(item(listOf(quickReply)).replyAction)
    }

    @Test
    fun customActionsRequirePendingIntentAndNonBlankLabel() {
        val blank = BubbleAction("   ", null)
        val noPending = BubbleAction("标记已读", null)
        assertTrue(item(listOf(blank, noPending)).customActions.isEmpty())
        assertTrue(item(emptyList()).customActions.isEmpty())
        assertNull(item(emptyList()).replyAction)
    }
}