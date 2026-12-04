package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo P2 UI 重构：ColorOS（COUI 2.1.0）风格的通用页面零件。
 *
 * 只有四个零件，页面只依赖它们，不直接摸 COUI 的 `Card` / `CardListGroup`：
 * - [CouiSection]：分类小标题 + 一张卡（卡里是若干行）；
 * - [CouiSwitchRow]：单行开关卡（也用于「总闸」）；
 * - [CouiNoteCard]：纯说明卡（占位、迁移提示、危险项解释）；
 * - [CouiScreenMargin] / [CouiCardSpacing]：页面外边距与卡片间距统一口径。
 *
 * 这样后面逐页搬迁时，改的是"填哪些行"，不是"怎么摆"，风格不会一页一个样。
 */

/** 页面左右外边距（COUI 卡片在 16dp 页边距下最接近原生设置页）。 */
internal val CouiScreenMargin = 16.dp

/** 相邻卡片之间的间距（COUI 卡片列表的 12dp）。 */
internal val CouiCardSpacing = 12.dp

/**
 * 一张带分类小标题的卡片。
 *
 * [title] 为空时不画小标题，用于页面第一张卡（它自己就是标题）。
 */
@Composable
internal fun CouiSection(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null) {
            PreferenceCategory(title = title)
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * 单行开关分行卡：功能总闸、单项开关都用它。
 *
 * [enabled] 为 false 时整行置灰（COUI 会画 disabled 色调），不隐藏——
 * 用户要能看到"开关还在，只是现在不能动"，而不是以为功能被删了。
 *
 * [summary] 是这一项的说明，改成行尾 `?` 点开才显示（见 [CouiHelpMark]），列表不再被长文案撑高。
 * [summaryPinned] 给「状态」用（如模块运行中/等待连接）：这不是说明，照旧显示在标题下。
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
    Card(modifier = Modifier.fillMaxWidth()) {
        CardListGroup {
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
}

/**
 * 纯说明卡：一段标题 + 一段正文，不承载设置。
 *
 * 用于两个场景：一页还在迁移中（[title] 说明排期），
 * 或者某个大类被关掉后的"以下设置不生效"提示。
 */
@Composable
internal fun CouiNoteCard(
    title: String,
    summary: String,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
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
