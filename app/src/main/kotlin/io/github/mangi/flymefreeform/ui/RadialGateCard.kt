package io.github.mangi.flymefreeform.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiHelpMark
import io.github.suqi8.coui.kmp.preference.SwitchPreference

/*
 * @author bomo 呼出菜单页的「总闸卡」：
 *
 * 1. 第一行是扇形大类总闸（关掉即撤钩），第二行是「固定预览」——
 *    按用户 2026-12-11 的口径，固定预览就属于「呼出菜单」这一页的显示设置，放在这里。
 * 2. 两张开关都直通 onCategoryEnabledChange / onPreviewPinnedChange，
 *    不在这里缓存状态（状态源始终是 ModuleSettingsSnapshot）。
 */

@Composable
internal fun RadialGateCard(
    categoryEnabled: Boolean,
    canChangeSettings: Boolean,
    previewPinned: Boolean,
    onCategoryEnabledChange: (Boolean) -> Unit,
    onPreviewPinnedChange: (Boolean) -> Unit,
) {
    CouiCardGroup {
        item {
            SwitchPreference(
                checked = categoryEnabled,
                onCheckedChange = onCategoryEnabledChange,
                title = stringResource(R.string.category_radial_title),
                summary = null,
                enabled = canChangeSettings,
                endActions = {
                    CouiHelpMark(stringResource(R.string.category_radial_summary))
                },
            )
        }
        item {
            SwitchPreference(
                checked = previewPinned,
                onCheckedChange = onPreviewPinnedChange,
                title = stringResource(R.string.module_io_more_preview_pinned_title),
                summary = null,
                enabled = canChangeSettings && categoryEnabled,
                endActions = {
                    CouiHelpMark(stringResource(R.string.module_io_more_preview_pinned_summary))
                },
            )
        }
    }
}
