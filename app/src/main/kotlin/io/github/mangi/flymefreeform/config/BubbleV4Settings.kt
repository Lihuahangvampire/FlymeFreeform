/*
 * FlymeFreeform — 通知域：气泡通知 v4（四态：消息气泡 / 贴边把手与重叠图标组 / 对话消息态 / 全量消息态）。
 *
 * 独立成一个设置块挂在 ModuleSettingsSnapshot.bubbleV4 下，读写规则全部收在这里：
 *  - 枚举字符串只接受白名单值，数字统一钳制；
 *  - writeTo/readFrom 与 ConfigSnapshotCodec 的整份快照广播天然兼容（跨进程立即生效）；
 *  - 默认值与 `bubble-v4-proposal.html` 原型一致。
 */

package io.github.mangi.flymefreeform.config

import android.content.SharedPreferences

internal data class BubbleV4Settings(
    val bubbleShape: String = DEFAULT_BUBBLE_SHAPE,
    val bubbleSizeDp: Int = DEFAULT_BUBBLE_SIZE_DP,
    val bubbleNameLayout: String = DEFAULT_BUBBLE_NAME_LAYOUT,
    val bubbleBadgePos: String = DEFAULT_BUBBLE_BADGE_POS,
    val bubbleGapDp: Int = DEFAULT_BUBBLE_GAP_DP,
    val bubbleOpacity: Int = DEFAULT_BUBBLE_OPACITY,
    val bubbleSurface: String = DEFAULT_BUBBLE_SURFACE,
    val showBubbleBadge: Boolean = DEFAULT_SHOW_BUBBLE_BADGE,
    val dockHandleStyle: String = DEFAULT_DOCK_HANDLE_STYLE,
    val dockHandleHeightDp: Int = DEFAULT_DOCK_HANDLE_HEIGHT_DP,
    val dockHandleWidthDp: Int = DEFAULT_DOCK_HANDLE_WIDTH_DP,
    val dockIconSizeDp: Int = DEFAULT_DOCK_ICON_SIZE_DP,
    val dockOverlapDp: Int = DEFAULT_DOCK_OVERLAP_DP,
    val dockOpacity: Int = DEFAULT_DOCK_OPACITY,
    val dockColor: String = DEFAULT_DOCK_COLOR,
    val dockBadge: Boolean = DEFAULT_DOCK_BADGE,
    val dockBreathe: Boolean = DEFAULT_DOCK_BREATHE,
    val dialogueWidthDp: Int = DEFAULT_DIALOGUE_WIDTH_DP,
    val fullHeightPercent: Int = DEFAULT_FULL_HEIGHT_PERCENT,
    val fullLines: String = DEFAULT_FULL_LINES,
    val scrimClose: Boolean = DEFAULT_SCRIM_CLOSE,
    val autoDockSeconds: Int = DEFAULT_AUTO_DOCK_SECONDS,
    val dockNewBehavior: String = DEFAULT_DOCK_NEW_BEHAVIOR,
    val panelAutoCollapseSeconds: Int = DEFAULT_PANEL_AUTO_COLLAPSE_SECONDS,
    val motion: Boolean = DEFAULT_MOTION,
    val haptic: Boolean = DEFAULT_HAPTIC,
    val dockSide: String = DEFAULT_DOCK_SIDE,
    val stackYPercent: Int = DEFAULT_STACK_Y_PERCENT,
    val dockAnchorPercent: Int = DEFAULT_DOCK_ANCHOR_PERCENT,
) {
    val dockOnLeft: Boolean get() = dockSide == SIDE_LEFT

    val dockSideLeft: Boolean get() = dockSide == SIDE_LEFT

    /** 角标是否画在右上角（false = 右下角）。 */
    val badgeOnTop: Boolean get() = bubbleBadgePos == BADGE_TOP_RIGHT

    /** 正文行数上限：0 表示不截断（full）。 */
    val fullBodyMaxLines: Int
        get() =
            when (fullLines) {
                LINES_FULL -> 0
                LINES_2 -> 2
                else -> 3
            }

    /** 写入端归一：即使内存对象被直接改过，落盘前仍收口到合法范围。 */
    fun normalized(): BubbleV4Settings =
        copy(
            bubbleShape = pick(bubbleShape, SHAPES, DEFAULT_BUBBLE_SHAPE),
            bubbleSizeDp = bubbleSizeDp.coerceIn(MIN_BUBBLE_SIZE_DP, MAX_BUBBLE_SIZE_DP),
            bubbleNameLayout = pick(bubbleNameLayout, NAME_LAYOUTS, DEFAULT_BUBBLE_NAME_LAYOUT),
            bubbleBadgePos = pick(bubbleBadgePos, BADGE_POSITIONS, DEFAULT_BUBBLE_BADGE_POS),
            bubbleGapDp = bubbleGapDp.coerceIn(MIN_BUBBLE_GAP_DP, MAX_BUBBLE_GAP_DP),
            bubbleOpacity = bubbleOpacity.coerceIn(MIN_OPACITY, 100),
            bubbleSurface = pick(bubbleSurface, SURFACES, DEFAULT_BUBBLE_SURFACE),
            dockHandleStyle = pick(dockHandleStyle, DOCK_HANDLE_STYLES, DEFAULT_DOCK_HANDLE_STYLE),
            dockHandleHeightDp = dockHandleHeightDp.coerceIn(MIN_DOCK_HANDLE_HEIGHT_DP, MAX_DOCK_HANDLE_HEIGHT_DP),
            dockHandleWidthDp = dockHandleWidthDp.coerceIn(MIN_DOCK_HANDLE_WIDTH_DP, MAX_DOCK_HANDLE_WIDTH_DP),
            dockIconSizeDp = dockIconSizeDp.coerceIn(MIN_DOCK_ICON_SIZE_DP, MAX_DOCK_ICON_SIZE_DP),
            dockOverlapDp = dockOverlapDp.coerceIn(MIN_DOCK_OVERLAP_DP, MAX_DOCK_OVERLAP_DP),
            dockOpacity = dockOpacity.coerceIn(MIN_DOCK_OPACITY, 100),
            dockColor = pick(dockColor, DOCK_COLORS, DEFAULT_DOCK_COLOR),
            dialogueWidthDp = dialogueWidthDp.coerceIn(MIN_DIALOGUE_WIDTH_DP, MAX_DIALOGUE_WIDTH_DP),
            fullHeightPercent = fullHeightPercent.coerceIn(MIN_FULL_HEIGHT_PERCENT, MAX_FULL_HEIGHT_PERCENT),
            fullLines = pick(fullLines, FULL_LINE_OPTIONS, DEFAULT_FULL_LINES),
            autoDockSeconds = coerceAutoDock(autoDockSeconds),
            dockNewBehavior = pick(dockNewBehavior, DOCK_NEW_BEHAVIORS, DEFAULT_DOCK_NEW_BEHAVIOR),
            panelAutoCollapseSeconds = coercePanelAutoCollapse(panelAutoCollapseSeconds),
            dockSide = pick(dockSide, SIDES, DEFAULT_DOCK_SIDE),
            stackYPercent = stackYPercent.coerceIn(MIN_STACK_Y_PERCENT, MAX_STACK_Y_PERCENT),
            dockAnchorPercent = dockAnchorPercent.coerceIn(MIN_DOCK_ANCHOR_PERCENT, MAX_DOCK_ANCHOR_PERCENT),
        )

    fun writeTo(editor: SharedPreferences.Editor) {
        val v = normalized()
        editor
            .putString(KEY_BUBBLE_SHAPE, v.bubbleShape)
            .putInt(KEY_BUBBLE_SIZE, v.bubbleSizeDp)
            .putString(KEY_BUBBLE_NAME_LAYOUT, v.bubbleNameLayout)
            .putString(KEY_BUBBLE_BADGE_POS, v.bubbleBadgePos)
            .putInt(KEY_BUBBLE_GAP, v.bubbleGapDp)
            .putInt(KEY_BUBBLE_OPACITY, v.bubbleOpacity)
            .putString(KEY_BUBBLE_SURFACE, v.bubbleSurface)
            .putBoolean(KEY_SHOW_BUBBLE_BADGE, v.showBubbleBadge)
            .putString(KEY_DOCK_HANDLE_STYLE, v.dockHandleStyle)
            .putInt(KEY_DOCK_HANDLE_HEIGHT, v.dockHandleHeightDp)
            .putInt(KEY_DOCK_HANDLE_WIDTH, v.dockHandleWidthDp)
            .putInt(KEY_DOCK_ICON_SIZE, v.dockIconSizeDp)
            .putInt(KEY_DOCK_OVERLAP, v.dockOverlapDp)
            .putInt(KEY_DOCK_OPACITY, v.dockOpacity)
            .putString(KEY_DOCK_COLOR, v.dockColor)
            .putBoolean(KEY_DOCK_BADGE, v.dockBadge)
            .putBoolean(KEY_DOCK_BREATHE, v.dockBreathe)
            .putInt(KEY_DIALOGUE_WIDTH, v.dialogueWidthDp)
            .putInt(KEY_FULL_HEIGHT, v.fullHeightPercent)
            .putString(KEY_FULL_LINES, v.fullLines)
            .putBoolean(KEY_SCRIM_CLOSE, v.scrimClose)
            .putInt(KEY_AUTO_DOCK_SECONDS, v.autoDockSeconds)
            .putString(KEY_DOCK_NEW_BEHAVIOR, v.dockNewBehavior)
            .putInt(KEY_PANEL_AUTO_COLLAPSE, v.panelAutoCollapseSeconds)
            .putBoolean(KEY_MOTION, v.motion)
            .putBoolean(KEY_HAPTIC, v.haptic)
            .putString(KEY_DOCK_SIDE, v.dockSide)
            .putInt(KEY_STACK_Y, v.stackYPercent)
            .putInt(KEY_DOCK_ANCHOR, v.dockAnchorPercent)
    }

    companion object {
        private const val KEY_PREFIX = "bubble_v4_"
        const val KEY_BUBBLE_SHAPE = KEY_PREFIX + "shape_v1"
        const val KEY_BUBBLE_SIZE = KEY_PREFIX + "size_dp_v1"
        const val KEY_BUBBLE_NAME_LAYOUT = KEY_PREFIX + "name_layout_v1"
        const val KEY_BUBBLE_BADGE_POS = KEY_PREFIX + "badge_pos_v1"
        const val KEY_BUBBLE_GAP = KEY_PREFIX + "gap_dp_v1"
        const val KEY_BUBBLE_OPACITY = KEY_PREFIX + "opacity_v1"
        const val KEY_BUBBLE_SURFACE = KEY_PREFIX + "surface_v1"
        const val KEY_SHOW_BUBBLE_BADGE = KEY_PREFIX + "show_badge_v1"
        const val KEY_DOCK_HANDLE_STYLE = KEY_PREFIX + "dock_handle_style_v1"
        const val KEY_DOCK_HANDLE_HEIGHT = KEY_PREFIX + "dock_handle_height_dp_v1"
        const val KEY_DOCK_HANDLE_WIDTH = KEY_PREFIX + "dock_handle_width_dp_v1"
        const val KEY_DOCK_ICON_SIZE = KEY_PREFIX + "dock_icon_size_dp_v1"
        const val KEY_DOCK_OVERLAP = KEY_PREFIX + "dock_overlap_dp_v1"
        const val KEY_DOCK_OPACITY = KEY_PREFIX + "dock_opacity_v1"
        const val KEY_DOCK_COLOR = KEY_PREFIX + "dock_color_v1"
        const val KEY_DOCK_BADGE = KEY_PREFIX + "dock_badge_v1"
        const val KEY_DOCK_BREATHE = KEY_PREFIX + "dock_breathe_v1"
        const val KEY_DIALOGUE_WIDTH = KEY_PREFIX + "dialogue_width_dp_v1"
        const val KEY_FULL_HEIGHT = KEY_PREFIX + "full_height_percent_v1"
        const val KEY_FULL_LINES = KEY_PREFIX + "full_lines_v1"
        const val KEY_SCRIM_CLOSE = KEY_PREFIX + "scrim_close_v1"
        const val KEY_AUTO_DOCK_SECONDS = KEY_PREFIX + "auto_dock_seconds_v1"
        const val KEY_DOCK_NEW_BEHAVIOR = KEY_PREFIX + "dock_new_behavior_v1"
        const val KEY_PANEL_AUTO_COLLAPSE = KEY_PREFIX + "panel_auto_collapse_seconds_v1"
        const val KEY_MOTION = KEY_PREFIX + "motion_v1"
        const val KEY_HAPTIC = KEY_PREFIX + "haptic_v1"
        const val KEY_DOCK_SIDE = KEY_PREFIX + "dock_side_v1"
        const val KEY_STACK_Y = KEY_PREFIX + "stack_y_percent_v1"
        const val KEY_DOCK_ANCHOR = KEY_PREFIX + "dock_anchor_percent_v1"

        const val SHAPE_SQUIRCLE = "squircle"
        const val SHAPE_CIRCLE = "circle"
        const val SHAPE_PILL = "pill"
        val SHAPES = listOf(SHAPE_SQUIRCLE, SHAPE_CIRCLE, SHAPE_PILL)

        const val NAME_INSIDE = "inside"
        const val NAME_TAG = "tag"
        val NAME_LAYOUTS = listOf(NAME_INSIDE, NAME_TAG)

        const val BADGE_TOP_RIGHT = "top-right"
        const val BADGE_BOTTOM_RIGHT = "bottom-right"
        val BADGE_POSITIONS = listOf(BADGE_TOP_RIGHT, BADGE_BOTTOM_RIGHT)

        const val SURFACE_GLASS = "glass"
        const val SURFACE_SOLID = "solid"
        const val SURFACE_TINT = "tint"
        val SURFACES = listOf(SURFACE_GLASS, SURFACE_SOLID, SURFACE_TINT)

        const val DOCK_STYLE_CAPSULE = "capsule"
        const val DOCK_STYLE_ICON = "icon"
        const val DOCK_STYLE_BAR = "bar"
        val DOCK_HANDLE_STYLES = listOf(DOCK_STYLE_CAPSULE, DOCK_STYLE_ICON, DOCK_STYLE_BAR)

        const val DOCK_COLOR_GRAY = "gray"
        const val DOCK_COLOR_APP = "app"
        const val DOCK_COLOR_DARK = "dark"
        val DOCK_COLORS = listOf(DOCK_COLOR_GRAY, DOCK_COLOR_APP, DOCK_COLOR_DARK)

        const val LINES_2 = "2"
        const val LINES_3 = "3"
        const val LINES_FULL = "full"
        val FULL_LINE_OPTIONS = listOf(LINES_2, LINES_3, LINES_FULL)

        const val NEW_BEHAVIOR_POPUP = "popup"
        const val NEW_BEHAVIOR_BREATHE = "breathe"
        val DOCK_NEW_BEHAVIORS = listOf(NEW_BEHAVIOR_POPUP, NEW_BEHAVIOR_BREATHE)

        const val SIDE_RIGHT = "right"
        const val SIDE_LEFT = "left"
        val SIDES = listOf(SIDE_RIGHT, SIDE_LEFT)

        const val DEFAULT_BUBBLE_SHAPE = SHAPE_SQUIRCLE
        const val DEFAULT_BUBBLE_SIZE_DP = 62
        const val MIN_BUBBLE_SIZE_DP = 54
        const val MAX_BUBBLE_SIZE_DP = 72
        const val DEFAULT_BUBBLE_NAME_LAYOUT = NAME_INSIDE
        const val DEFAULT_BUBBLE_BADGE_POS = BADGE_TOP_RIGHT
        const val DEFAULT_BUBBLE_GAP_DP = 12
        const val MIN_BUBBLE_GAP_DP = 8
        const val MAX_BUBBLE_GAP_DP = 18
        const val DEFAULT_BUBBLE_OPACITY = 92
        const val MIN_OPACITY = 75
        const val DEFAULT_BUBBLE_SURFACE = SURFACE_GLASS
        const val DEFAULT_SHOW_BUBBLE_BADGE = true

        const val DEFAULT_DOCK_HANDLE_STYLE = DOCK_STYLE_CAPSULE
        const val DEFAULT_DOCK_HANDLE_HEIGHT_DP = 54
        const val MIN_DOCK_HANDLE_HEIGHT_DP = 40
        const val MAX_DOCK_HANDLE_HEIGHT_DP = 70
        const val DEFAULT_DOCK_HANDLE_WIDTH_DP = 22
        const val MIN_DOCK_HANDLE_WIDTH_DP = 16
        const val MAX_DOCK_HANDLE_WIDTH_DP = 32
        const val DEFAULT_DOCK_ICON_SIZE_DP = 42
        const val MIN_DOCK_ICON_SIZE_DP = 36
        const val MAX_DOCK_ICON_SIZE_DP = 54
        const val DEFAULT_DOCK_OVERLAP_DP = 10
        const val MIN_DOCK_OVERLAP_DP = 4
        const val MAX_DOCK_OVERLAP_DP = 18
        const val DEFAULT_DOCK_OPACITY = 90
        const val MIN_DOCK_OPACITY = 70
        const val DEFAULT_DOCK_COLOR = DOCK_COLOR_GRAY
        const val DEFAULT_DOCK_BADGE = true
        const val DEFAULT_DOCK_BREATHE = true

        const val DEFAULT_DIALOGUE_WIDTH_DP = 246
        const val MIN_DIALOGUE_WIDTH_DP = 200
        const val MAX_DIALOGUE_WIDTH_DP = 280
        const val DEFAULT_FULL_HEIGHT_PERCENT = 68
        const val MIN_FULL_HEIGHT_PERCENT = 45
        const val MAX_FULL_HEIGHT_PERCENT = 80
        const val DEFAULT_FULL_LINES = LINES_3
        const val DEFAULT_SCRIM_CLOSE = true

        const val DEFAULT_AUTO_DOCK_SECONDS = 6
        const val MIN_AUTO_DOCK_SECONDS = 0
        const val MAX_AUTO_DOCK_SECONDS = 15
        const val DEFAULT_DOCK_NEW_BEHAVIOR = NEW_BEHAVIOR_POPUP
        const val DEFAULT_PANEL_AUTO_COLLAPSE_SECONDS = 0
        const val MIN_PANEL_AUTO_COLLAPSE_SECONDS = 5
        const val MAX_PANEL_AUTO_COLLAPSE_SECONDS = 30
        const val DEFAULT_MOTION = true
        const val DEFAULT_HAPTIC = true

        const val DEFAULT_DOCK_SIDE = SIDE_RIGHT
        const val DEFAULT_STACK_Y_PERCENT = 36
        const val MIN_STACK_Y_PERCENT = 12
        const val MAX_STACK_Y_PERCENT = 82
        const val DEFAULT_DOCK_ANCHOR_PERCENT = 40
        const val MIN_DOCK_ANCHOR_PERCENT = 12
        const val MAX_DOCK_ANCHOR_PERCENT = 86

        fun coerceAutoDock(value: Int): Int =
            value.coerceIn(MIN_AUTO_DOCK_SECONDS, MAX_AUTO_DOCK_SECONDS)

        fun coercePanelAutoCollapse(value: Int): Int {
            if (value <= 0) return 0
            return value.coerceIn(MIN_PANEL_AUTO_COLLAPSE_SECONDS, MAX_PANEL_AUTO_COLLAPSE_SECONDS)
        }

        private fun pick(value: String, allowed: List<String>, fallback: String): String =
            if (value in allowed) value else fallback

        fun readFrom(preferences: SharedPreferences): BubbleV4Settings =
            BubbleV4Settings(
                bubbleShape = preferences.getString(KEY_BUBBLE_SHAPE, DEFAULT_BUBBLE_SHAPE) ?: DEFAULT_BUBBLE_SHAPE,
                bubbleSizeDp = preferences.getInt(KEY_BUBBLE_SIZE, DEFAULT_BUBBLE_SIZE_DP),
                bubbleNameLayout = preferences.getString(KEY_BUBBLE_NAME_LAYOUT, DEFAULT_BUBBLE_NAME_LAYOUT) ?: DEFAULT_BUBBLE_NAME_LAYOUT,
                bubbleBadgePos = preferences.getString(KEY_BUBBLE_BADGE_POS, DEFAULT_BUBBLE_BADGE_POS) ?: DEFAULT_BUBBLE_BADGE_POS,
                bubbleGapDp = preferences.getInt(KEY_BUBBLE_GAP, DEFAULT_BUBBLE_GAP_DP),
                bubbleOpacity = preferences.getInt(KEY_BUBBLE_OPACITY, DEFAULT_BUBBLE_OPACITY),
                bubbleSurface = preferences.getString(KEY_BUBBLE_SURFACE, DEFAULT_BUBBLE_SURFACE) ?: DEFAULT_BUBBLE_SURFACE,
                showBubbleBadge = preferences.getBoolean(KEY_SHOW_BUBBLE_BADGE, DEFAULT_SHOW_BUBBLE_BADGE),
                dockHandleStyle = preferences.getString(KEY_DOCK_HANDLE_STYLE, DEFAULT_DOCK_HANDLE_STYLE) ?: DEFAULT_DOCK_HANDLE_STYLE,
                dockHandleHeightDp = preferences.getInt(KEY_DOCK_HANDLE_HEIGHT, DEFAULT_DOCK_HANDLE_HEIGHT_DP),
                dockHandleWidthDp = preferences.getInt(KEY_DOCK_HANDLE_WIDTH, DEFAULT_DOCK_HANDLE_WIDTH_DP),
                dockIconSizeDp = preferences.getInt(KEY_DOCK_ICON_SIZE, DEFAULT_DOCK_ICON_SIZE_DP),
                dockOverlapDp = preferences.getInt(KEY_DOCK_OVERLAP, DEFAULT_DOCK_OVERLAP_DP),
                dockOpacity = preferences.getInt(KEY_DOCK_OPACITY, DEFAULT_DOCK_OPACITY),
                dockColor = preferences.getString(KEY_DOCK_COLOR, DEFAULT_DOCK_COLOR) ?: DEFAULT_DOCK_COLOR,
                dockBadge = preferences.getBoolean(KEY_DOCK_BADGE, DEFAULT_DOCK_BADGE),
                dockBreathe = preferences.getBoolean(KEY_DOCK_BREATHE, DEFAULT_DOCK_BREATHE),
                dialogueWidthDp = preferences.getInt(KEY_DIALOGUE_WIDTH, DEFAULT_DIALOGUE_WIDTH_DP),
                fullHeightPercent = preferences.getInt(KEY_FULL_HEIGHT, DEFAULT_FULL_HEIGHT_PERCENT),
                fullLines = preferences.getString(KEY_FULL_LINES, DEFAULT_FULL_LINES) ?: DEFAULT_FULL_LINES,
                scrimClose = preferences.getBoolean(KEY_SCRIM_CLOSE, DEFAULT_SCRIM_CLOSE),
                autoDockSeconds = preferences.getInt(KEY_AUTO_DOCK_SECONDS, DEFAULT_AUTO_DOCK_SECONDS),
                dockNewBehavior = preferences.getString(KEY_DOCK_NEW_BEHAVIOR, DEFAULT_DOCK_NEW_BEHAVIOR) ?: DEFAULT_DOCK_NEW_BEHAVIOR,
                panelAutoCollapseSeconds = preferences.getInt(KEY_PANEL_AUTO_COLLAPSE, DEFAULT_PANEL_AUTO_COLLAPSE_SECONDS),
                motion = preferences.getBoolean(KEY_MOTION, DEFAULT_MOTION),
                haptic = preferences.getBoolean(KEY_HAPTIC, DEFAULT_HAPTIC),
                dockSide = preferences.getString(KEY_DOCK_SIDE, DEFAULT_DOCK_SIDE) ?: DEFAULT_DOCK_SIDE,
                stackYPercent = preferences.getInt(KEY_STACK_Y, DEFAULT_STACK_Y_PERCENT),
                dockAnchorPercent = preferences.getInt(KEY_DOCK_ANCHOR, DEFAULT_DOCK_ANCHOR_PERCENT),
            ).normalized()
    }
}

/** 设置页写口的键（BubbleSettingChange.key）：统一走 [applyBubbleSetting]，不散写 copy。 */
internal enum class BubbleSettingKey {
    ENABLED,
    SHAPE,
    SIZE,
    NAME_LAYOUT,
    BADGE_POS,
    GAP,
    OPACITY,
    SURFACE,
    SHOW_BADGE,
    DOCK_STYLE,
    DOCK_HEIGHT,
    DOCK_WIDTH,
    DOCK_ICON_SIZE,
    DOCK_OVERLAP,
    DOCK_OPACITY,
    DOCK_COLOR,
    DOCK_BADGE,
    DOCK_BREATHE,
    DIALOGUE_WIDTH,
    FULL_HEIGHT,
    FULL_LINES,
    SCRIM_CLOSE,
    AUTO_DOCK,
    DOCK_NEW_BEHAVIOR,
    PANEL_AUTO_COLLAPSE,
    MOTION,
    HAPTIC,
    DOCK_SIDE,
}

internal data class BubbleSettingChange(
    val key: BubbleSettingKey,
    val text: String = "",
    val number: Int = 0,
    val flag: Boolean = false,
)

/** 返回应用了单条设置变更的新快照；只改对应字段，其余保持原样。 */
internal fun applyBubbleSetting(
    snapshot: ModuleSettingsSnapshot,
    change: BubbleSettingChange,
): ModuleSettingsSnapshot {
    if (change.key == BubbleSettingKey.ENABLED) {
        return snapshot.copy(bubbleEnabled = change.flag)
    }
    val current = snapshot.bubbleV4
    val next =
        when (change.key) {
            BubbleSettingKey.SHAPE -> current.copy(bubbleShape = change.text)
            BubbleSettingKey.SIZE -> current.copy(bubbleSizeDp = change.number)
            BubbleSettingKey.NAME_LAYOUT -> current.copy(bubbleNameLayout = change.text)
            BubbleSettingKey.BADGE_POS -> current.copy(bubbleBadgePos = change.text)
            BubbleSettingKey.GAP -> current.copy(bubbleGapDp = change.number)
            BubbleSettingKey.OPACITY -> current.copy(bubbleOpacity = change.number)
            BubbleSettingKey.SURFACE -> current.copy(bubbleSurface = change.text)
            BubbleSettingKey.SHOW_BADGE -> current.copy(showBubbleBadge = change.flag)
            BubbleSettingKey.DOCK_STYLE -> current.copy(dockHandleStyle = change.text)
            BubbleSettingKey.DOCK_HEIGHT -> current.copy(dockHandleHeightDp = change.number)
            BubbleSettingKey.DOCK_WIDTH -> current.copy(dockHandleWidthDp = change.number)
            BubbleSettingKey.DOCK_ICON_SIZE -> current.copy(dockIconSizeDp = change.number)
            BubbleSettingKey.DOCK_OVERLAP -> current.copy(dockOverlapDp = change.number)
            BubbleSettingKey.DOCK_OPACITY -> current.copy(dockOpacity = change.number)
            BubbleSettingKey.DOCK_COLOR -> current.copy(dockColor = change.text)
            BubbleSettingKey.DOCK_BADGE -> current.copy(dockBadge = change.flag)
            BubbleSettingKey.DOCK_BREATHE -> current.copy(dockBreathe = change.flag)
            BubbleSettingKey.DIALOGUE_WIDTH -> current.copy(dialogueWidthDp = change.number)
            BubbleSettingKey.FULL_HEIGHT -> current.copy(fullHeightPercent = change.number)
            BubbleSettingKey.FULL_LINES -> current.copy(fullLines = change.text)
            BubbleSettingKey.SCRIM_CLOSE -> current.copy(scrimClose = change.flag)
            BubbleSettingKey.AUTO_DOCK -> current.copy(autoDockSeconds = change.number)
            BubbleSettingKey.DOCK_NEW_BEHAVIOR -> current.copy(dockNewBehavior = change.text)
            BubbleSettingKey.PANEL_AUTO_COLLAPSE -> current.copy(panelAutoCollapseSeconds = change.number)
            BubbleSettingKey.MOTION -> current.copy(motion = change.flag)
            BubbleSettingKey.HAPTIC -> current.copy(haptic = change.flag)
            BubbleSettingKey.DOCK_SIDE -> current.copy(dockSide = change.text)
            BubbleSettingKey.ENABLED -> current
        }
    return snapshot.copy(bubbleV4 = next.normalized())
}