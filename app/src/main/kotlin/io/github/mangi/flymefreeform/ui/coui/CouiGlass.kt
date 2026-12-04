/*
 * 移植自 Iris UI Kit（https://github.com/Markus-Q/ColorOS-17-Jetpack-Compose，Apache-2.0）的玻璃材质：
 * 把页面内容录进一个 GraphicsLayer，弹出层再画「模糊过的背景 + 若干混合色层 + 边缘光」。
 * 只保留本项目浮层需要的部分（backdrop / glass / popup 材质），去掉外发光、渐进模糊、触摸动效。
 */
package io.github.mangi.flymefreeform.ui.coui

import android.graphics.BlendModeColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode

/** 玻璃材质的一层颜色：[color]（含 alpha）用 [blendMode] 混到下层之上。 */
@Immutable
internal data class CouiGlassLayer(val color: Color, val blendMode: BlendMode)

/**
 * ColorOS 17 玻璃表面的配方：背景先按 [blur] 做高斯模糊，再依次过 [layers] 里的各层颜色。
 * 没有任何一层是「平铺半透明色」——Overlay / ColorDodge 保留背景的色相，Luminosity 只取亮度。
 */
@Immutable
internal data class CouiGlassMaterial(
    val blur: Dp,
    val layers: List<CouiGlassLayer>,
    /** 窗口级材质（菜单/弹窗/半屏）由合成器做模糊，能看见面板外侧的内容。 */
    val sampleOutside: Boolean = false,
) {
    /** 这个材质压在一整块不透明底色上是什么颜色：API < 31 或没有 backdrop 时用它兜底。 */
    fun over(background: Color): Color {
        var r = background.red
        var g = background.green
        var b = background.blue
        for (layer in layers) {
            val out = blend(layer.color, layer.blendMode, r, g, b)
            r = out[0]
            g = out[1]
            b = out[2]
        }
        return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    internal fun effectKey(density: Float): Long {
        var h = (blur.value * density).toBits().toLong()
        for (l in layers) h = h * 31 + l.color.toArgb() * 7L + l.blendMode.hashCode()
        return h
    }
}

private fun blend(src: Color, mode: BlendMode, dr: Float, dg: Float, db: Float): FloatArray {
    val a = src.alpha
    val s = floatArrayOf(src.red, src.green, src.blue)
    val d = floatArrayOf(dr, dg, db)
    val x = FloatArray(3)
    when (mode) {
        BlendMode.Overlay -> for (i in 0..2) x[i] = if (d[i] < 0.5f) 2f * s[i] * d[i] else 1f - 2f * (1f - s[i]) * (1f - d[i])
        BlendMode.ColorDodge -> for (i in 0..2) x[i] = if (d[i] <= 0f) 0f else if (s[i] >= 1f) 1f else minOf(1f, d[i] / (1f - s[i]))
        BlendMode.Luminosity -> {
            val sl = 0.3f * s[0] + 0.59f * s[1] + 0.11f * s[2]
            val dl = 0.3f * d[0] + 0.59f * d[1] + 0.11f * d[2]
            val c = floatArrayOf(d[0] + sl - dl, d[1] + sl - dl, d[2] + sl - dl)
            val mn = minOf(c[0], c[1], c[2])
            val mx = maxOf(c[0], c[1], c[2])
            for (i in 0..2) {
                x[i] = when {
                    mn < 0f -> sl + (c[i] - sl) * sl / (sl - mn)
                    mx > 1f -> sl + (c[i] - sl) * (1f - sl) / (mx - sl)
                    else -> c[i]
                }
            }
        }
        else -> for (i in 0..2) x[i] = s[i]
    }
    return floatArrayOf(
        d[0] * (1f - a) + x[0] * a,
        d[1] * (1f - a) + x[1] * a,
        d[2] * (1f - a) + x[2] * a,
    )
}

private fun BlendMode.toAndroidBlendMode(): android.graphics.BlendMode = when (this) {
    BlendMode.Overlay -> android.graphics.BlendMode.OVERLAY
    BlendMode.ColorDodge -> android.graphics.BlendMode.COLOR_DODGE
    BlendMode.Luminosity -> android.graphics.BlendMode.LUMINOSITY
    BlendMode.Multiply -> android.graphics.BlendMode.MULTIPLY
    BlendMode.Screen -> android.graphics.BlendMode.SCREEN
    else -> android.graphics.BlendMode.SRC_OVER
}

/** 模糊 + 每层一个颜色滤镜，拼成一条 RenderEffect；边缘用 MIRROR，玻璃外侧的内容也能进到模糊里。 */
private fun CouiGlassMaterial.buildRenderEffect(blurPx: Float): androidx.compose.ui.graphics.RenderEffect {
    var effect: RenderEffect? = if (blurPx > 0.01f) {
        RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.MIRROR)
    } else {
        null
    }
    for (layer in layers) {
        val filter = BlendModeColorFilter(layer.color.toArgb(), layer.blendMode.toAndroidBlendMode())
        effect = if (effect == null) {
            RenderEffect.createColorFilterEffect(filter)
        } else {
            RenderEffect.createColorFilterEffect(filter, effect)
        }
    }
    return (effect ?: RenderEffect.createBlurEffect(0.01f, 0.01f, Shader.TileMode.MIRROR)).asComposeRenderEffect()
}

/** ColorOS 17 的玻璃材质。数值是在 480 dpi 真机上量的（3 px = 1 dp），窗口半径 6 单位 = 1 px 高斯 sigma。 */
internal object CouiGlassMaterials {
    private fun px(v: Float): Dp = (v / 3f).dp
    private fun c(argb: Long) = Color(argb)

    /** 下拉菜单：系统模糊半径 160、混合方式「glow overlay」。 */
    fun popup(dark: Boolean): CouiGlassMaterial = if (dark) {
        CouiGlassMaterial(
            blur = px(160f / 6f),
            layers = listOf(
                CouiGlassLayer(c(0x99262626), BlendMode.Luminosity),
                CouiGlassLayer(c(0x99262626), BlendMode.Overlay),
            ),
            sampleOutside = true,
        )
    } else {
        CouiGlassMaterial(
            blur = px(160f / 6f),
            layers = listOf(
                CouiGlassLayer(c(0x99CDCDCD), BlendMode.Luminosity),
                CouiGlassLayer(c(0xBFEEEEEE), BlendMode.ColorDodge),
            ),
            sampleOutside = true,
        )
    }
}

/**
 * 玻璃表面的完整描述：[material] 决定模糊与底色，边缘靠 [rimHighlight]/[rimShade] 一道竖向渐变的细描边，
 * 内侧再叠一层从边缘渗进来的白光（[edgeGlowTop]/[edgeGlowBottom]、[bottomGlow]）。
 */
@Immutable
internal data class CouiGlassStyle(
    val material: CouiGlassMaterial? = null,
    val rimHighlight: Color = Color.Transparent,
    val rimShade: Color = Color.Transparent,
    val rimWidth: Dp = 1.dp,
    val edgeGlowTop: Color = Color.Transparent,
    val edgeGlowBottom: Color = Color.Transparent,
    val edgeGlowRadius: Dp = 8.dp,
    val bottomGlow: Color = Color.Transparent,
    val bottomGlowRadius: Dp = 12.dp,
    val fallbackBackdrop: Color = Color.Black,
)

internal object CouiGlassDefaults {
    /** 下拉菜单：描边比其它表面亮，底部最亮，内侧没有光。 */
    fun popup(isDark: Boolean, fallback: Color): CouiGlassStyle = if (isDark) {
        CouiGlassStyle(
            material = CouiGlassMaterials.popup(dark = true),
            fallbackBackdrop = fallback,
            rimHighlight = Color.White.copy(alpha = 0.24f),
            rimShade = Color.White.copy(alpha = 0.31f),
            rimWidth = 1.dp,
            edgeGlowTop = Color.White.copy(alpha = 0.042f),
            edgeGlowBottom = Color.White.copy(alpha = 0.052f),
            edgeGlowRadius = 8.dp,
            bottomGlow = Color.White.copy(alpha = 0.058f),
            bottomGlowRadius = 12.dp,
        )
    } else {
        CouiGlassStyle(
            material = CouiGlassMaterials.popup(dark = false),
            fallbackBackdrop = fallback,
            rimHighlight = Color.White.copy(alpha = 0.5f),
            rimShade = Color.White.copy(alpha = 0.5f),
            rimWidth = 1.dp,
            edgeGlowTop = Color.White.copy(alpha = 0.042f),
            edgeGlowBottom = Color.White.copy(alpha = 0.052f),
            edgeGlowRadius = 8.dp,
            bottomGlow = Color.White.copy(alpha = 0.058f),
            bottomGlowRadius = 12.dp,
        )
    }
}

/** 页面内容录进去的那张「照片」，玻璃表面从它上面取模糊源。 */
@Stable
internal class CouiBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var sourcePosition: Offset by mutableStateOf(Offset.Zero)
    internal var version: Int by mutableIntStateOf(0)

    /** 当前有多少个玻璃表面在用它：没有的话内容不必每帧多录一份。 */
    internal var consumers: Int by mutableIntStateOf(0)
    private var counter = 0

    internal fun markDirty() {
        counter += 1
        version = counter
    }
}

@Composable
internal fun rememberCouiBackdrop(): CouiBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { CouiBackdrop(layer) }
}

internal val LocalCouiBackdrop = compositionLocalOf<CouiBackdrop?> { null }

/** 把这块内容录进 [backdrop]（正常绘制照旧），玻璃表面要作为它的兄弟节点、并且画在它后面。 */
internal fun Modifier.couiBackdropSource(backdrop: CouiBackdrop): Modifier =
    this.then(CouiBackdropSourceElement(backdrop))

private data class CouiBackdropSourceElement(val backdrop: CouiBackdrop) :
    ModifierNodeElement<CouiBackdropSourceNode>() {
    override fun create() = CouiBackdropSourceNode(backdrop)

    override fun update(node: CouiBackdropSourceNode) {
        node.backdrop = backdrop
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "couiBackdropSource"
    }
}

private class CouiBackdropSourceNode(var backdrop: CouiBackdrop) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        backdrop.sourcePosition = coordinates.positionInRoot()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // 没有玻璃表面在用的时候不录，省掉每帧一次整屏绘制。
        if (backdrop.consumers <= 0) return
        backdrop.layer.record(IntSize(size.width.toInt(), size.height.toInt())) {
            this@draw.drawContent()
        }
        backdrop.markDirty()
    }
}

/** 把这一层变成玻璃表面：模糊背景的一份拷贝、过颜色层、按 [shape] 裁切，最后加描边与边缘光。 */
@Composable
internal fun Modifier.couiGlass(
    shape: Shape,
    style: CouiGlassStyle,
    backdrop: CouiBackdrop? = LocalCouiBackdrop.current,
): Modifier = this.then(CouiGlassElement(backdrop, shape, style))

private data class CouiGlassElement(
    val backdrop: CouiBackdrop?,
    val shape: Shape,
    val style: CouiGlassStyle,
) : ModifierNodeElement<CouiGlassNode>() {
    override fun create() = CouiGlassNode(backdrop, shape, style)

    override fun update(node: CouiGlassNode) {
        node.backdrop = backdrop
        node.shape = shape
        node.style = style
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "couiGlass"
    }
}

/** 从形状边缘渗进内部的光：形状外侧填一段竖向渐变、做高斯模糊、再裁回形状内。 */
private class CouiEdgeLight {
    private var layer: GraphicsLayer? = null
    private var lastSigma = -1f
    private var lastSize = IntSize.Zero
    private var lastKey: Any? = null
    private var lastShape: Shape? = null

    fun attach(context: androidx.compose.ui.graphics.GraphicsContext) {
        layer = context.createGraphicsLayer()
    }

    fun detach(context: androidx.compose.ui.graphics.GraphicsContext) {
        layer?.let { context.releaseGraphicsLayer(it) }
        layer = null
        lastSigma = -1f
        lastKey = null
    }

    fun draw(
        scope: ContentDrawScope,
        path: Path,
        shape: Shape,
        sigmaPx: Float,
        colors: List<Color>,
        positions: List<Float>,
    ) {
        val layer = layer ?: return
        with(scope) {
            val w = ceil(this.size.width).toInt()
            val h = ceil(this.size.height).toInt()
            if (w <= 0 || h <= 0 || sigmaPx <= 0f) return
            val pad = ceil(sigmaPx * 3f).toInt() + 2
            val newSize = IntSize(w, h)
            val newKey = colors to positions
            if (sigmaPx != lastSigma || newSize != lastSize || newKey != lastKey || shape != lastShape) {
                if (sigmaPx != lastSigma) {
                    layer.renderEffect = BlurEffect(sigmaPx, sigmaPx, TileMode.Decal)
                }
                layer.record(IntSize(w + 2 * pad, h + 2 * pad)) {
                    translate(pad.toFloat(), pad.toFloat()) {
                        val outside = Path().apply {
                            fillType = PathFillType.EvenOdd
                            addRect(Rect(-pad * 2f, -pad * 2f, w + pad * 2f, h + pad * 2f))
                            addPath(path)
                        }
                        drawPath(
                            outside,
                            Brush.verticalGradient(
                                colorStops = positions.indices.map { positions[it] to colors[it] }.toTypedArray(),
                                startY = 0f,
                                endY = h.toFloat(),
                            ),
                        )
                    }
                }
                lastSigma = sigmaPx
                lastSize = newSize
                lastKey = newKey
                lastShape = shape
            }
            clipPath(path) {
                translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(layer) }
            }
        }
    }
}

private class CouiGlassNode(
    var backdrop: CouiBackdrop?,
    var shape: Shape,
    var style: CouiGlassStyle,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var blurLayer: GraphicsLayer? = null
    private val edgeLight = CouiEdgeLight()
    private val bottomLight = CouiEdgeLight()
    private var appliedKey = Long.MIN_VALUE
    private var position = Offset.Zero

    override fun onAttach() {
        val context = requireGraphicsContext()
        blurLayer = context.createGraphicsLayer()
        edgeLight.attach(context)
        bottomLight.attach(context)
        backdrop?.let { it.consumers += 1 }
    }

    override fun onDetach() {
        val context = requireGraphicsContext()
        blurLayer?.let { context.releaseGraphicsLayer(it) }
        edgeLight.detach(context)
        bottomLight.detach(context)
        blurLayer = null
        appliedKey = Long.MIN_VALUE
        backdrop?.let { if (it.consumers > 0) it.consumers -= 1 }
    }

    private fun ContentDrawScope.drawEdgeGlow(path: Path, st: CouiGlassStyle) {
        val top = st.edgeGlowTop
        val bottom = st.edgeGlowBottom
        if (top.alpha > 0f || bottom.alpha > 0f) {
            val sides = androidx.compose.ui.graphics.lerp(top, bottom, 0.15f)
            edgeLight.draw(this, path, shape, st.edgeGlowRadius.toPx(), listOf(top, sides, bottom), listOf(0f, 0.55f, 1f))
        }
        if (st.bottomGlow.alpha > 0f) {
            val clear = st.bottomGlow.copy(alpha = 0f)
            bottomLight.draw(this, path, shape, st.bottomGlowRadius.toPx(), listOf(clear, clear, st.bottomGlow), listOf(0f, 0.6f, 1f))
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val p = coordinates.positionInRoot()
        if (p != position) {
            position = p
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = outline.toGlassPath()
        val st = style
        val material = st.material
        val b = backdrop
        val layer = blurLayer

        if (b != null && layer != null && material != null) {
            // 读一次 version，建立对内容重绘的依赖。
            @Suppress("UNUSED_VARIABLE") val version = b.version
            val blurPx = material.blur.toPx()
            val key = material.effectKey(requireDensity().density)
            if (key != appliedKey) {
                layer.renderEffect = material.buildRenderEffect(blurPx)
                appliedKey = key
            }
            val w = ceil(size.width).toInt()
            val h = ceil(size.height).toInt()
            val sourceOrigin = position - b.sourcePosition
            val pad = if (material.sampleOutside) ceil(blurPx * 3f).toInt() else 0
            layer.record(IntSize(w + 2 * pad, h + 2 * pad)) {
                translate(left = pad - sourceOrigin.x, top = pad - sourceOrigin.y) {
                    drawLayer(b.layer)
                }
            }
            clipPath(path) {
                translate(left = -pad.toFloat(), top = -pad.toFloat()) {
                    drawLayer(layer)
                }
            }
        } else if (material != null) {
            drawOutline(outline, color = material.over(st.fallbackBackdrop))
        }

        drawEdgeGlow(path, st)

        val rimW = st.rimWidth.toPx()
        if (rimW > 0f && (st.rimHighlight.alpha > 0f || st.rimShade.alpha > 0f)) {
            clipPath(path) {
                drawOutline(
                    outline,
                    brush = Brush.verticalGradient(
                        0f to st.rimHighlight,
                        0.3f to st.rimHighlight.copy(alpha = 0f),
                        0.7f to st.rimShade.copy(alpha = 0f),
                        1f to st.rimShade,
                    ),
                    style = Stroke(rimW * 2f),
                )
            }
        }

        drawContent()
    }
}

private fun Outline.toGlassPath(): Path = when (this) {
    is Outline.Generic -> path
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
}
