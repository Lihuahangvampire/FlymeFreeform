package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo 弹窗壳子：COUI 卡片，材质照抄弹窗里的文字按钮（「取消」「知道了」）。
 *
 * 列表卡的 `cardBackground` 是实心深蓝，铺成一张大卡就显得又亮又蓝；而弹窗里的按钮是
 * 「`secondaryButton` 底色 + 顶部一层浅色高光」的材质。这里复刻同一套：底色取
 * `secondaryButton`，再叠一道自上而下 14% → 0% 的浅色渐变，弹窗和它右下角的按钮同料。
 *
 * 为什么不用半透明色直接叠：弹窗背后是压暗的设置页，透出来会糊字，所以取不透明色值。
 */
@Composable
internal fun CouiDialogCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = COUITheme.colorScheme
    val base = scheme.secondaryButton
    val brush =
        Brush.verticalGradient(
            listOf(
                lerp(base, scheme.labelPrimary, DialogSheen),
                base,
            ),
        )
    Card(
        modifier = modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        content = {
            Column(modifier = Modifier.fillMaxWidth().background(brush)) {
                content()
            }
        },
    )
}

/** 按钮材质顶部那层浅色高光的浓度。 */
private const val DialogSheen = 0.14f
