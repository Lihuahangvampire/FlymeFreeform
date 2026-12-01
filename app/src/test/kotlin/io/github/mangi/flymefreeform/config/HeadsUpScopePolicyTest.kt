package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 屏蔽悬浮通知的「范围」判定真值表（P3-C3）。
 *
 * 三级门禁里的通知大类总闸 → 屏蔽总闸 → 范围。这里只测最后一跳：
 * 什么时候一条通知的横幅该被拦。真机上难造出「系统本来要弹」的通知，
 * 所以这条链路靠单测钉住，真机只验接线。
 */
class HeadsUpScopePolicyTest {
    private fun snapshot(
        categoryNotifyEnabled: Boolean = true,
        silenced: Boolean = true,
        onlyListed: Boolean = false,
        packages: List<String> = emptyList(),
    ) = ModuleSettingsSnapshot(
        categoryNotifyEnabled = categoryNotifyEnabled,
        headsUpSilenced = silenced,
        headsUpOnlyListed = onlyListed,
        headsUpSilencePackages = packages,
    )

    /** 总开关关：一发不拦，名单模式也一样。 */
    @Test
    fun offMeansNeverSilence() {
        assertFalse(snapshot(silenced = false).shouldSilenceHeadsUp("com.xingin.xhs"))
        assertFalse(
            snapshot(silenced = false, onlyListed = true, packages = listOf("com.xingin.xhs"))
                .shouldSilenceHeadsUp("com.xingin.xhs"),
        )
    }

    /** 通知大类总闸关：即使屏蔽开关是开的也不拦。 */
    @Test
    fun categoryGateOverridesSwitch() {
        assertFalse(snapshot(categoryNotifyEnabled = false).shouldSilenceHeadsUp("com.xingin.xhs"))
    }

    /** 全部应用模式：任何包都拦，包括读不出包名的。 */
    @Test
    fun allAppsModeSilencesEverything() {
        assertTrue(snapshot().shouldSilenceHeadsUp("com.xingin.xhs"))
        assertTrue(snapshot().shouldSilenceHeadsUp("com.tencent.mm"))
        assertTrue(snapshot().shouldSilenceHeadsUp(null))
    }

    /** 名单模式 + 名单为空：等于没配，放行（不能因为切了模式就掐掉所有横幅）。 */
    @Test
    fun emptyListMeansSilenceNothing() {
        assertFalse(snapshot(onlyListed = true).shouldSilenceHeadsUp("com.xingin.xhs"))
    }

    /** 名单模式：只有名单里的包被拦。 */
    @Test
    fun onlyListedSilencesListedPackages() {
        val policy = snapshot(onlyListed = true, packages = listOf("com.xingin.xhs", "com.tencent.mm"))

        assertTrue(policy.shouldSilenceHeadsUp("com.xingin.xhs"))
        assertTrue(policy.shouldSilenceHeadsUp("com.tencent.mm"))
        assertFalse(policy.shouldSilenceHeadsUp("com.taobao.taobao"))
    }

    /** 名单模式读不出包名：放行。误拦全部比漏一条更糟。 */
    @Test
    fun unknownPackageIsNeverSilencedInListMode() {
        val policy = snapshot(onlyListed = true, packages = listOf("com.xingin.xhs"))

        assertFalse(policy.shouldSilenceHeadsUp(null))
        assertFalse(policy.shouldSilenceHeadsUp(""))
    }
}
