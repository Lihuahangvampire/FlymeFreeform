/*
 * FlymeFreeform — 系统页的三张卡（系统外观 / 多任务 / 内容拖拽）。
 *
 * 从 `SettingsCards.kt` 拆出来：那个文件已经进了行数基线，规则是「基线内只许变小」，
 * 所以系统域后续新增的卡片都落在这里，不再往 `SettingsCards.kt` 里加。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.PayActions
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiNoteCard
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import kotlinx.coroutines.delay

/**
 * @author bomo 系统外观（P3-A2）：横条沉浸。
 *
 * 与系统自带的「隐藏手势指示条」不是一回事 —— 那个连 inset 一起撤，应用会重新布局下沉；
 * 这里只让横条空闲时不绘制，碰到底部才出现，布局从头到尾不动。
 */
@Composable
internal fun SystemChromeCard(
    state: FrameworkConnectionState,
    onNavHandleImmersiveChange: (Boolean) -> Unit,
) {
    CouiCardGroup(title = stringResource(R.string.category_system_chrome_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.nav_handle_immersive_title),
                summary = stringResource(R.string.nav_handle_immersive_summary),
                checked = state.settings.navHandleImmersive,
                onCheckedChange = onNavHandleImmersiveChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 系统域：多任务与桌面。
 *
 * 目前只有「重启后清空最近任务」一项；后续的多任务隐藏（小窗/迷你窗粒度）也会落在这张卡里，
 * 所以卡名用的是「多任务」，不是「重启清空」。
 */
@Composable
internal fun SystemRecentsCard(
    state: FrameworkConnectionState,
    onRecentsClearOnBootChange: (Boolean) -> Unit,
    onRecentsHideMiniChange: (Boolean) -> Unit,
) {
    CouiCardGroup(title = stringResource(R.string.category_system_recents_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.recents_clear_boot_title),
                summary = stringResource(R.string.recents_clear_boot_summary),
                checked = state.settings.recentsClearOnBoot,
                onCheckedChange = onRecentsClearOnBootChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.recents_hide_mini_title),
                summary = stringResource(R.string.recents_hide_mini_summary),
                checked = state.settings.recentsHideMini,
                onCheckedChange = onRecentsHideMiniChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 系统域：侧滑扩展（边缘内滑后不松手，继续上滑/下拉）。
 *
 * 三行同卡、顺序即用法：先开总闸，再选「滑上去做什么」，最后调触发距离。
 * 关闸时后两行置灰而不是隐藏 —— 让人看得见「还有什么」，也避免列表跳动。
 */
@Composable
internal fun SystemSideSwipeCard(
    state: FrameworkConnectionState,
    onSideSwipeEnabledChange: (Boolean) -> Unit,
    onSideSwipeModeChange: (Int) -> Unit,
    onSideSwipeDistanceChange: (Int) -> Unit,
) {
    val enabled = state.settings.sideSwipeEnabled && state.canChangeSettings
    CouiCardGroup(title = stringResource(R.string.category_system_side_swipe_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Swipe,
                title = stringResource(R.string.side_swipe_title),
                summary = stringResource(R.string.side_swipe_summary),
                checked = state.settings.sideSwipeEnabled,
                onCheckedChange = onSideSwipeEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.side_swipe_mode_title),
                summary = stringResource(R.string.side_swipe_mode_summary),
                entries =
                    listOf(
                        stringResource(R.string.side_swipe_mode_form),
                        stringResource(R.string.side_swipe_mode_panel),
                    ),
                selectedIndex = state.settings.sideSwipeMode,
                enabled = enabled,
                onSelectedIndexChange = onSideSwipeModeChange,
                // 选项全文很长（「上一个：全屏的变回小窗…」），行尾只放短标签，全文在选项卡里看。
                valueText =
                    if (state.settings.sideSwipeMode == 1) {
                        stringResource(R.string.side_swipe_mode_panel_short)
                    } else {
                        stringResource(R.string.side_swipe_mode_form_short)
                    },
            )
        }
        item {
            RemoteDpSliderPreference(
                icon = Icons.Rounded.Straighten,
                confirmedValue = state.settings.sideSwipeDistanceDp,
                isUpdating = state.isUpdating,
                enabled = enabled,
                title = stringResource(R.string.side_swipe_distance_title),
                summary = stringResource(R.string.side_swipe_distance_summary),
                onPreviewChange = {},
                onCommit = onSideSwipeDistanceChange,
                coerce = ModulePreferences::coerceSideSwipeDistanceDp,
                minDp = ModulePreferences.MIN_SIDE_SWIPE_DISTANCE_DP,
                maxDp = ModulePreferences.MAX_SIDE_SWIPE_DISTANCE_DP,
            )
        }
    }
}

/**
 * @author bomo 系统域：游戏模式下额外静默。
 *
 * 它和「暂停角区呼出」是同一场景的两件事：那条管呼出，这张卡管「别弹东西」。
 * 子项在总闸关掉时置灰但不隐藏 —— 让人看得见游戏里还能静默什么。
 */
@Composable
internal fun SystemGameSilenceCard(
    state: FrameworkConnectionState,
    onGameSilenceExtrasChange: (Boolean) -> Unit,
    onGameSilenceBubbleChange: (Boolean) -> Unit,
    onGameSilenceSuggestionChange: (Boolean) -> Unit,
    onGameSilenceAicyChange: (Boolean) -> Unit,
) {
    val enabled = state.settings.gameSilenceExtras && state.canChangeSettings
    CouiCardGroup(title = stringResource(R.string.category_system_game_silence_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.SportsEsports,
                title = stringResource(R.string.game_silence_title),
                summary = stringResource(R.string.game_silence_summary),
                checked = state.settings.gameSilenceExtras,
                onCheckedChange = onGameSilenceExtrasChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.BubbleChart,
                title = stringResource(R.string.game_silence_bubble_title),
                summary = stringResource(R.string.game_silence_bubble_summary),
                checked = state.settings.gameSilenceBubble,
                onCheckedChange = onGameSilenceBubbleChange,
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Lightbulb,
                title = stringResource(R.string.game_silence_suggestion_title),
                summary = stringResource(R.string.game_silence_suggestion_summary),
                checked = state.settings.gameSilenceSuggestion,
                onCheckedChange = onGameSilenceSuggestionChange,
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.game_silence_aicy_title),
                summary = stringResource(R.string.game_silence_aicy_summary),
                checked = state.settings.gameSilenceAicy,
                onCheckedChange = onGameSilenceAicyChange,
                enabled = enabled,
            )
        }
    }
}

/**
 * @author bomo 系统域：锁屏（P4）。
 *
 * 目前只有「数字键盘滑动输入」一项：锁屏密码盘按下即输入、滑过就接着输入。
 * 后续锁屏相关的其它能力也落在这张卡里，所以卡名用「锁屏」而不是功能名。
 */
@Composable
internal fun SystemKeyguardCard(
    state: FrameworkConnectionState,
    onKeyguardSlideChange: (Boolean) -> Unit,
) {
    CouiCardGroup(title = stringResource(R.string.category_system_keyguard_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Pin,
                title = stringResource(R.string.keyguard_slide_title),
                summary = stringResource(R.string.keyguard_slide_summary),
                checked = state.settings.keyguardSlide,
                onCheckedChange = onKeyguardSlideChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 系统域：软重启（P4，只重启 zygote/system_server，不重启内核）。
 *
 * 为什么放在设置页而不是电源菜单：ColorOS 17 的电源菜单是自绘的，`services.jar` 里根本没有
 * `GlobalActions`，注入点得先反解；而「重启 zygote」这个动作本身与入口无关，先把动作打通、
 * 入口放在能看见的地方，比在电源菜单上盲挂一个项可靠。
 *
 * 二次确认用「点一次变成再点一次」而不是弹窗：一行内完成，5 秒没点第二下自动退回。
 */
@Composable
internal fun SystemSoftRebootCard(
    state: FrameworkConnectionState,
    onSoftRebootEnabledChange: (Boolean) -> Unit,
    onSoftRebootRequest: () -> Unit,
) {
    val enabled = state.settings.softRebootEnabled && state.canChangeSettings
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (!armed) return@LaunchedEffect
        delay(CONFIRM_WINDOW_MS)
        armed = false
    }
    CouiCardGroup(title = stringResource(R.string.category_system_soft_reboot_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.RestartAlt,
                title = stringResource(R.string.soft_reboot_title),
                summary = stringResource(R.string.soft_reboot_summary),
                checked = state.settings.softRebootEnabled,
                onCheckedChange = onSoftRebootEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.PowerSettingsNew,
                title =
                    if (armed) {
                        stringResource(R.string.soft_reboot_confirm_title)
                    } else {
                        stringResource(R.string.soft_reboot_action_title)
                    },
                summary =
                    if (armed) {
                        stringResource(R.string.soft_reboot_confirm_summary)
                    } else {
                        stringResource(R.string.soft_reboot_action_summary)
                    },
                onClick = {
                    if (armed) {
                        armed = false
                        onSoftRebootRequest()
                    } else {
                        armed = true
                    }
                },
                enabled = enabled,
            )
        }
        item {
            CouiNoteCard(
                title = stringResource(R.string.soft_reboot_note_title),
                summary = stringResource(R.string.soft_reboot_note_summary),
            )
        }
    }
}

private const val CONFIRM_WINDOW_MS = 5_000L

/**
 * @author bomo 系统域：聚合支付（P4，移植 Oupao 的 2×2 支付面板）。
 *
 * 开关只管「面板顶栏要不要多这个入口」，四个动作决定二级页里有几格。
 * 四格都关掉时二级页是空的，所以最下面补一条说明 —— 否则用户会以为是开关坏了。
 */
@Composable
internal fun SystemPayCard(
    state: FrameworkConnectionState,
    onPayEnabledChange: (Boolean) -> Unit,
    onPayActionChange: (String, Boolean) -> Unit,
) {
    val enabled = state.settings.payEnabled && state.canChangeSettings
    CouiCardGroup(title = stringResource(R.string.category_system_pay_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.AccountBalanceWallet,
                title = stringResource(R.string.pay_title),
                summary = stringResource(R.string.pay_summary),
                checked = state.settings.payEnabled,
                onCheckedChange = onPayEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.QrCode2,
                title = stringResource(R.string.pay_wechat_paycode),
                summary = stringResource(R.string.pay_wechat_paycode_summary),
                checked = state.settings.payWechatPaycode,
                onCheckedChange = { onPayActionChange(PayActions.WECHAT_PAYCODE, it) },
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.QrCodeScanner,
                title = stringResource(R.string.pay_wechat_scan),
                summary = stringResource(R.string.pay_wechat_scan_summary),
                checked = state.settings.payWechatScan,
                onCheckedChange = { onPayActionChange(PayActions.WECHAT_SCAN, it) },
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.AccountBalance,
                title = stringResource(R.string.pay_alipay_paycode),
                summary = stringResource(R.string.pay_alipay_paycode_summary),
                checked = state.settings.payAlipayPaycode,
                onCheckedChange = { onPayActionChange(PayActions.ALIPAY_PAYCODE, it) },
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.DocumentScanner,
                title = stringResource(R.string.pay_alipay_scan),
                summary = stringResource(R.string.pay_alipay_scan_summary),
                checked = state.settings.payAlipayScan,
                onCheckedChange = { onPayActionChange(PayActions.ALIPAY_SCAN, it) },
                enabled = enabled,
            )
        }
    }
    CouiNoteCard(
        title = stringResource(R.string.pay_title),
        summary = stringResource(R.string.pay_note),
    )
}

/**
 * @author bomo 系统域：内容拖拽（长按文本/图片拖出 → 拖到侧边或另一个应用）。
 *
 * 开关与名单分开两行：名单为空时开关本身不生效（`dragUnlockActive`），
 * 所以先点开关不会有任何效果 —— 这一点写在 summary 里，避免用户以为坏了。
 */
@Composable
internal fun SystemDragCard(
    state: FrameworkConnectionState,
    onDragUnlockEnabledChange: (Boolean) -> Unit,
    onNavigateToDragUnlockApps: () -> Unit,
) {
    CouiCardGroup(title = stringResource(R.string.category_system_drag_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.OpenWith,
                title = stringResource(R.string.drag_unlock_title),
                summary = stringResource(R.string.drag_unlock_summary),
                checked = state.settings.dragUnlockEnabled,
                onCheckedChange = onDragUnlockEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.drag_unlock_apps_row),
                summary = stringResource(R.string.drag_unlock_apps_row_summary),
                valueText =
                    if (state.settings.dragUnlockPackages.isEmpty()) {
                        stringResource(R.string.drag_unlock_apps_empty)
                    } else {
                        stringResource(
                            R.string.drag_unlock_apps_value,
                            state.settings.dragUnlockPackages.size,
                        )
                    },
                onClick = onNavigateToDragUnlockApps,
                enabled = state.canChangeSettings,
            )
        }
    }
}
