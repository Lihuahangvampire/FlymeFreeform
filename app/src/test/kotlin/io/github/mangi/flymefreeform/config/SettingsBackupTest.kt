package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 通用页「配置备份与恢复」的文本层。
 *
 * 只测编解码：导出 → 解析回来的快照要和原快照逐字段一致；
 * 垃圾输入必须返回 null，绝不能给出一份「一半默认一半原值」的快照让 UI 覆盖下去。
 */
class SettingsBackupTest {

    @Test
    fun `导出再导入能还原同一份配置`() {
        val original =
            ModuleSettingsSnapshot(
                enabled = false,
                categoryZoomEnabled = false,
                cornerTriggerRangeDp = 33,
                triggerHorizontalDp = 120,
                triggerVerticalDp = 90,
                panelScalePercent = 80,
                hoverDismissTimeoutMs = 3000,
                zoomMaxWindows = 3,
                bubbleTimeoutSeconds = 12,
                suggestionEnabled = true,
                recentsClearOnBoot = true,
                headsUpSilencePackages = listOf("com.tencent.mm", "com.taobao.taobao"),
                autoDockPackages = listOf("com.ss.android.ugc.aweme"),
            )

        val exported = SettingsBackup.export(original, "2026-12-03 21:00")
        assertTrue(exported.text.startsWith(SettingsBackup.HEADER))
        assertTrue(exported.keys > 0)

        val restored = SettingsBackup.decode(exported.text) ?: error("备份文本应当可以解析")
        val settings = restored.settings

        assertEquals(original.enabled, settings.enabled)
        assertEquals(original.categoryZoomEnabled, settings.categoryZoomEnabled)
        assertEquals(original.cornerTriggerRangeDp, settings.cornerTriggerRangeDp)
        assertEquals(original.triggerHorizontalDp, settings.triggerHorizontalDp)
        assertEquals(original.triggerVerticalDp, settings.triggerVerticalDp)
        assertEquals(original.panelScalePercent, settings.panelScalePercent)
        assertEquals(original.hoverDismissTimeoutMs, settings.hoverDismissTimeoutMs)
        assertEquals(original.zoomMaxWindows, settings.zoomMaxWindows)
        assertEquals(original.bubbleTimeoutSeconds, settings.bubbleTimeoutSeconds)
        assertEquals(original.suggestionEnabled, settings.suggestionEnabled)
        assertEquals(original.recentsClearOnBoot, settings.recentsClearOnBoot)
        assertEquals(original.headsUpSilencePackages, settings.headsUpSilencePackages)
        assertEquals(original.autoDockPackages, settings.autoDockPackages)
    }

    @Test
    fun `空文本与乱码文本都返回 null`() {
        assertNull(SettingsBackup.decode(""))
        assertNull(SettingsBackup.decode("# 只有注释\n\n"))
        assertNull(SettingsBackup.decode("这不是备份文件"))
        assertNull(SettingsBackup.decode("X:whatever=1"))
    }

    @Test
    fun `越界数值在恢复时被钳制而不是原样写入`() {
        val text =
            """
            ${SettingsBackup.HEADER}
            I:${ModulePreferences.KEY_PANEL_SCALE_PERCENT}=999
            """.trimIndent()

        val restored = SettingsBackup.decode(text) ?: error("单行备份也应当可以解析")
        assertEquals(
            ModulePreferences.MAX_PANEL_SCALE_PERCENT,
            restored.settings.panelScalePercent,
        )
        // 备份里没有的键回到默认值，而不是继承上一台机器的残留。
        assertEquals(
            ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_SECONDS,
            restored.settings.bubbleTimeoutSeconds,
        )
    }
}
