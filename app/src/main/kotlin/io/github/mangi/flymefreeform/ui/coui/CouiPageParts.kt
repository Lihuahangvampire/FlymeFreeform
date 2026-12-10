package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo COUI 17 重写：页面级零件（单行卡、说明卡）。
 *
 * 卡片一律自带 16dp 页边 + 16dp 卡间距（见 [CouiCardGroup]），页面只负责「摆哪些卡」。
 */

/**
 * 单行开关卡：功能总闸、单项开关都用它。
 *
 * [summaryPinned] 给「状态」用（如模块运行中/等待连接）：这不是说明，照旧显示在标题下；
 * 其余说明收进行尾 `?`（见 [CouiHelpMark]）。
 */
@Composable
internal fun CouiSwitchRow(
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    summaryPinned: Boolean = false,
) {
    CouiCardGroup {
        item {
            SwitchPreference(
                checked = checked,
                onCheckedChange = onCheckedChange,
                title = title,
                summary = if (summaryPinned) summary else null,
                enabled = enabled,
                endActions = { if (!summaryPinned) summary?.let { CouiHelpMark(it) } },
            )
        }
    }
}

/** 纯说明卡：一段标题 + 一段正文，不承载设置（大类关掉后的「以下设置不生效」提示）。 */
@Composable
internal fun CouiNoteCard(
    title: String,
    summary: String,
) {
    CouiCardGroup {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(
                    text = title,
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelPrimary,
                )
                Text(
                    text = summary,
                    modifier = Modifier.padding(top = 4.dp),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        }
    }
}
