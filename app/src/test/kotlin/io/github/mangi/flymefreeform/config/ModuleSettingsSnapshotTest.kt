package io.github.mangi.flymefreeform.config

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleSettingsSnapshotTest {
    @Test
    fun missingKeysUseProductDefaults() {
        val snapshot = ModuleSettingsSnapshot.readFrom(InMemoryPreferences())

        assertEquals(84, snapshot.cornerTriggerRangeDp)
        assertEquals(OutsideTapCloseMode.SingleTap, snapshot.outsideTapCloseMode)
        assertEquals(WindowGestureAction.Close, snapshot.windowGestureZoomHandleSwipeUp)
        assertTrue(snapshot.pauseInLandscape)
        assertTrue(snapshot.pauseInGameMode)
    }

    @Test
    fun retiredAppearanceSettingsDoNotAffectCurrentSettings() {
        val preferences = InMemoryPreferences(
            "radial_icon_mask_scale_percent" to "retired",
            "radial_icon_content_scale_percent" to "retired",
            "radial_circular_icons_enabled" to "retired",
            "radial_icon_size_percent_v1" to "retired",
            "radial_icon_roundness_percent_v1" to "retired",
        )
        val expected = ModuleSettingsSnapshot.readFrom(InMemoryPreferences())
        val actual = ModuleSettingsSnapshot.readFrom(preferences)
        assertEquals(expected, actual)
        actual.writeTo(preferences.edit()).commit()
        assertEquals(expected, ModuleSettingsSnapshot.readFrom(preferences))
        assertEquals("retired", preferences.getString("radial_icon_size_percent_v1", null))
        assertEquals("retired", preferences.getString("radial_icon_roundness_percent_v1", null))
    }

    @Test
    fun interactionSettingsRoundTrip() {
        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            outsideTapCloseMode = OutsideTapCloseMode.DoubleTap,
            windowGestureZoomHandleSwipeUp = WindowGestureAction.MiniBubble,
        ).writeTo(preferences.edit()).commit()

        val restored = ModuleSettingsSnapshot.readFrom(preferences)

        assertEquals(OutsideTapCloseMode.DoubleTap, restored.outsideTapCloseMode)
        assertEquals(WindowGestureAction.MiniBubble, restored.windowGestureZoomHandleSwipeUp)
    }

    /** @author bomo 小窗手势卡片系统默认手势只读行：默认隐藏，可独立写入并回读。 */
    @Test
    fun showSystemGesturesDefaultsOffAndRoundTrips() {
        assertFalse(ModuleSettingsSnapshot().showSystemGestures)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(showSystemGestures = true).writeTo(preferences.edit()).commit()

        assertTrue(
            preferences.getBoolean(ModulePreferences.KEY_ZOOM_SHOW_SYSTEM_GESTURES, false),
        )
        assertTrue(ModuleSettingsSnapshot.readFrom(preferences).showSystemGestures)
    }

    /** @author bomo 状态栏滚动通知的位置/字号微调：默认保持旧版观感，写入回读并按范围钳制。 */
    @Test
    fun statusScrollTuningDefaultsAndRoundTrips() {
        val defaults = ModuleSettingsSnapshot.readFrom(InMemoryPreferences())
        assertEquals(ModulePreferences.DEFAULT_STATUS_SCROLL_POSITION, defaults.statusScrollPosition)
        assertEquals(ModulePreferences.DEFAULT_STATUS_SCROLL_FONT_DP, defaults.statusScrollFontDp)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            statusScrollPosition = 100,
            statusScrollFontDp = 28,
        ).writeTo(preferences.edit()).commit()
        val restored = ModuleSettingsSnapshot.readFrom(preferences)
        assertEquals(100, restored.statusScrollPosition)
        assertEquals(28, restored.statusScrollFontDp)

        val clamped =
            ModuleSettingsSnapshot.readFrom(
                InMemoryPreferences(
                    ModulePreferences.KEY_STATUS_SCROLL_POSITION to -9,
                    ModulePreferences.KEY_STATUS_SCROLL_FONT_DP to 999,
                ),
            )
        assertEquals(ModulePreferences.MIN_STATUS_SCROLL_POSITION, clamped.statusScrollPosition)
        assertEquals(ModulePreferences.MAX_STATUS_SCROLL_FONT_DP, clamped.statusScrollFontDp)
    }

    /** @author bomo 三级门禁第二级：大类总闸默认全开，且写入 / 读回不变形。 */
    @Test
    fun categoryGatesDefaultOnAndSurviveRoundTrip() {
        val defaults = ModuleSettingsSnapshot.readFrom(InMemoryPreferences())
        assertTrue(defaults.categoryRadialEnabled)
        assertTrue(defaults.categoryZoomEnabled)
        assertTrue(defaults.categoryNotifyEnabled)
        assertTrue(defaults.categorySystemEnabled)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(categoryZoomEnabled = false).writeTo(preferences.edit()).commit()

        val restored = ModuleSettingsSnapshot.readFrom(preferences)
        assertFalse(restored.categoryZoomEnabled)
        assertTrue(restored.categoryRadialEnabled)
        assertTrue(restored.categoryNotifyEnabled)
        assertTrue(restored.categorySystemEnabled)
    }

    /** @author bomo 老版本没有大类键：呼出菜单由两侧角区开关推导，系统增强由两个子开关推导。 */
    @Test
    fun legacyPreferencesDeriveCategoryGatesFromChildSwitches() {
        val bothCornersOff =
            InMemoryPreferences(
                ModulePreferences.KEY_LEFT_CORNER_ENABLED to false,
                ModulePreferences.KEY_RIGHT_CORNER_ENABLED to false,
            )
        assertFalse(ModuleSettingsSnapshot.readFrom(bothCornersOff).categoryRadialEnabled)

        val leftCornerOn =
            InMemoryPreferences(ModulePreferences.KEY_LEFT_CORNER_ENABLED to true)
        assertTrue(ModuleSettingsSnapshot.readFrom(leftCornerOn).categoryRadialEnabled)

        val systemFeaturesOff = InMemoryPreferences()
        ModuleSettingsSnapshot(
            outsideTapCloseMode = OutsideTapCloseMode.Disabled,
        ).writeTo(systemFeaturesOff.edit()).commit()
        for (key in RETIRED_CATEGORY_KEYS) {
            systemFeaturesOff.edit().remove(key).commit()
        }
        assertFalse(ModuleSettingsSnapshot.readFrom(systemFeaturesOff).categorySystemEnabled)
    }

    /** @author bomo 系统增强大类关闭后，子开关的「生效值」必须整体失效，而不是各命令自行判断。 */
    @Test
    fun systemCategoryGateDisablesChildFeatures() {
        val on =
            ModuleSettingsSnapshot(
                outsideTapCloseMode = OutsideTapCloseMode.DoubleTap,
                categorySystemEnabled = true,
            )
        assertEquals(OutsideTapCloseMode.DoubleTap, on.effectiveOutsideTapCloseMode)
        assertEquals(WindowGestureAction.Close, on.effectiveWindowGestureZoomHandleSwipeUp)

        val off = on.copy(categorySystemEnabled = false)
        assertEquals(OutsideTapCloseMode.Disabled, off.effectiveOutsideTapCloseMode)
        assertEquals(WindowGestureAction.None, off.effectiveWindowGestureZoomHandleSwipeUp)
    }

    @Test
    fun pauseSwitchesRoundTripIndependently() {
        for (landscape in listOf(false, true)) {
            for (game in listOf(false, true)) {
                val preferences = InMemoryPreferences()
                val expected = ModuleSettingsSnapshot(
                    enabled = true,
                    pauseInLandscape = landscape,
                    pauseInGameMode = game,
                )
                expected.writeTo(preferences.edit()).commit()
                assertEquals(expected, ModuleSettingsSnapshot.readFrom(preferences))
            }
        }
    }

    @Test
    fun eitherEnabledPauseRuleBlocksItsEnvironment() {
        val defaults = ModuleSettingsSnapshot()
        assertFalse(defaults.isPausedByEnvironment(landscape = false, gameMode = false))
        assertTrue(defaults.isPausedByEnvironment(landscape = true, gameMode = false))
        assertTrue(defaults.isPausedByEnvironment(landscape = false, gameMode = true))

        val allowLandscape = defaults.copy(pauseInLandscape = false)
        assertFalse(allowLandscape.isPausedByEnvironment(landscape = true, gameMode = false))
        assertTrue(allowLandscape.isPausedByEnvironment(landscape = true, gameMode = true))

        val allowGames = defaults.copy(pauseInGameMode = false)
        assertFalse(allowGames.isPausedByEnvironment(landscape = false, gameMode = true))
        assertTrue(allowGames.isPausedByEnvironment(landscape = true, gameMode = true))

        val allowBoth = defaults.copy(pauseInLandscape = false, pauseInGameMode = false)
        assertFalse(allowBoth.isPausedByEnvironment(landscape = true, gameMode = true))
    }

    @Test
    fun unknownOutsideTapModeFailsClosed() {
        val preferences =
            InMemoryPreferences(ModulePreferences.KEY_OUTSIDE_TAP_CLOSE_MODE to 99)

        assertEquals(
            OutsideTapCloseMode.Disabled,
            ModuleSettingsSnapshot.readFrom(preferences).outsideTapCloseMode,
        )
    }

    @Test
    fun cornerRangeIsClampedWhenRead() {
        val preferences =
            InMemoryPreferences(
                ModulePreferences.KEY_CORNER_TRIGGER_RANGE_DP to 8,
            )

        val snapshot = ModuleSettingsSnapshot.readFrom(preferences)

        assertEquals(24, snapshot.cornerTriggerRangeDp)
    }

    @Test
    fun cornerRangeIsClampedAndRoundTripsWhenWritten() {
        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            cornerTriggerRangeDp = 200,
        ).writeTo(preferences.edit()).commit()

        assertEquals(
            160,
            preferences.getInt(ModulePreferences.KEY_CORNER_TRIGGER_RANGE_DP, 0),
        )
        val restored = ModuleSettingsSnapshot.readFrom(preferences)
        assertEquals(160, restored.cornerTriggerRangeDp)
    }

    /** @author bomo 外圈最近使用补齐开关：默认关闭，可独立写入并回读。 */
    @Test
    fun fillOuterWithRecentDefaultsOffAndRoundTrips() {
        assertFalse(ModuleSettingsSnapshot().fillOuterWithRecent)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(fillOuterWithRecent = true).writeTo(preferences.edit()).commit()

        assertEquals(
            true,
            preferences.getBoolean(ModulePreferences.KEY_FILL_OUTER_WITH_RECENT, false),
        )
        assertTrue(ModuleSettingsSnapshot.readFrom(preferences).fillOuterWithRecent)
    }

    /** @author bomo 扇形半径缩放百分比：默认 100，写入回读一致，越界钳制到合法区间。 */
    @Test
    fun radialRadiusPercentDefaultsRoundTripsAndClamps() {
        assertEquals(100, ModuleSettingsSnapshot().radialRadiusPercent)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(radialRadiusPercent = 130).writeTo(preferences.edit()).commit()
        assertEquals(
            130,
            preferences.getInt(ModulePreferences.KEY_RADIAL_RADIUS_PERCENT, -1),
        )
        assertEquals(130, ModuleSettingsSnapshot.readFrom(preferences).radialRadiusPercent)

        assertEquals(150, ModulePreferences.coerceRadialRadiusPercent(200))
        assertEquals(60, ModulePreferences.coerceRadialRadiusPercent(10))
    }

    /** @author bomo 选中圈厚度百分比：默认 100，写入回读一致，越界钳制（50 ~ 250）。 */
    @Test
    fun selectionRingWidthPercentDefaultsRoundTripsAndClamps() {
        assertEquals(100, ModuleSettingsSnapshot().selectionRingWidthPercent)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(selectionRingWidthPercent = 180).writeTo(preferences.edit()).commit()
        assertEquals(
            180,
            preferences.getInt(ModulePreferences.KEY_SELECTION_RING_WIDTH_PERCENT, -1),
        )
        assertEquals(
            180,
            ModuleSettingsSnapshot.readFrom(preferences).selectionRingWidthPercent,
        )

        assertEquals(250, ModulePreferences.coerceSelectionRingWidthPercent(300))
        assertEquals(50, ModulePreferences.coerceSelectionRingWidthPercent(10))
    }

    /** @author bomo 选中圈颜色：默认跟随系统（-2），写入回读一致；自定义 ARGB 原样保留。 */
    @Test
    fun selectionRingColorDefaultsRoundTrips() {
        assertEquals(
            ModulePreferences.SELECTION_RING_COLOR_SYSTEM,
            ModuleSettingsSnapshot().selectionRingColorArgb,
        )

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(selectionRingColorArgb = 0xFF34C759.toInt())
            .writeTo(preferences.edit())
            .commit()
        assertEquals(
            0xFF34C759.toInt(),
            preferences.getInt(ModulePreferences.KEY_SELECTION_RING_COLOR, -1),
        )
        assertEquals(
            0xFF34C759.toInt(),
            ModuleSettingsSnapshot.readFrom(preferences).selectionRingColorArgb,
        )
    }

    /** @author bomo 面板缩放：读入越界脏值应钳到合法区间（滑条与远端配置都可能写入越界值）。 */
    @Test
    fun panelScaleIsClampedWhenRead() {
        val tooSmall = InMemoryPreferences(ModulePreferences.KEY_PANEL_SCALE_PERCENT to 10)
        val tooLarge = InMemoryPreferences(ModulePreferences.KEY_PANEL_SCALE_PERCENT to 400)

        assertEquals(
            ModulePreferences.MIN_PANEL_SCALE_PERCENT,
            ModuleSettingsSnapshot.readFrom(tooSmall).panelScalePercent,
        )
        assertEquals(
            ModulePreferences.MAX_PANEL_SCALE_PERCENT,
            ModuleSettingsSnapshot.readFrom(tooLarge).panelScalePercent,
        )
    }

    /** @author bomo 面板缩放：写入时钳制并原样回读（设置界面滑条依赖这个闭环）。 */
    @Test
    fun panelScaleIsClampedAndRoundTripsWhenWritten() {
        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(panelScalePercent = 5).writeTo(preferences.edit()).commit()

        assertEquals(
            ModulePreferences.MIN_PANEL_SCALE_PERCENT,
            preferences.getInt(ModulePreferences.KEY_PANEL_SCALE_PERCENT, 0),
        )

        val restored = ModuleSettingsSnapshot.readFrom(preferences)
        assertEquals(ModulePreferences.MIN_PANEL_SCALE_PERCENT, restored.panelScalePercent)
    }

    /** @author bomo 默认缩放 = 80%（2026-09-22 与用户确认的取值），改默认值必须同时改这里的期望。 */
    @Test
    fun panelScaleDefaultIsEightyPercent() {
        assertEquals(80, ModulePreferences.DEFAULT_PANEL_SCALE_PERCENT)
        assertEquals(80, ModuleSettingsSnapshot().panelScalePercent)
    }

    /** @author bomo 屏蔽范围（P3-C3）：模式 + 名单写入 / 读回不变形，空格与重复项被规整。 */
    @Test
    fun headsUpScopeRoundTripsWithNormalisedList() {
        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            categoryNotifyEnabled = true,
            headsUpSilenced = true,
            headsUpOnlyListed = true,
            headsUpSilencePackages = listOf("com.xingin.xhs", " com.tencent.mm ", "com.xingin.xhs"),
        ).writeTo(preferences.edit()).commit()

        val restored = ModuleSettingsSnapshot.readFrom(preferences)

        assertTrue(restored.headsUpOnlyListed)
        assertTrue(restored.headsUpSilencedActive)
        assertEquals(listOf("com.xingin.xhs", "com.tencent.mm"), restored.headsUpSilencePackages)
    }

    /** @author bomo 老用户没有范围键：默认「全部应用」，保持 P3-C2 的行为不变。 */
    @Test
    fun headsUpScopeDefaultsToAllApps() {
        val legacy = InMemoryPreferences(ModulePreferences.KEY_HEADS_UP_SILENCED to true)
        val snapshot = ModuleSettingsSnapshot.readFrom(legacy)

        assertFalse(snapshot.headsUpOnlyListed)
        assertTrue(snapshot.headsUpSilencePackages.isEmpty())
        assertTrue(snapshot.shouldSilenceHeadsUp("com.any.package"))
    }

    /** @author bomo 气泡通知（P3-C5）：四个键写入 / 读回不变形，名单规整，秒数越界被钳制。 */
    @Test
    fun bubbleSettingsRoundTripAndClamp() {
        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            categoryNotifyEnabled = true,
            bubbleEnabled = true,
            bubblePackages = listOf("com.xingin.xhs", " com.tencent.mm ", "com.xingin.xhs"),
            bubbleTimeoutSeconds = 99,
            bubbleTimeoutAction = BubbleTimeoutAction.DOCK,
            bubblePreviewEnabled = true,
            bubbleMaxExpanded = 99,
        ).writeTo(preferences.edit()).commit()

        val restored = ModuleSettingsSnapshot.readFrom(preferences)

        assertTrue(restored.bubbleEnabled)
        assertEquals(listOf("com.xingin.xhs", "com.tencent.mm"), restored.bubblePackages)
        assertEquals(ModulePreferences.MAX_BUBBLE_TIMEOUT_SECONDS, restored.bubbleTimeoutSeconds)
        assertEquals(BubbleTimeoutAction.DOCK, restored.bubbleTimeoutActionEffective)
        assertTrue(restored.bubblePreviewEnabled)
        assertTrue(restored.bubblePreviewActive)
        assertEquals("展开条数超出上限时钳制到 3", ModulePreferences.MAX_BUBBLE_MAX_EXPANDED, restored.bubbleMaxExpanded)
        assertEquals(3, restored.bubbleMaxExpandedClamped)
    }

    @Test
    fun bubbleMaxExpandedDefaultsAndClamps() {
        val defaults = ModuleSettingsSnapshot.readFrom(InMemoryPreferences())
        assertEquals(ModulePreferences.DEFAULT_BUBBLE_MAX_EXPANDED, defaults.bubbleMaxExpanded)
        assertEquals(2, defaults.bubbleMaxExpandedClamped)

        val low = ModuleSettingsSnapshot.readFrom(InMemoryPreferences(ModulePreferences.KEY_BUBBLE_MAX_EXPANDED to 0))
        assertEquals(ModulePreferences.MIN_BUBBLE_MAX_EXPANDED, low.bubbleMaxExpandedClamped)

        val high = ModuleSettingsSnapshot.readFrom(InMemoryPreferences(ModulePreferences.KEY_BUBBLE_MAX_EXPANDED to 7))
        assertEquals(ModulePreferences.MAX_BUBBLE_MAX_EXPANDED, high.bubbleMaxExpandedClamped)
    }

    @Test
    fun configSnapshotCodecPreservesBubbleMaxExpanded() {
        val snapshot =
            ModuleSettingsSnapshot(
                bubbleEnabled = true,
                bubblePreviewEnabled = true,
                bubbleMaxExpanded = 3,
            )
        val encoded = ConfigSnapshotCodec.encode(snapshot)
        val decoded = ConfigSnapshotCodec.decode(encoded)
        assertEquals(snapshot, decoded)
        assertEquals(3, decoded?.bubbleMaxExpanded)
        assertEquals(3, decoded?.bubbleMaxExpandedClamped)
    }

    /** @author bomo P3-C5 首版只有「变暗 / 消失」两态：老键 true 要迁移成「直接消失」。 */
    @Test
    fun legacyBubbleDismissFlagMigratesToDismissAction() {
        val legacy = InMemoryPreferences(ModulePreferences.KEY_BUBBLE_DISMISS_ON_TIMEOUT to true)
        assertEquals(
            BubbleTimeoutAction.DISMISS,
            ModuleSettingsSnapshot.readFrom(legacy).bubbleTimeoutActionEffective,
        )

        val legacyOff = InMemoryPreferences(ModulePreferences.KEY_BUBBLE_DISMISS_ON_TIMEOUT to false)
        assertEquals(
            BubbleTimeoutAction.DIM,
            ModuleSettingsSnapshot.readFrom(legacyOff).bubbleTimeoutActionEffective,
        )
    }

    /** @author bomo 非法到点行为一律回落到「变暗」，不让脏值把气泡卡在没有出口的状态。 */
    @Test
    fun unknownTimeoutActionFallsBackToDim() {
        val dirty = InMemoryPreferences(ModulePreferences.KEY_BUBBLE_TIMEOUT_ACTION to 77)
        assertEquals(
            BubbleTimeoutAction.DIM,
            ModuleSettingsSnapshot.readFrom(dirty).bubbleTimeoutActionEffective,
        )
    }

    /** @author bomo 气泡的三个门槛：大类总闸、开关、名单非空，缺一个都不生效。 */
    @Test
    fun bubbleRequiresCategorySwitchAndNonEmptyList() {
        assertFalse(ModuleSettingsSnapshot().bubbleActive)

        val listed = ModuleSettingsSnapshot(categoryNotifyEnabled = true, bubbleEnabled = true)
        assertFalse("名单为空时不生效", listed.bubbleActive)

        val ready =
            ModuleSettingsSnapshot(
                categoryNotifyEnabled = true,
                bubbleEnabled = true,
                bubblePackages = listOf("com.tencent.mm"),
            )
        assertTrue(ready.bubbleActive)
        assertTrue(ready.acceptsBubble("com.tencent.mm"))
        assertFalse(ready.acceptsBubble("com.xingin.xhs"))
        assertFalse("包名读不出时不冒", ready.acceptsBubble(null))

        val categoryOff = ready.copy(categoryNotifyEnabled = false)
        assertFalse("大类总闸关闭必须整体失效", categoryOff.bubbleActive)
    }

    /** @author bomo 即时建议（P3-C7）：总闸 + 四类子项往返不变形。 */
    @Test
    fun suggestionSettingsRoundTrip() {
        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            categoryNotifyEnabled = true,
            suggestionEnabled = true,
            suggestionTorch = false,
            suggestionMusic = true,
            suggestionInstall = false,
            suggestionClipboard = true,
        ).writeTo(preferences.edit()).commit()

        val restored = ModuleSettingsSnapshot.readFrom(preferences)

        assertTrue(restored.suggestionEnabled)
        assertFalse(restored.suggestionTorch)
        assertTrue(restored.suggestionMusic)
        assertFalse(restored.suggestionInstall)
        assertTrue(restored.suggestionClipboard)
        assertTrue(restored.suggestionActive)
    }

    /** @author bomo 系统域：重启清空最近任务默认关，受系统大类总闸约束。 */
    @Test
    fun recentsClearOnBootDefaultsOffAndFollowsCategoryGate() {
        assertFalse(ModuleSettingsSnapshot().recentsClearOnBoot)
        assertFalse(ModuleSettingsSnapshot().recentsClearOnBootActive)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(categorySystemEnabled = true, recentsClearOnBoot = true)
            .writeTo(preferences.edit())
            .commit()
        val restored = ModuleSettingsSnapshot.readFrom(preferences)
        assertTrue(restored.recentsClearOnBoot)
        assertTrue(restored.recentsClearOnBootActive)
        assertFalse(
            "系统大类总闸关闭必须整体失效",
            restored.copy(categorySystemEnabled = false).recentsClearOnBootActive,
        )
    }

    /** @author bomo 系统域：内容拖拽白名单要「开关 + 非空名单 + 大类总闸」三者同时成立。 */
    @Test
    fun dragUnlockRequiresSwitchListAndCategoryGate() {
        assertFalse(ModuleSettingsSnapshot().dragUnlockActive)
        assertFalse(
            "开关打开但名单为空时不算生效",
            ModuleSettingsSnapshot(
                categorySystemEnabled = true,
                dragUnlockEnabled = true,
            ).dragUnlockActive,
        )
        assertFalse(
            "只勾名单不开开关不算生效",
            ModuleSettingsSnapshot(
                categorySystemEnabled = true,
                dragUnlockPackages = listOf("com.tencent.mm"),
            ).dragUnlockActive,
        )
        assertTrue(
            ModuleSettingsSnapshot(
                categorySystemEnabled = true,
                dragUnlockEnabled = true,
                dragUnlockPackages = listOf("com.tencent.mm"),
            ).dragUnlockActive,
        )
        assertFalse(
            "系统大类总闸关闭必须整体失效",
            ModuleSettingsSnapshot(
                categorySystemEnabled = false,
                dragUnlockEnabled = true,
                dragUnlockPackages = listOf("com.tencent.mm"),
            ).dragUnlockActive,
        )
    }

    /** @author bomo 小白条单击 / 双击：默认无动作，写入回读不变形，受系统大类总闸约束。 */
    @Test
    fun navHandleGesturesDefaultToNoneAndRoundTrip() {
        val defaults = ModuleSettingsSnapshot.readFrom(InMemoryPreferences())
        assertEquals(WindowGestureAction.None, defaults.windowGestureHandleSingle)
        assertEquals(WindowGestureAction.None, defaults.windowGestureHandleDouble)
        assertFalse(defaults.windowGestureHandleSingleDeferred)

        val preferences = InMemoryPreferences()
        ModuleSettingsSnapshot(
            windowGestureHandleSingle = WindowGestureAction.MiniFloat,
            windowGestureHandleDouble = WindowGestureAction.Home,
        ).writeTo(preferences.edit()).commit()

        val restored = ModuleSettingsSnapshot.readFrom(preferences)
        assertEquals(WindowGestureAction.MiniFloat, restored.windowGestureHandleSingle)
        assertEquals(WindowGestureAction.Home, restored.windowGestureHandleDouble)
        assertTrue("双击位有动作时单击必须延迟确认", restored.windowGestureHandleSingleDeferred)

        val gateOff = restored.copy(categorySystemEnabled = false)
        assertEquals(WindowGestureAction.None, gateOff.effectiveWindowGestureHandleSingle)
        assertEquals(WindowGestureAction.None, gateOff.effectiveWindowGestureHandleDouble)
    }

    /** @author bomo 即时建议的三级门禁：大类总闸关 / 建议总闸关时任何一类都不许冒。 */
    @Test
    fun suggestionRequiresCategoryAndMasterSwitch() {
        assertFalse(ModuleSettingsSnapshot().suggestionActive)
        assertFalse("总闸关闭时子项即便开着也不生效", ModuleSettingsSnapshot().acceptsSuggestion(SuggestionKind.TORCH))

        val ready = ModuleSettingsSnapshot(categoryNotifyEnabled = true, suggestionEnabled = true)
        assertTrue(ready.suggestionActive)
        assertTrue(ready.acceptsSuggestion(SuggestionKind.TORCH))
        assertFalse(
            "子项关掉后只屏蔽这一类",
            ready.copy(suggestionTorch = false).acceptsSuggestion(SuggestionKind.TORCH),
        )
        assertTrue(ready.copy(suggestionTorch = false).acceptsSuggestion(SuggestionKind.MUSIC))
        assertFalse("大类总闸关闭必须整体失效", ready.copy(categoryNotifyEnabled = false).suggestionActive)
    }
}

private val RETIRED_CATEGORY_KEYS =
    listOf(
        ModulePreferences.KEY_CATEGORY_RADIAL_ENABLED,
        ModulePreferences.KEY_CATEGORY_ZOOM_ENABLED,
        ModulePreferences.KEY_CATEGORY_NOTIFY_ENABLED,
        ModulePreferences.KEY_CATEGORY_SYSTEM_ENABLED,
    )

internal class InMemoryPreferences(vararg initialValues: Pair<String, Any>) : SharedPreferences {
    private val values = linkedMapOf(*initialValues)

    override fun getAll(): Map<String, *> = values.toMap()

    override fun getString(key: String, defValue: String?): String? =
        values[key]?.let { it as String } ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        values[key]?.let { it as Set<String> } ?: defValues

    override fun getInt(key: String, defValue: Int): Int = values[key]?.let { it as Int } ?: defValue

    override fun getLong(key: String, defValue: Long): Long = values[key]?.let { it as Long } ?: defValue

    override fun getFloat(key: String, defValue: Float): Float = values[key]?.let { it as Float } ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        values[key]?.let { it as Boolean } ?: defValue

    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val updates = linkedMapOf<String, Any>()
        private val removals = linkedSetOf<String>()
        private var clear = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor =
            updateNullable(key, value)

        override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor =
            updateNullable(key, values?.toSet())

        override fun putInt(key: String, value: Int): SharedPreferences.Editor = update(key, value)

        override fun putLong(key: String, value: Long): SharedPreferences.Editor = update(key, value)

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = update(key, value)

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = update(key, value)

        override fun remove(key: String): SharedPreferences.Editor = apply {
            updates.remove(key)
            removals += key
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clear = true
            updates.clear()
            removals.clear()
        }

        override fun commit(): Boolean {
            applyChanges()
            return true
        }

        override fun apply() = applyChanges()

        private fun update(key: String, value: Any): SharedPreferences.Editor = apply {
            removals -= key
            updates[key] = value
        }

        private fun updateNullable(key: String, value: Any?): SharedPreferences.Editor =
            if (value == null) remove(key) else update(key, value)

        private fun applyChanges() {
            if (clear) values.clear()
            removals.forEach(values::remove)
            values.putAll(updates)
        }
    }
}
