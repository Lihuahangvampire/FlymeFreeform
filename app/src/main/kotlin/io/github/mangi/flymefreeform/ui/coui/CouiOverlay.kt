package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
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
 * 「#132156 底 + #838AB1 字」，压在同样深蓝的卡片上几乎看不见，所以外观按系统说明气泡的形状
 * 与对比度自绘，圆角 / 字号 / 行高沿用 COUI 的主题值，菜单则用 `backgroundElevated` + `primary`。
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

private val ShadowColor = Color(0x66000000)
private val HelpBubbleColor = Color(0xF53A3A3C)
private val HelpBubbleContentColor = Color(0xFFF3F3F5)
private val HelpMaxWidth = 272.dp
private val ArrowWidth = 14.dp
private val ArrowHeight = 7.dp
private val HelpCornerRadius = 14.dp
private val HelpMinWidth = 168.dp
private val MenuCornerRadius = 16.dp
private val MenuMinWidth = 180.dp
private val MenuMaxWidth = 268.dp
private val MenuItemMinHeight = 52.dp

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
            val maxWidth = HelpMaxWidth
            val anchor = help.anchor
            // 气泡右边缘贴住 `?`（行尾那个图标），尖角按 `?` 的水平中心落在气泡上沿，
            // 和系统说明气泡一样；气泡只受宽度上限约束，短说明就窄一点。
            val x = (anchor.right - contentSize.width)
                .coerceIn(gutter.toFloat(), (screenWidth - contentSize.width - gutter).coerceAtLeast(gutter).toFloat())
            val y = (anchor.bottom + gap).coerceAtMost((screenHeight - contentSize.height - gutter).coerceAtLeast(gutter).toFloat())
            // 首帧宽度还是 0，上限要兜住，否则 coerceIn 会因空区间抛异常。
            val arrowCenter =
                (anchor.center.x - x).coerceIn(arrowHalf, (contentSize.width - arrowHalf).coerceAtLeast(arrowHalf))
            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                        .onSizeChanged { contentSize = it }
                        .revealWhenMeasured(contentSize),
            ) {
                Column(modifier = Modifier.widthIn(min = HelpMinWidth, max = maxWidth)) {
                    Canvas(
                        modifier =
                            Modifier
                                .offset { IntOffset((arrowCenter - arrowHalf).roundToInt(), 0) }
                                .size(width = ArrowWidth, height = ArrowHeight),
                    ) {
                        // 圆肩小尖角，接在气泡圆角上，不像硬三角。
                        val path =
                            Path().apply {
                                moveTo(0f, size.height)
                                cubicTo(
                                    size.width * 0.34f,
                                    size.height * 0.62f,
                                    size.width * 0.42f,
                                    0f,
                                    size.width * 0.5f,
                                    0f,
                                )
                                cubicTo(
                                    size.width * 0.58f,
                                    0f,
                                    size.width * 0.66f,
                                    size.height * 0.62f,
                                    size.width,
                                    size.height,
                                )
                                close()
                            }
                        drawPath(path = path, color = HelpBubbleColor)
                    }
                    Box(
                        modifier =
                            Modifier
                                .background(color = HelpBubbleColor, shape = RoundedCornerShape(HelpCornerRadius))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = help.text,
                            style = COUITheme.textStyles.bodyM,
                            color = HelpBubbleContentColor,
                        )
                    }
                }
            }
        }
        if (menu != null) {
            val scheme = COUITheme.colorScheme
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
                        .shadow(elevation = 14.dp, shape = RoundedCornerShape(MenuCornerRadius), clip = false, ambientColor = ShadowColor, spotColor = ShadowColor)
                        .clip(RoundedCornerShape(MenuCornerRadius))
                        .background(lerp(scheme.backgroundElevated, Color.White, 0.05f))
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
