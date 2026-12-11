package io.github.mangi.flymefreeform.ui

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.gesture.CornerSide
import io.github.mangi.flymefreeform.gesture.CornerTriggerRegion
import io.github.mangi.flymefreeform.gesture.GesturePoint
import io.github.mangi.flymefreeform.gesture.RadialLayout
import io.github.mangi.flymefreeform.gesture.TriggerHitZone
import io.github.mangi.flymefreeform.ui.coui.CouiCardSpacing
import io.github.mangi.flymefreeform.ui.coui.CouiScreenMargin
import io.github.mangi.flymefreeform.window.MoreSlotVisuals
import io.github.mangi.flymefreeform.window.RadialVisualMetrics
import io.github.mangi.flymefreeform.window.decodeMoreCustomImage
import io.github.mangi.flymefreeform.window.drawRadialMenuItems
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * @author bomo 扇形菜单模拟器（2026-12-12 用户口径再收紧为「完全一比一复制真机」）。
 *
 * 画的是「这台手机整块屏幕」，不是示意图：
 * - 画布比例 = 真机屏幕 px 比例，所有几何按真机 px 计算后整体等比缩印，
 *   所以半径百分比、图标直径、外/内圈间距、末端「全部」位置与真机一致；
 * - 屏幕四角按真机屏幕圆角裁切（模板里的圆角矩形），不出现「悬浮在半空的矩形」；
 * - 左右两个角的触发热区都画出来，形状跟随设置（扇形 / 三角形），
 *   该角手势关闭就画成灰虚线并在点按时提示；
 * - 手势状态机复用 [io.github.mangi.flymefreeform.gesture.CornerGestureEngine]：
 *   按下只「上膛」，往里滑过阈值才展开（修复「按住就直接呼出」）；
 * - 条目绘制与浮层共用 [drawRadialMenuItems]：以后改浮层，预览自动跟着变。
 *
 * 与真机唯一的差别：底色用主题反相（深色主题下用浅底），否则深底板上看不见深色图标。
 */

/**
 * 可见屏幕高度相对扇形半径的余量：外圈条目 + 选中圈放大（1.3×）都不会被上边缘切到，
 * 也不再像整屏那样留一大片空屏。
 */
private const val SIM_FAN_MARGIN_FRACTION = 0.16f

/**
 * @author bomo 模拟器入口：菜单页把它挂在顶栏（`topBarBottomContent`）或列表首位。
 * 自定义素材的解码收在这里，页面只传 settings；卡片页边距由卡片自己带，这里不补。
 */
@Composable
internal fun FanSimulatorHeader(settings: ModuleSettingsSnapshot) {
    FanSimulatorGroup(
        settings = settings,
        style = settings.moreButtonStyle,
        customImage = remember(settings.moreCustomImage) { decodeMoreCustomImage(settings.moreCustomImage) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun FanSimulatorGroup(
    settings: ModuleSettingsSnapshot,
    style: MoreButtonStyle,
    customImage: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()
    val screen = remember(context) { SimScreen.of(context) }
    val catalogSides =
        remember(
            settings.pinsSaved,
            settings.pinnedComponents,
            settings.innerPinsSaved,
            settings.innerPinnedComponents,
            settings.fillOuterWithRecent,
            settings.perSidePinsEnabled,
            settings.leftPinned,
            settings.rightPinned,
        ) {
            SimCatalogLoader.loadSides(context, settings)
        }
    val state =
        remember(settings, screen, catalogSides, touchSlop) {
            RadialMenuSimulatorState(
                settings = settings,
                screen = screen,
                catalogLeft = catalogSides.first,
                catalogRight = catalogSides.second,
                touchSlop = touchSlop,
                scope = scope,
            )
        }

    val accent = COUITheme.colorScheme.primary
    val backdrop = COUITheme.colorScheme.background.invertedForPreview()
    val squircle = isSquircleEnabled()
    val moreSlot =
        remember(style, customImage, squircle, settings.moreCustomScalePercent, settings.moreCustomCornerPercent) {
            MoreSlotVisuals(
                style = style,
                plateColor = Color.White,
                custom = customImage,
                customScalePercent = settings.moreCustomScalePercent,
                customCornerPercent = settings.moreCustomCornerPercent,
                customAlphaPercent = settings.moreCustomAlphaPercent,
                squircleEnabled = squircle,
            )
        }
    val ringColor = remember(settings.selectionRingColorArgb) { resolveRingColor(settings.selectionRingColorArgb) }
    var armedHint by remember { mutableStateOf(false) }

    val hint =
        when {
            state.blockedSide != null -> stringResource(R.string.module_io_fan_sim_hint_disabled)
            state.moreHintVisible -> stringResource(R.string.module_io_fan_sim_hint_more)
            state.launchedLabel != null ->
                stringResource(R.string.module_io_fan_sim_hint_launch, state.launchedLabel.orEmpty())
            state.phase == SimPhase.Armed -> stringResource(R.string.module_io_fan_sim_hint_arming)
            state.phase == SimPhase.Opening || state.phase == SimPhase.Hover ->
                stringResource(R.string.module_io_fan_sim_hint_hover)
            state.phase == SimPhase.Closing -> stringResource(R.string.module_io_fan_sim_hint_dismiss)
            else ->
                if (state.side == CornerSide.Left) {
                    stringResource(R.string.module_io_fan_sim_hint_idle_left)
                } else {
                    stringResource(R.string.module_io_fan_sim_hint_idle_right)
                }
        }

    // @author bomo 预览套一张真正的 COUI 卡：页边距 / 圆角 / 底色与下面的设置卡同一套，
    // 卡片以外露出页面底色，不再是一层白底横跨整屏；画布宽度跟着卡片内部宽度走，卡里不留一片死白。
    Column(modifier = modifier.fillMaxWidth()) {
        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiScreenMargin)
                    .padding(bottom = CouiCardSpacing),
            insideMargin = PaddingValues(0.dp),
            colors = CardDefaults.defaultColors(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.module_io_fan_sim_title),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
                )
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val canvasWidth = maxWidth
                    // @author bomo 画布高度跟着扇形半径走，不再固定占满一块大屏：
                    // 只保留「扇形最大半径 + 选中圈余量」这一段屏幕，卡片里不留大片空白；
                    // 高度仍是真机比例换算（同一 scale），所以放大半径时扇形的相对大小照样看得出来。
                    val fanRadiusPx = state.metrics.radius
                    val visibleScreenPx = fanRadiusPx + fanRadiusPx * SIM_FAN_MARGIN_FRACTION
                    val canvasHeight = canvasWidth * (visibleScreenPx / screen.width) + SimBottomPad
                    val bottomPadPx = with(LocalDensity.current) { SimBottomPad.toPx() }
                    Box(
                        modifier = Modifier.width(canvasWidth).height(canvasHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(
                            modifier =
                                Modifier
                                    .width(canvasWidth)
                                    .height(canvasHeight)
                                    .clipToBounds()
                                    .pointerInput(state) {
                                        val scale = size.width / screen.width
                                        // @author bomo 画布底部留 `SimBottomPad` 的「屏幕外余量」：
                                        // 屏幕底边对齐到 canvas 高度 - 余量，末端「全部」槽不会被画布边缘切掉。
                                        val cropTop = screen.height + bottomPadPx / scale - size.height / scale
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val sx = down.position.x / scale
                                            val sy = cropTop + down.position.y / scale
                                            val inZone =
                                                CornerTriggerRegion.detectSide(
                                                    sx,
                                                    sy,
                                                    screen.width,
                                                    screen.height,
                                                    state.zone,
                                                    leftEnabled = true,
                                                    rightEnabled = true,
                                                ) != null
                                            state.onDown(sx, sy)
                                            if (state.phase ==
                                                SimPhase.Armed
                                            ) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                            // 热区外的按下不当手势：不消费事件，纵向拖动交给外层列表滚动。
                                            if (!inZone && state.phase == SimPhase.Idle) {
                                                return@awaitEachGesture
                                            }
                                            var lastX = sx
                                            var lastY = sy
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!change.pressed) break
                                                change.consume()
                                                lastX = change.position.x / scale
                                                lastY = cropTop + change.position.y / scale
                                                val wasArmed = state.phase == SimPhase.Armed
                                                state.onMove(lastX, lastY)
                                                if (wasArmed && state.phase == SimPhase.Opening) {
                                                    armedHint = true
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                            state.onUp(lastX, lastY)
                                            armedHint = false
                                            if (state.launchedLabel != null || state.moreHintVisible) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    },
                        ) {
                            // @author bomo 预览是「真机屏幕底部这一条」的等比缩印：
                            // 所有几何先按真机 px 算好，再统一 ×scale 搬到画布坐标，不依赖画布矩阵，
                            // 这样条目位置、尺寸、选中圈与真机同一份数值，只是分辨率不同。
                            val scale = size.width / screen.width
                            // 与手势换算同一份：屏幕底边落在 canvas 高度 - bottomPad 的位置。
                            val cropTop = screen.height + bottomPadPx / scale - size.height / scale

                            fun px(value: Float): Float = value * scale

                            fun canvasY(value: Float): Float = value * scale
                            val cornerRadius = px(screen.width * SCREEN_CORNER_RADIUS_FRACTION)
                            // 四角都收圆：下两角是真机屏幕底角，上两角是这张「预览卡」的边，
                            // 让它读起来是一张卡片而不是一块白墙。
                            val topRadius = cornerRadius * 0.42f
                            val screenPath =
                                Path().apply {
                                    addRoundRect(
                                        androidx.compose.ui.geometry.RoundRect(
                                            rect = Rect(0f, 0f, size.width, size.height),
                                            topLeft = CornerRadius(topRadius, topRadius),
                                            topRight = CornerRadius(topRadius, topRadius),
                                            bottomRight = CornerRadius(cornerRadius, cornerRadius),
                                            bottomLeft = CornerRadius(cornerRadius, cornerRadius),
                                        ),
                                    )
                                }
                            clipPath(screenPath) {
                                drawRect(color = backdrop, size = size)
                                drawTriggerZone(
                                    zone = state.zone,
                                    side = CornerSide.Left,
                                    enabled = state.leftEnabled,
                                    accent = accent,
                                    blockedSide = state.blockedSide,
                                    canvasWidth = size.width,
                                    canvasHeight = size.height,
                                    scale = scale,
                                )
                                drawTriggerZone(
                                    zone = state.zone,
                                    side = CornerSide.Right,
                                    enabled = state.rightEnabled,
                                    accent = accent,
                                    blockedSide = state.blockedSide,
                                    canvasWidth = size.width,
                                    canvasHeight = size.height,
                                    scale = scale,
                                )
                                if (state.isOpen) {
                                    val metrics = state.metrics.scaled(scale)
                                    val layout =
                                        state.layout.scaled(
                                            scale = scale,
                                            offsetY = canvasY(-cropTop),
                                        )
                                    drawRadialMenuItems(
                                        metrics = metrics,
                                        layout = layout,
                                        motion = state.motion(),
                                        contentAlpha = state.motion().contentAlpha,
                                        contentScale = 1f,
                                        itemRings = state.ringProgress(),
                                        selectedIndex = state.selectedIndex,
                                        selectionRingWidthScale = state.selectionRingWidthScale,
                                        selectionRingColor = ringColor,
                                        moreSlot = moreSlot,
                                        outerCount = state.catalog.outer.size,
                                        targetAt = state::targetAt,
                                        spinEnabled = state.spinEnabled,
                                        hoverPulse = state.hoverPulse,
                                        depthScaleAt = state::depthScaleAt,
                                        imageAt = { index ->
                                            state.catalog.outer.getOrNull(index)?.icon
                                                ?: state.catalog.inner.getOrNull(index - state.catalog.outer.size)?.icon
                                        },
                                    )
                                }
                            }
                            // 屏幕外框：圆角描边让「这是手机屏幕」更明确。
                            drawPath(
                                path = screenPath,
                                color = accent.copy(alpha = 0.18f),
                                style = Stroke(width = 3f),
                            )
                        }
                        if (state.morePanelOpen) {
                            // @author bomo 末端「全部」槽点开后的面板：真机是独立的 MorePanel 窗口，
                            // 预览里用同一批已固定应用铺成网格，点图标等价于「从全部面板启动」。
                            SimMorePanel(
                                apps = state.allApps,
                                canvasWidth = canvasWidth,
                                canvasHeight = canvasHeight,
                                onSelect = state::launchFromMorePanel,
                                onDismiss = state::closeMorePanel,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = hint,
                        style = COUITheme.textStyles.bodyS,
                        color = if (armedHint) accent else COUITheme.colorScheme.labelSecondary,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!state.catalog.recentsAvailable && !state.catalog.fromDevice) {
                    Text(
                        text = stringResource(R.string.module_io_fan_sim_hint_recents_missing),
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelTertiary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** 真机四角圆角占屏宽的比例（ColorOS 机型约 3%–5%，取中间值做视觉近似）。 */
private const val SCREEN_CORNER_RADIUS_FRACTION = 0.045f

/** 画布底部预留的「屏幕外余量」：保证末端「全部」槽与选中圈不会被画布边缘切掉。 */
private val SimBottomPad = 16.dp

/** 「全部应用」面板的列数。 */
private const val MORE_PANEL_COLUMNS = 4

/**
 * @author bomo 预览里的「全部应用」面板（真机是独立 MorePanel 窗口）。
 * 只做「能看见、能点」的最小复刻：半透明遮罩 + 圆角卡片 + 图标网格，点图标即启动。
 */
@Composable
private fun SimMorePanel(
    apps: List<SimApp>,
    canvasWidth: Dp,
    canvasHeight: Dp,
    onSelect: (SimApp) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .width(canvasWidth)
                .height(canvasHeight)
                .clickable { onDismiss() },
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f)))
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.92f)
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 10.dp)
                    .padding(bottom = SimBottomPad)
                    .clip(RoundedCornerShape(20.dp))
                    .background(COUITheme.colorScheme.backgroundWithCard)
                    .clickable { }
                    .padding(14.dp),
        ) {
            Text(
                text = stringResource(R.string.module_io_fan_sim_more_panel_title),
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelPrimary,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                apps.chunked(MORE_PANEL_COLUMNS).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        row.forEach { app ->
                            Column(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clickable { onSelect(app) }
                                        .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = app.label,
                                    modifier =
                                        Modifier
                                            .width(36.dp)
                                            .height(36.dp)
                                            .clip(CircleShape),
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = app.label,
                                    style = COUITheme.textStyles.bodyS,
                                    color = COUITheme.colorScheme.labelSecondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(MORE_PANEL_COLUMNS - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** 真机尺度 → 画布尺度的几何换算（预览专用，不动业务层）。 */
private fun RadialVisualMetrics.scaled(scale: Float): RadialVisualMetrics =
    copy(
        radius = radius * scale,
        plateDiameter = plateDiameter * scale,
        iconDiameter = iconDiameter * scale,
        selectionEnterRadius = selectionEnterRadius * scale,
        selectionKeepRadius = selectionKeepRadius * scale,
        itemPadding = itemPadding * scale,
        pixelsPerBaseDp = pixelsPerBaseDp * scale,
        innerRadius = innerRadius * scale,
        innerIconDiameter = innerIconDiameter * scale,
    )

private fun RadialLayout.scaled(
    scale: Float,
    offsetY: Float,
): RadialLayout =
    RadialLayout(
        side = side,
        origin = GesturePoint(origin.x * scale, origin.y * scale + offsetY),
        radius = radius * scale,
        itemCenters = itemCenters.map { GesturePoint(it.x * scale, it.y * scale + offsetY) },
    )

/** 热区：扇形画四分之一圆弧，三角形画三角斜边；关闭的一侧统一灰色虚线。 */
private fun DrawScope.drawTriggerZone(
    zone: TriggerHitZone,
    side: CornerSide,
    enabled: Boolean,
    accent: Color,
    blockedSide: CornerSide?,
    canvasWidth: Float,
    canvasHeight: Float,
    scale: Float,
) {
    val color =
        when {
            blockedSide == side -> accent.copy(alpha = 0.35f)
            enabled -> accent.copy(alpha = 0.55f)
            else -> Color.Gray.copy(alpha = 0.45f)
        }
    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
    val stroke = Stroke(width = 3f, pathEffect = if (enabled) null else dash)
    val cornerX = if (side == CornerSide.Left) 0f else canvasWidth
    if (zone.shape == TriggerShape.Sector) {
        val r = zone.radiusPx * scale
        drawArc(
            color = color,
            startAngle = if (side == CornerSide.Left) 270f else 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(cornerX - r, canvasHeight - r),
            size = Size(r * 2f, r * 2f),
            style = stroke,
        )
    } else {
        val horizontal = zone.horizontalPx * scale
        val vertical = zone.verticalPx * scale
        val path =
            Path().apply {
                moveTo(cornerX, canvasHeight)
                lineTo(cornerX + if (side == CornerSide.Left) horizontal else -horizontal, canvasHeight)
                lineTo(cornerX, canvasHeight - vertical)
                close()
            }
        drawPath(path = path, color = color, style = stroke)
    }
}

/** 选中圈颜色：与浮层同口径（跟随时取系统强调蓝，兜底同常量）。 */
private fun resolveRingColor(argb: Int): Color {
    if (argb != ModulePreferences.SELECTION_RING_COLOR_SYSTEM) return Color(argb)
    val resources = Resources.getSystem()
    val id = resources.getIdentifier("system_accent1_500", "color", "android")
    if (id == 0) return Color(0xFF0A84FF)
    return runCatching { Color(resources.getColor(id, null)) }.getOrDefault(Color(0xFF0A84FF))
}

/** 预览用反相底色：深色主题下换成浅底，避免深底板上的深色图标看不见。 */
private fun Color.invertedForPreview(): Color {
    val luminance = 0.299f * red + 0.587f * green + 0.114f * blue
    return if (luminance > 0.5f) Color(0xFF101418) else Color(0xFFF2F4F7)
}
