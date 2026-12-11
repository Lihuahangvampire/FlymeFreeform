package io.github.mangi.flymefreeform.window

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.Text

/*
 * 「更多」面板的搜索键盘：从 MorePanelUi.kt 拆出，逻辑一行未改。
 */

/** @author bomo 自绘搜索键盘：system_server 窗口无法连接输入法，用模块自绘字母键盘输入。 */
@Composable
internal fun CornerRadialOverlayView.PanelKeyboard(
    query: String,
    onKey: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
    labelColor: Color,
    primaryColor: Color,
    panelColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(panelColor.copy(alpha = 0.96f))
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (query.isEmpty()) "拼音首字母" else query,
                color = labelColor.copy(alpha = 0.7f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "清空",
                color = primaryColor,
                fontSize = 11.sp,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onClear() }
                        .padding(horizontal = 5.dp, vertical = 3.dp),
            )
            Text(
                text = "完成",
                color = primaryColor,
                fontSize = 11.sp,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onDone() }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        listOf("ABCDEF", "GHIJKL", "MNOPQR", "STUVWX").forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                row.forEach { ch ->
                    PanelKeyboardKey(
                        text = ch.toString(),
                        labelColor = labelColor,
                        primaryColor = primaryColor,
                        modifier = Modifier.weight(1f),
                        onClick = { onKey(ch) },
                    )
                }
            }
        }
        // 最后一行：Y / Z 各一列，删除占剩余四列（宽删除键，避免一排四个重复删除）。
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            PanelKeyboardKey(
                text = "Y",
                labelColor = labelColor,
                primaryColor = primaryColor,
                modifier = Modifier.weight(1f),
                onClick = { onKey('Y') },
            )
            PanelKeyboardKey(
                text = "Z",
                labelColor = labelColor,
                primaryColor = primaryColor,
                modifier = Modifier.weight(1f),
                onClick = { onKey('Z') },
            )
            PanelKeyboardKey(
                text = "删除",
                labelColor = labelColor,
                primaryColor = primaryColor,
                modifier = Modifier.weight(4f),
                onClick = onBackspace,
            )
        }
    }
}

@Composable
internal fun CornerRadialOverlayView.PanelKeyboardKey(
    text: String,
    labelColor: Color,
    primaryColor: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            modifier
                .padding(horizontal = 2.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(labelColor.copy(alpha = 0.12f))
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = labelColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** @author bomo 分组字母：ASCII 字母取大写，中文按拼音首字母（见 [InitialIndex]）。 */
internal fun CornerRadialOverlayView.initialOf(label: String): Char = InitialIndex.initialOf(label)

/** @author bomo 隐藏系统输入法（IME 完成/面板关闭时调用）。 */
internal fun CornerRadialOverlayView.hideIme(view: android.view.View) {
    runCatching {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/** @author bomo 应用名称的拼音首字母序列（用于搜索匹配，如「微信」→ "WX"、「YouTube」→ "YOUTUBE"）。 */
internal fun CornerRadialOverlayView.pinyinInitialsOf(label: String): String =
    buildString {
        label.forEach { ch ->
            val code = ch.code
            when {
                code in 'A'.code..'Z'.code -> append(ch)
                code in 'a'.code..'z'.code -> append((code - 32).toChar())
                code > 0xFF -> InitialIndex.pinyinInitialOf(ch)?.let(::append)
            }
        }
    }
