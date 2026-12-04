package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.mangi.flymefreeform.R
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo 设置页的「? 」说明图标。
 *
 * 行下方的说明文字（summary）在十几张卡片里叠起来，列表被撑得很高、真正的开关反而不好找；
 * 统一改成标题右侧/行尾一个描边圆圈 `?`，点开是一张 COUI 卡片，看完即走。
 *
 * 描边圆 + 小号问号是照着 ColorOS 设置页的说明入口画的：不用 Material 的 HelpOutline
 * （实心圆，和 COUI 的线性图标不搭）。
 */
@Composable
internal fun CouiHelpMark(text: String, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    val description = stringResource(R.string.settings_help_mark)
    Box(
        modifier =
            modifier
                .padding(start = 8.dp)
                .size(28.dp)
                .clip(CircleShape)
                .clickable { visible = true }
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(18.dp)
                    .background(COUITheme.colorScheme.labelTertiary.copy(alpha = 0.06f), CircleShape)
                    .border(1.dp, COUITheme.colorScheme.labelTertiary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "?",
                style = COUITheme.textStyles.bodyS.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = COUITheme.colorScheme.labelTertiary,
            )
        }
    }
    if (visible) {
        CouiHelpDialog(text = text, onDismiss = { visible = false })
    }
}

/** 说明卡：和 `PinnedAppsScreen` 的冲突弹窗同一套壳（COUI Card + 右下文字按钮）。 */
@Composable
private fun CouiHelpDialog(text: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text(
                    text = text,
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelPrimary,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        text = stringResource(R.string.action_got_it),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
