package io.github.mangi.flymefreeform.hook.zoom

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickFoldGuardPolicyTest {
    @Test
    fun skipsAlreadyFloatingTaskWhenModuleActive() {
        assertTrue(QuickFoldGuardPolicy.shouldSkipHide(true, 3644) { it == 3644 })
    }

    @Test
    fun keepsOriginalHideForOrdinaryFlexibleTask() {
        assertFalse(QuickFoldGuardPolicy.shouldSkipHide(true, 3644) { false })
    }

    @Test
    fun doesNotTouchSystemBehaviorWhenModuleDisabled() {
        var queried = false
        assertFalse(
            QuickFoldGuardPolicy.shouldSkipHide(false, 3644) {
                queried = true
                true
            },
        )
        assertFalse(queried)
    }

    @Test
    fun ignoresInvalidTaskId() {
        assertFalse(QuickFoldGuardPolicy.shouldSkipHide(true, -1) { true })
        assertFalse(QuickFoldGuardPolicy.shouldSkipHide(true, 0) { true })
    }
}