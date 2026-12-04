package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** 浮层底色：系统说明气泡那种半透明深灰。 */
private val OverlaySurface = Color(0xF03A3A3C)
private val OverlayContent = Color(0xFFF2F2F2)

private val HelpMaxWidth = 268.dp
private val MenuMaxWidth = 248.dp
private val MenuMinWidth = 168.dp

/** 画在页面根部：一层透明遮罩负责「点外面收」，上面按锚点摆气泡或菜单。 */
@Composable
internal fun CouiOverlayHost(controller: CouiOverlayController) {
    val density = LocalDensity.current
    val edge = with(density) { 16.dp.roundToPx() }
    val gap = with(density) { 6.dp.roundToPx() }
    val screenWidth = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val screenHeight = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.roundToPx() }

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
            // 气泡右边缘贴住 `?`，往上留出尖角的高度，再往下掉 gap。
            val x = (anchor.right - contentSize.width).coerceIn(0f, (screenWidth - contentSize.width).coerceAtLeast(0).toFloat())
            val y = (anchor.bottom + gap).coerceAtMost((screenHeight - contentSize.height - edge).coerceAtLeast(edge).toFloat())
            val tailCenter = (anchor.center.x - x).coerceIn(0f, contentSize.width.toFloat())
            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                        .onSizeChanged { contentSize = it }
                        .revealWhenMeasured(contentSize),
            ) {
                Column(modifier = Modifier.widthIn(max = HelpMaxWidth)) {
                    Canvas(modifier = Modifier.size(width = 12.dp, height = 6.dp).offset { IntOffset((tailCenter - 6.dp.toPx()).roundToInt(), 0) }) {
                        val path =
                            Path().apply {
                                moveTo(0f, size.height)
                                lineTo(size.width / 2f, 0f)
                                lineTo(size.width, size.height)
                                close()
                            }
                        drawPath(path = path, color = OverlaySurface)
                    }
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(OverlaySurface)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        Text(
                            text = help.text,
                            style = COUITheme.textStyles.bodyS.copy(lineHeight = 20.sp),
                            color = OverlayContent,
                        )
                    }
                }
            }
        }
        if (menu != null) {
            val scheme = COUITheme.colorScheme
            val anchor = menu.anchor
            val x = (anchor.right - contentSize.width).coerceIn(0f, (screenWidth - contentSize.width).coerceAtLeast(0).toFloat())
            val below = anchor.bottom + gap
            val fitsBelow = below + contentSize.height <= screenHeight - edge
            val y = if (fitsBelow) below else (anchor.top - gap - contentSize.height).coerceAtLeast(edge.toFloat())
            Column(
                modifier =
                    Modifier
                        .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                        .onSizeChanged { contentSize = it }
                        .revealWhenMeasured(contentSize)
                        .widthIn(min = MenuMinWidth, max = MenuMaxWidth)
                        .heightIn(max = 380.dp)
                        .shadow(elevation = 16.dp, shape = RoundedCornerShape(16.dp), clip = false)
                        .clip(RoundedCornerShape(16.dp))
                        .background(lerp(scheme.background, scheme.labelPrimary, 0.16f))
                        .border(1.dp, scheme.labelPrimary.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                        .padding(vertical = 4.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                menu.items.forEachIndexed { index, item ->
                    val selected = index == menu.selectedIndex
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = menu.enabled) {
                                    controller.dismiss()
                                    if (index != menu.selectedIndex) menu.onSelect(index)
                                }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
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
