/*
 * FlymeFreeform — 「更多」面板二级页：聚合支付（2×2）。
 *
 * 只画格子：哪几格该出现由 `CornerRadialOverlayView.payActions` 决定（配置侧已过滤），
 * 点哪一格只回调动作名，启动与窗口形态交给协调器。这样面板里不会长出第二套窗口逻辑。
 */

package io.github.mangi.flymefreeform.window

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.PayActions
import io.github.mangi.flymefreeform.platform.coloros.RadialAppEntry
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一格的图标直径：比设置页图标大一点，触摸留存更好。 */
private val PAY_CELL_ICON = 38.dp
private val PAY_CELL_HEIGHT = 112.dp

/**
 * @author bomo 聚合支付二级页。
 *
 * 点格子只回调 [onPick]，**不在这里关面板**：面板的关闭由协调器在启动前统一处理，
 * 否则会出现「面板已关、启动却没成功」的黑屏感。
 */
@Composable
internal fun CornerRadialOverlayView.PayPanelPage(
    actions: List<String>,
    panelColor: Color,
    cornerRadius: androidx.compose.ui.unit.Dp,
    inputEnabled: Boolean,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelColor = MiuixTheme.colorScheme.onSurface
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(cornerRadius))
                .background(panelColor)
                // 吃掉空白处的触摸：这一页盖在应用网格上，没这一步会点到下面那层的图标。
                .pointerInput(Unit) { detectTapGestures(onTap = {}) },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(CornerRadialOverlayView.PANEL_TOP_BAR_HEIGHT)
                        .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(labelColor.copy(alpha = 0.08f))
                            .clickable(enabled = inputEnabled, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBackIosNew,
                        contentDescription = "返回",
                        modifier = Modifier.size(16.dp),
                        tint = labelColor.copy(alpha = 0.65f),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.pay_title),
                    color = labelColor.copy(alpha = 0.9f),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (actions.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.pay_empty),
                        color = labelColor.copy(alpha = 0.5f),
                        fontSize = 13.sp,
                        maxLines = 1,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    actions.chunked(2).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowActions.forEach { action ->
                                PayCell(
                                    action = action,
                                    icon = iconOf(action),
                                    labelColor = labelColor,
                                    inputEnabled = inputEnabled,
                                    onPick = onPick,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            // 奇数格（只有三格开着）时右侧留白，保持左对齐的格子尺寸不变。
                            if (rowActions.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PayCell(
    action: String,
    icon: ImageBitmap?,
    labelColor: Color,
    inputEnabled: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .height(PAY_CELL_HEIGHT)
                .clip(RoundedCornerShape(20.dp))
                .background(labelColor.copy(alpha = 0.06f))
                .clickable(enabled = inputEnabled) { onPick(action) },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.size(PAY_CELL_ICON),
                )
            } else {
                // 应用没装（或目录还没加载完）：留一个占位圆，但格子仍然可点，
                // 由启动侧给出「目标不可用」的结果并打点，不在界面上撒谎说一定成功。
                Box(
                    modifier =
                        Modifier
                            .size(PAY_CELL_ICON)
                            .clip(RoundedCornerShape(PAY_CELL_ICON / 2))
                            .background(labelColor.copy(alpha = 0.14f)),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(PayActions.labelResOf(action)),
                color = labelColor.copy(alpha = 0.85f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 支付动作对应应用的图标：从面板目录里按包名找最近的一个入口（微信/支付宝各一个）。 */
private fun CornerRadialOverlayView.iconOf(action: String): ImageBitmap? {
    val pkg = PayActions.packageOf(action) ?: return null
    val entry: RadialAppEntry? = catalog.panelApps.firstOrNull { it.component.packageName == pkg }
    return entry?.icon?.asImageBitmap()
}
