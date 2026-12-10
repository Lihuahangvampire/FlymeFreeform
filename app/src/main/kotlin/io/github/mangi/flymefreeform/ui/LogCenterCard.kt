package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.diagnostics.DiagnosticsLog
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup

/**
 * @author bomo 通用页：日志中心入口。
 *
 * 行尾直接 stat 两个文件取大小 —— 两次 `length()` 而已，不值得为它做缓存或监听；
 * 从日志页清空或导出后返回，数字天然就是新的。
 */
@Composable
internal fun LogCenterCard(onNavigateToLogCenter: () -> Unit) {
    val sizeKb = DiagnosticsLog.totalBytes() / 1024
    CouiCardGroup(title = stringResource(R.string.category_log_center_title)) {
        item {
            CouiArrow(
                icon = Icons.Rounded.Terminal,
                title = stringResource(R.string.log_center_row_title),
                summary = stringResource(R.string.log_center_row_summary),
                valueText = stringResource(R.string.log_center_row_value, sizeKb),
                onClick = onNavigateToLogCenter,
                enabled = true,
            )
        }
    }
}
