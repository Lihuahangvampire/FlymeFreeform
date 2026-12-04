package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flymefreeform.R
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo 设置页的「? 」说明图标。
 *
 * 行下方的说明文字（summary）在十几张卡片里叠起来，列表被撑得很高、真正的开关反而不好找；
 * 统一改成行尾一个描边圆圈 `?`。
 *
 * 点开不弹卡片，也不开 Popup 窗口（在 COUI 行尾槽位里拿不到正确锚点），而是把位置交给
 * 页面根部的 [CouiOverlayHost]，画一枚灰底小气泡：圆角深灰底 + 一段说明 + 顶上一个尖角指向 `?`，
 * 点屏幕任意处即收，和系统设置里那种说明一模一样。
 */
@Composable
internal fun CouiHelpMark(text: String, modifier: Modifier = Modifier) {
    val overlay = LocalCouiOverlay.current
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val description = stringResource(R.string.settings_help_mark)
    Box(
        modifier =
            modifier
                .padding(start = 8.dp)
                .size(28.dp)
                .onGloballyPositioned { anchor = it.boundsInRoot() }
                .clip(CircleShape)
                .clickable { overlay?.showHelp(text, anchor) }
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
}
