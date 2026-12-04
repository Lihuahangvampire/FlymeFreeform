package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

/**
 * @author bomo 页面级浮层：说明气泡与下拉菜单都画在这里，不各自开 Popup 窗口。
 *
 * 为什么不用 `Popup`：COUI 偏好行的行尾槽位不是一个独立的布局节点，`Popup` 拿到的锚点是整张卡
 * （甚至整列）的边界，气泡/菜单会飘到左边去，而且被父级裁掉。这里改成「行把锚点交给页面根部，
 * 页面根部按窗口坐标画」，位置永远对得上，也不受卡片裁剪影响。
 *
 * 外观：组件库的 Tooltip / Dropdown 只有一个能整体调用（`TooltipBox`、偏好组件自带的弹出层），
 * 它们的锚点、尺寸常量都锁在内部（`TooltipBubbleShape`、`PopupSurface`、`DropdownDefaults` 的尺寸
 * 全是 internal），在行尾槽位里复用不了。能公开拿到的 Info 气泡配色在本项目深色主题下是
 * 「#132156 底 + #838AB1 字」，压在同样深蓝的卡片上几乎看不见，所以说明气泡按系统说明气泡的形状
 * 与对比度自绘；菜单的材质按 ColorOS 17 的玻璃配方来做（见 CouiGlass.kt），颜色仍取 COUI 的
 * `primary` / `labelPrimary`。
 */
@Stable
internal class CouiOverlayController {
    internal var help by mutableStateOf<HelpBubble?>(null)
        private set
    internal var menu by mutableStateOf<MenuPopup?>(null)
        private set

    fun showHelp(text: String, anchor: Rect) {
        menu = null
        help = HelpBubble(text, anchor)
    }

    fun showMenu(
        items: List<String>,
        selectedIndex: Int,
        enabled: Boolean,
        anchor: Rect,
        onSelect: (Int) -> Unit,
    ) {
        help = null
        menu = MenuPopup(items, selectedIndex, enabled, anchor, onSelect)
    }

    fun dismiss() {
        help = null
        menu = null
    }
}

internal data class HelpBubble(val text: String, val anchor: Rect)

internal data class MenuPopup(
    val items: List<String>,
    val selectedIndex: Int,
    val enabled: Boolean,
    val anchor: Rect,
    val onSelect: (Int) -> Unit,
)

internal val LocalCouiOverlay = staticCompositionLocalOf<CouiOverlayController?> { null }

private val HelpBubbleColor = Color(0xF53A3A3C)
private val HelpBubbleContentColor = Color(0xFFF3F3F5)
private val HelpMaxWidth = 272.dp
private val ArrowWidth = 12.dp
private val ArrowHeight = 6.dp
private val HelpCornerRadius = 12.dp
private val HelpTipMargin = 12.dp
private val HelpMinWidth = 168.dp
private val MenuCornerRadius = 16.dp
private val MenuMinWidth = 168.dp
private val MenuMaxWidth = 256.dp
private val MenuItemMinHeight = 48.dp

/** 画在页面根部：一层透明遮罩负责「点外面收」，上面按锚点摆气泡或菜单。 */
@Composable
internal fun CouiOverlayHost(controller: CouiOverlayController) {
    val density = LocalDensity.current
    val screenWidth = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val screenHeight = with(density) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
    val gutter = with(density) { 8.dp.roundToPx() }
    val gap = with(density) { 5.dp.roundToPx() }
    val arrowHalf = with(density) { ArrowWidth.toPx() / 2f }

    val help = controller.help
    val menu = controller.menu
    if (help == null && menu == null) return

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { controller.dismiss() } },
    ) {
        var contentSize by remember(help, menu) { mutableStateOf(IntSize.Zero) }
        if (help != null) {
            val anchor = help.anchor
            val width = contentSize.width
            val cornerPx = with(density) { HelpCornerRadius.toPx() }
            // 尖角右侧留一段直边（`tipFromRight`）。早先只把气泡右缘对齐 `?`，短说明时尖角正好压在上沿圆角上，
            // 并集之后被圆角啃掉一半，看着像打了个弯；留出这段直边后尖角两侧都是平的。
            val tipFromRight = cornerPx + arrowHalf + with(density) { HelpTipMargin.toPx() }
            val x = (anchor.center.x - (width - tipFromRight))
                .coerceIn(gutter.toFloat(), (screenWidth - width - gutter).coerceAtLeast(gutter).toFloat())
            val y = (anchor.bottom + gap).coerceAtMost((screenHeight - contentSize.height - gutter).coerceAtLeast(gutter).toFloat())
            // 首帧宽度还是 0，上限要兜住，否则 coerceIn 会因空区间抛异常。
            val minArrow = cornerPx + arrowHalf + with(density) { HelpTipMargin.toPx() }
            val arrowCenter =
                (anchor.center.x - x).coerceIn(
                    minArrow,
                    (width - tipFromRight).coerceAtLeast(minArrow),
                )
            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                        .onSizeChanged { contentSize = it }
                        .revealWhenMeasured(contentSize)
                        .widthIn(min = HelpMinWidth, max = HelpMaxWidth)
                        .drawWithContent {
                            // 主体圆角矩形与尖角先并成一个 Path 再填充：分成两个节点画的话，
                            // 两者交界处会因为抗锯齿各留一条 1px 的缝，露出底下的卡片。
                            val radius = HelpCornerRadius.toPx()
                            val top = ArrowHeight.toPx()
                            val half = arrowHalf
                            val body =
                                Path().apply {
                                    addRoundRect(
                                        RoundRect(
                                            left = 0f,
                                            top = top,
                                            right = size.width,
                                            bottom = size.height,
                                            cornerRadius = CornerRadius(radius, radius),
                                        ),
                                    )
                                }
                            val tip =
                                Path().apply {
                                    // 圆肩小尖角：两端埋进主体 2px，保证并集之后没有缝。
                                    moveTo(arrowCenter - half, top + 2f)
                                    cubicTo(
                                        arrowCenter - half * 0.32f,
                                        top * 0.62f,
                                        arrowCenter - half * 0.16f,
                                        0f,
                                        arrowCenter,
                                        0f,
                                    )
                                    cubicTo(
                                        arrowCenter + half * 0.16f,
                                        0f,
                                        arrowCenter + half * 0.32f,
                                        top * 0.62f,
                                        arrowCenter + half,
                                        top + 2f,
                                    )
                                    close()
                                }
                            val shape = Path().apply { op(body, tip, PathOperation.Union) }
                            drawPath(path = shape, color = HelpBubbleColor)
                            drawContent()
                        }
                        .padding(start = 14.dp, end = 14.dp, top = ArrowHeight + 10.dp, bottom = 10.dp),
            ) {
                Text(
                    text = help.text,
                    style = COUITheme.textStyles.bodyM,
                    color = HelpBubbleContentColor,
                )
            }
        }
        if (menu != null) {
            val scheme = COUITheme.colorScheme
            val isDark = scheme.background.luminance() < 0.5f
            val shape = RoundedCornerShape(MenuCornerRadius)
            val anchor = menu.anchor
            val x = (anchor.right - contentSize.width)
                .coerceIn(gutter.toFloat(), (screenWidth - contentSize.width - gutter).coerceAtLeast(gutter).toFloat())
            val below = anchor.bottom + gap
            val fitsBelow = below + contentSize.height <= screenHeight - gutter
            val y = if (fitsBelow) below else (anchor.top - gap - contentSize.height).coerceAtLeast(gutter.toFloat())
            Column(
                modifier =
                    Modifier
                        .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                        .onSizeChanged { contentSize = it }
                        .revealWhenMeasured(contentSize)
                        .widthIn(min = MenuMinWidth, max = MenuMaxWidth)
                        .width(IntrinsicSize.Max)
                        .heightIn(max = 420.dp)
                        .couiGlass(shape = shape, style = CouiGlassDefaults.popup(isDark = isDark, fallback = scheme.background))
                        .clip(shape)
                        .padding(vertical = 6.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                menu.items.forEachIndexed { index, item ->
                    val selected = index == menu.selectedIndex
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = MenuItemMinHeight)
                                .clickable(enabled = menu.enabled) {
                                    controller.dismiss()
                                    if (index != menu.selectedIndex) menu.onSelect(index)
                                }
                                .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item,
                            modifier = Modifier.weight(1f),
                            style = COUITheme.textStyles.bodyM,
                            color =
                                when {
                                    !menu.enabled -> scheme.labelTertiary
                                    selected -> scheme.primary
                                    else -> scheme.labelPrimary
                                },
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.padding(start = 10.dp).size(18.dp),
                                tint = scheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 尺寸量出来之前先别画，避免第一帧贴在左上角闪一下。 */
private fun Modifier.revealWhenMeasured(size: IntSize): Modifier =
    this.graphicsLayer { alpha = if (size == IntSize.Zero) 0f else 1f }
