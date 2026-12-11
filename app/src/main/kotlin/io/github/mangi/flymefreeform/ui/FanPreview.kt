package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.gesture.CornerSide
import io.github.mangi.flymefreeform.gesture.RadialGeometry
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.window.MoreSlotVisuals
import io.github.mangi.flymefreeform.window.OverlaySafeInsets
import io.github.mangi.flymefreeform.window.RadialEntryMotion
import io.github.mangi.flymefreeform.window.RadialIconGeometry
import io.github.mangi.flymefreeform.window.drawMoreSlot
import io.github.suqi8.coui.kmp.basic.TabRowWithContour
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

/*
 * @author bomo 扇形预览（2026-12-11 用户 FATAL 反馈后重做）：
 *
 * 「预览必须和实际呼出的一模一样」。做法不是另画一版，而是：
 * 1. 几何按**真机屏幕**算——RadialIconGeometry.fit 用屏幕像素 + density，
 *    RadialGeometry.layout 用同一套角度，条目数 = 外圈应用 + 「全部」，
 *    内圈（悬停滚轮里那圈）也照真机画；
 * 2. 把扇形所在的那个屏幕角落（左下 / 右下）**等比缩印**进预览框（k = 预览宽 / 屏幕宽），
 *    所以半径与图标直径的比例、条目间距、末端「全部」的位置全部与真机同构；
 * 3. 「全部」这一格仍走 window/MoreSlotRender 的 drawMoreSlot，参数改了预览立刻跟着变；
 *    选中圈（厚度 / 颜色）也用真机同一套公式画在第一枚应用图标上；
 * 4. pinned = true 时由设置页把它钉在顶部（stickyHeader），滚动时不动，compact 只裁得更矮，
 *    缩印比例不变，所以看到的仍是同一视图。
 *
 * 底色用主题反相色（深色主题给浅底），否则深色下深底板看不见；这是唯一与实际不同的地方。
 */

/** 预览最多画几个外圈应用（真机外圈也就 6 个左右，多了挤不下）。 */
private const val MAX_PREVIEW_ICONS = 9

/** 预览框是正方形：正好覆盖扇形半径所在的屏幕角落区域。 */
private val FanPreviewSide = 300.dp

/** 钉在页面顶部时的预览框高度（只裁掉多余的上半截，缩印比例不变）。 */
private val FanPreviewPinnedHeight = 196.dp

@Composable
internal fun FanPreviewGroup(
    settings: ModuleSettingsSnapshot,
    style: MoreButtonStyle,
    customImage: ImageBitmap?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var sideIndex by rememberSaveable { mutableIntStateOf(0) }
    val side = if (sideIndex == 0) CornerSide.Left else CornerSide.Right
    val context = LocalContext.current
    val outerIcons = rememberIcons(context, settings.pinnedComponents)
    val innerIcons = rememberIcons(context, settings.innerPinnedComponents)
    val screen = remember(context) { screenPixels(context) }
    val ringColor = remember(settings.selectionRingColorArgb) { resolveRingColor(settings.selectionRingColorArgb) }
    val visuals =
        MoreSlotVisuals(
            style = style,
            plateColor = COUITheme.colorScheme.backgroundWithCard,
            custom = customImage,
            customScalePercent = settings.moreCustomScalePercent,
            customCornerPercent = settings.moreCustomCornerPercent,
            customAlphaPercent = settings.moreCustomAlphaPercent,
            squircleEnabled = isSquircleEnabled(),
        )
    val backdrop = COUITheme.colorScheme.background.invertedForPreview()
    CouiCardGroup(
        title = if (compact) null else stringResource(R.string.module_io_more_fan_preview_title),
        modifier = modifier,
    ) {
        item {
            Column(
                modifier =
                    if (compact) {
                        // @author bomo 钉在顶部时卡片会压在滚动的设置列表上，
                        // 必须给一层不透明底，否则下面的文字透过卡片糊在一起。
                        Modifier.background(COUITheme.colorScheme.backgroundWithCard)
                    } else {
                        Modifier
                    },
            ) {
                TabRowWithContour(
                    listOf(
                        stringResource(R.string.module_io_more_fan_preview_left),
                        stringResource(R.string.module_io_more_fan_preview_right),
                    ),
                    sideIndex,
                    { index -> sideIndex = index },
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .padding(bottom = if (compact) 0.dp else 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier =
                            Modifier
                                .width(FanPreviewSide)
                                .height(if (compact) FanPreviewPinnedHeight else FanPreviewSide),
                    ) {
                        drawRect(color = backdrop, alpha = 0.55f)
                        // 真机口径：外圈末位是「全部」，内圈全是应用。
                        val outerCount = outerIcons.size + 1
                        val innerCount = innerIcons.size
                        val metrics =
                            RadialIconGeometry.fit(
                                width = screen.width,
                                height = screen.height,
                                density = screen.density,
                                safeInsets = OverlaySafeInsets(),
                                itemCount = outerCount,
                                innerCount = innerCount,
                                radiusScale = settings.radialRadiusPercent / 100f,
                            )
                        val outerLayout =
                            RadialGeometry.layout(
                                side = side,
                                width = screen.width,
                                height = screen.height,
                                radius = metrics.radius,
                                itemCount = outerCount,
                            )
                        val innerLayout =
                            RadialGeometry.layoutInner(
                                side = side,
                                width = screen.width,
                                height = screen.height,
                                radiusInner = metrics.innerRadius,
                                itemCount = innerCount,
                            )
                        // 等比缩印：横向按屏幕宽缩放，纵向从屏幕底边往上截取同样比例的一段。
                        val scale = size.width / screen.width

                        fun mapX(x: Float): Float =
                            if (side == CornerSide.Left) {
                                x * scale
                            } else {
                                size.width - (screen.width - x) * scale
                            }

                        fun mapY(y: Float): Float = size.height - (screen.height - y) * scale
                        innerLayout.itemCenters.forEachIndexed { index, center ->
                            innerIcons.getOrNull(index)?.let { icon ->
                                drawRoundIcon(
                                    icon = icon,
                                    centerX = mapX(center.x),
                                    centerY = mapY(center.y),
                                    size = metrics.innerIconDiameter * scale,
                                )
                            }
                        }
                        val ringStroke =
                            metrics.selectionRingMaxWidth * (settings.selectionRingWidthPercent / 100f) * scale
                        outerLayout.itemCenters.forEachIndexed { index, center ->
                            val centerX = mapX(center.x)
                            val centerY = mapY(center.y)
                            if (index == outerCount - 1) {
                                drawMoreSlot(
                                    visuals = visuals,
                                    centerX = centerX,
                                    centerY = centerY,
                                    diameter = metrics.iconDiameter * scale,
                                    alpha = 1f,
                                )
                            } else {
                                val icon = outerIcons.getOrNull(index)
                                val diameter = metrics.iconDiameter * scale
                                if (icon != null) {
                                    drawRoundIcon(icon, centerX, centerY, diameter)
                                } else {
                                    drawCircle(
                                        color = visuals.plateColor,
                                        radius = diameter / 2f,
                                        center = Offset(centerX, centerY),
                                        alpha = 0.92f,
                                    )
                                }
                                // 选中圈：与浮层同一公式（内缘贴图标外径，描边全在外侧），静态画在第一枚上。
                                if (index == 0 && ringStroke > 0f) {
                                    drawCircle(
                                        color = ringColor,
                                        radius = diameter / 2f + ringStroke / 2f,
                                        center = Offset(centerX, centerY),
                                        alpha = RadialEntryMotion.SELECTION_RING_ALPHA,
                                        style = Stroke(width = ringStroke),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * @author bomo 选中圈颜色：与浮层 resolveSelectionRingColor 同口径——具体 ARGB 直接用，
 * 跟随系统时取 ColorOS 动态取色 system_accent1_500，取不到回退常亮蓝。
 */
private fun resolveRingColor(argb: Int): Color {
    if (argb != ModulePreferences.SELECTION_RING_COLOR_SYSTEM) return Color(argb)
    val resources = Resources.getSystem()
    val accentId = resources.getIdentifier("system_accent1_500", "color", "android")
    if (accentId != 0) {
        runCatching { return Color(resources.getColor(accentId, null)) }
    }
    return Color(0xFF3B82F6)
}

/** 图标按组件名缓存；包被卸载或读取失败时给 null，预览用底板圆占位，不会整块空掉。 */
@Composable
private fun rememberIcons(
    context: Context,
    components: List<ComponentName>,
): List<ImageBitmap?> = remember(components) { components.take(MAX_PREVIEW_ICONS).map { loadAppIcon(context, it) } }

/** 真机屏幕的像素尺寸与 density（几何算法与浮层同源，必须是同一口径）。 */
private data class ScreenPixels(
    val width: Float,
    val height: Float,
    val density: Float,
)

private fun screenPixels(context: Context): ScreenPixels {
    val dm = context.resources.displayMetrics
    return ScreenPixels(
        width = dm.widthPixels.toFloat(),
        height = dm.heightPixels.toFloat(),
        density = dm.density.coerceAtLeast(1f),
    )
}

/** 与应用图标同口径：等比铺满、圆形裁切（对应浮层里的 drawSystemImage）。 */
private fun DrawScope.drawRoundIcon(
    icon: ImageBitmap,
    centerX: Float,
    centerY: Float,
    size: Float,
) {
    if (icon.width <= 0 || icon.height <= 0 || size <= 0f) return
    val aspectRatio = icon.width.toFloat() / icon.height
    val drawWidth = if (aspectRatio >= 1f) size else size * aspectRatio
    val drawHeight = if (aspectRatio >= 1f) size / aspectRatio else size
    val destinationSize =
        IntSize(drawWidth.roundToInt().coerceAtLeast(1), drawHeight.roundToInt().coerceAtLeast(1))
    val clip = Path()
    clip.addOval(Rect(centerX - size / 2f, centerY - size / 2f, centerX + size / 2f, centerY + size / 2f))
    clipPath(clip) {
        drawImage(
            image = icon,
            dstOffset =
                IntOffset(
                    (centerX - destinationSize.width / 2f).roundToInt(),
                    (centerY - destinationSize.height / 2f).roundToInt(),
                ),
            dstSize = destinationSize,
            filterQuality = FilterQuality.High,
        )
    }
}

/** 逐通道反相（保留 alpha）：预览底色用它跟主题反着来。 */
internal fun Color.invertedForPreview(): Color = Color(1f - red, 1f - green, 1f - blue, alpha)

/**
 * 应用图标：走 PackageManager 取启动图标吃到 96px 的位图上。
 * 任何一步失败都返回 null，预览用底板圆占位，不会因为某个包被卸载而空掉预览。
 */
private fun loadAppIcon(
    context: Context,
    component: ComponentName,
): ImageBitmap? =
    runCatching {
        val drawable = context.packageManager.getActivityIcon(component)
        val side = ICON_BITMAP_SIDE
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        drawable.setBounds(0, 0, side, side)
        drawable.draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()

private const val ICON_BITMAP_SIDE = 96
