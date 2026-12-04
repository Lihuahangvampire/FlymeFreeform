package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.mangi.flymefreeform.R
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme

/** 选项列表最多占这么高，超出的滚动（13 档「最多小窗数」不能把弹窗顶穿）。 */
private val ChoiceListMaxHeight = 380.dp

/**
 * @author bomo 单选项卡片：一列选项，选中项打勾，点一下即提交并关闭。
 *
 * 给 `CouiSpinner` 用（行尾槽位让给了「当前值 + ?」）。壳子沿用设置页里已有的弹窗做法：
 * COUI `Card` + 右下角文字按钮，和「覆盖 / 取消」那个弹窗是同一套视觉。
 */
@Composable
internal fun CouiChoiceDialog(
    title: String,
    entries: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 16.dp)) {
                Text(
                    text = title,
                    modifier = Modifier.padding(horizontal = 20.dp),
                    style = COUITheme.textStyles.headlineXS,
                    color = COUITheme.colorScheme.labelPrimary,
                )
                Column(
                    modifier =
                        Modifier
                            .padding(top = 8.dp)
                            .heightIn(max = ChoiceListMaxHeight)
                            .verticalScroll(rememberScrollState()),
                ) {
                    entries.forEachIndexed { index, entry ->
                        CouiChoiceRow(
                            text = entry,
                            selected = index == selectedIndex,
                            enabled = enabled,
                            onClick = { onSelect(index) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

/** 单行选项：标题 + 选中勾；行高按 COUI 偏好行的 48dp，密但不挤。 */
@Composable
private fun CouiChoiceRow(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = COUITheme.textStyles.bodyM,
            color =
                if (enabled) COUITheme.colorScheme.labelPrimary
                else COUITheme.colorScheme.labelTertiary,
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = COUITheme.colorScheme.primary,
            )
        }
    }
}
