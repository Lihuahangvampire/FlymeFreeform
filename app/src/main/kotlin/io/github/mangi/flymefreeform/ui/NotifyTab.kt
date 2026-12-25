package io.github.mangi.flymefreeform.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.SuggestionKind
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiNoteCard
import io.github.mangi.flymefreeform.ui.coui.CouiSwitchRow

/**
 * @author bomo 通知域（底栏第三页）的卡片序列。
 *
 * 从 `ControlScreen` 里抽出来：那个文件是五个域的合集，已经顶到行数门禁的基线上，
 * 每加一个通知功能都要它涨几行。这里只管「通知页有哪些卡片、按什么顺序」，
 * 具体卡片仍然各自在 `SettingsCards` / `NotifBoxScreen` 里。
 *
 * [state] 用来画大类总闸（它永远可点），[cardState] 是总闸关闭后置灰过的副本。
 */
internal fun LazyListScope.notifyTab(
    state: FrameworkConnectionState,
    cardState: FrameworkConnectionState,
    onCategoryEnabledChange: (ModuleCategory, Boolean) -> Unit,
    onStatusScrollEnabledChange: (Boolean) -> Unit,
    onStatusScrollRoundsChange: (Int) -> Unit,
    onStatusScrollSpeedChange: (Int) -> Unit,
    onStatusScrollPositionChange: (Int) -> Unit,
    onStatusScrollFontDpChange: (Int) -> Unit,
    onHeadsUpSilencedChange: (Boolean) -> Unit,
    onHeadsUpOnlyListedChange: (Boolean) -> Unit,
    onNavigateToHeadsUpApps: () -> Unit,
    onNavigateToNotifBox: () -> Unit,
    onBubbleEnabledChange: (Boolean) -> Unit,
    onBubbleTimeoutSecondsChange: (Int) -> Unit,
    onBubbleTimeoutActionChange: (Int) -> Unit,
    onBubblePreviewEnabledChange: (Boolean) -> Unit,
    onBubbleMaxExpandedChange: (Int) -> Unit,
    onNavigateToBubbleApps: () -> Unit,
    onNavigateToContactBarApps: () -> Unit,
    onContactBarEnabledChange: (Boolean) -> Unit,
    onContactBarShapeChange: (String) -> Unit,
    onContactBarCornerDpChange: (Int) -> Unit,
    onContactBarOpenInWindowChange: (Boolean) -> Unit,
    onContactBarKeepAfterOpenChange: (Boolean) -> Unit,
    onContactBarAutoHideSecondsChange: (Int) -> Unit,
    onSuggestionEnabledChange: (Boolean) -> Unit,
    onSuggestionChildChange: (SuggestionKind, Boolean) -> Unit,
) {
    item(key = "notify_gate") {
        CouiSwitchRow(
            title = stringResource(R.string.category_notify_title),
            summary = stringResource(R.string.category_notify_summary),
            checked = state.settings.categoryNotifyEnabled,
            enabled = state.canChangeSettings,
            onCheckedChange = { onCategoryEnabledChange(ModuleCategory.Notify, it) },
        )
    }
    // 总闸关掉时整页只留总闸（子卡改不了实际行为，留着只会被误当成「已开启」）。
    if (!state.settings.categoryNotifyEnabled) {
        item(key = "notify_off_note") {
            CouiNoteCard(
                title = stringResource(R.string.category_off_note_title),
                summary = stringResource(R.string.category_off_note_summary),
            )
        }
        return
    }
    item(key = "notify_ticker") {
        StatusTickerCard(
            state = cardState,
            onStatusScrollEnabledChange = onStatusScrollEnabledChange,
            onStatusScrollRoundsChange = onStatusScrollRoundsChange,
            onStatusScrollSpeedChange = onStatusScrollSpeedChange,
            onStatusScrollPositionChange = onStatusScrollPositionChange,
            onStatusScrollFontDpChange = onStatusScrollFontDpChange,
        )
    }
    item(key = "notify_headsup") {
        HeadsUpSilenceCard(
            state = cardState,
            onHeadsUpSilencedChange = onHeadsUpSilencedChange,
            onHeadsUpOnlyListedChange = onHeadsUpOnlyListedChange,
            onNavigateToHeadsUpApps = onNavigateToHeadsUpApps,
        )
    }
    item(key = "notify_box") {
        NotifBoxCard(onNavigateToNotifBox = onNavigateToNotifBox)
    }
    item(key = "notify_bubble") {
        BubbleCard(
            state = cardState,
            onBubbleEnabledChange = onBubbleEnabledChange,
            onBubbleTimeoutSecondsChange = onBubbleTimeoutSecondsChange,
            onBubbleTimeoutActionChange = onBubbleTimeoutActionChange,
            onBubblePreviewEnabledChange = onBubblePreviewEnabledChange,
            onBubbleMaxExpandedChange = onBubbleMaxExpandedChange,
            onNavigateToBubbleApps = onNavigateToBubbleApps,
        )
    }
    item(key = "notify_contact_bar") {
        ContactBarCard(
            state = cardState,
            onNavigateToContactBarApps = onNavigateToContactBarApps,
            onContactBarEnabledChange = onContactBarEnabledChange,
            onContactBarShapeChange = onContactBarShapeChange,
            onContactBarCornerDpChange = onContactBarCornerDpChange,
            onContactBarOpenInWindowChange = onContactBarOpenInWindowChange,
            onContactBarKeepAfterOpenChange = onContactBarKeepAfterOpenChange,
            onContactBarAutoHideSecondsChange = onContactBarAutoHideSecondsChange,
        )
    }
    item(key = "notify_suggestion") {
        SuggestionCard(
            state = cardState,
            onSuggestionEnabledChange = onSuggestionEnabledChange,
            onSuggestionChildChange = onSuggestionChildChange,
        )
    }
    }
