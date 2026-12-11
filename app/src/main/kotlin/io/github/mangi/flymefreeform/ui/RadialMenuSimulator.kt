package io.github.mangi.flymefreeform.ui

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.mangi.flymefreeform.apps.AppSelectionPolicy
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.RadialIconCache
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.ToolCatalogCodec
import io.github.mangi.flymefreeform.gesture.AdaptiveCornerGestureConfig
import io.github.mangi.flymefreeform.gesture.CornerGestureEngine
import io.github.mangi.flymefreeform.gesture.CornerSide
import io.github.mangi.flymefreeform.gesture.CornerTriggerRegion
import io.github.mangi.flymefreeform.gesture.GestureAction
import io.github.mangi.flymefreeform.gesture.GesturePoint
import io.github.mangi.flymefreeform.gesture.RadialGeometry
import io.github.mangi.flymefreeform.gesture.RadialLayout
import io.github.mangi.flymefreeform.gesture.TriggerHitZone
import io.github.mangi.flymefreeform.window.CornerRadialOverlayView
import io.github.mangi.flymefreeform.window.OverlaySafeInsets
import io.github.mangi.flymefreeform.window.RadialEntryMotion
import io.github.mangi.flymefreeform.window.RadialEntryVisuals
import io.github.mangi.flymefreeform.window.RadialIconGeometry
import io.github.mangi.flymefreeform.window.RadialVisualMetrics
import io.github.mangi.flymefreeform.window.radial.InnerSpinMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * @author bomo 「菜单」页扇形模拟器的状态与几何。
 *
 * 目标用户原话是「完全一比一复制原扇形菜单的实现」。所以这一层不自己造一套视觉：
 * - 手势判定直接跑真机的 [CornerGestureEngine] + [AdaptiveCornerGestureConfig]：
 *   按下只 Armed，往里滑过阈值才 Activate —— 不再「按住就展开」；
 * - 热区直接由 [CornerTriggerRegion.of] 按同一份设置算，左右角开关分别参与命中；
 * - 半径 / 内圈半径 / 图标直径来自 [RadialIconGeometry.fit]，和浮层同一公式；
 * - 外/内圈中心分别用 [RadialGeometry.layout] / `layoutInner`，悬停滚轮用 [InnerSpinMath]；
 * - 条目绘制交给 `window/RadialItemRender.kt`（浮层也用同一个入口）。
 *
 * 只有「取应用列表」和「点条目后真的启动」是 App 侧自己的事：预览里不真的拉起别的 App，
 * 只把「会启动谁」显示出来；「全部」面板不在预览范围内，改为提示。
 */

/** 预览里的手机屏幕尺寸（px，含状态栏与导航），用来把真机坐标等比映射到画布。 */
internal data class SimScreen(
    val width: Float,
    val height: Float,
    val density: Float,
) {
    companion object {
        fun of(context: Context): SimScreen {
            val density = context.resources.displayMetrics.density
            val metrics =
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
                    } else {
                        null
                    }
                }.getOrNull()
            val width =
                metrics?.width()?.toFloat() ?: context.resources.displayMetrics.widthPixels
                    .toFloat()
            val height =
                metrics?.height()?.toFloat() ?: context.resources.displayMetrics.heightPixels
                    .toFloat()
            return SimScreen(width = width, height = height, density = density)
        }
    }
}

internal data class SimApp(
    val component: ComponentName,
    val label: String,
    val icon: ImageBitmap,
)

/**
 * 预览用的扇形目录：外圈 / 内圈分别成表，和真机 `AppCatalogSnapshot` 同一划分口径。
 *
 * @param recentsAvailable 本次是否真的读到了最近任务。读不到（App 进程通常没有 GET_TASKS）
 *   时外圈只用固定项补齐，界面需要把这件事说清楚，不能假装「最近任务」在。
 */
internal data class SimCatalog(
    val outer: List<SimApp>,
    val inner: List<SimApp>,
    val recentsAvailable: Boolean,
    /** 清单来自 system_server 实时下发的真机副本（预览与浮层完全同一份）。 */
    val fromDevice: Boolean = false,
) {
    val total: Int get() = outer.size + inner.size

    companion object {
        val Empty = SimCatalog(emptyList(), emptyList(), false)
    }
}

internal object SimCatalogLoader {
    private const val ICON_BITMAP_SIDE = 96
    private const val RECENT_LIMIT = 20

    /** @author bomo 分侧段标记，与 framework 侧 `RadialCatalogRelay` 一致。 */
    private const val SECTION_LEFT = "@L"
    private const val SECTION_RIGHT = "@R"

    /**
     * @author bomo 一次读出左右两套清单：预览按住哪个角就显示哪一套，
     * 与真机浮层完全同源（真机清单带 `@L`/`@R` 段，老格式只有共享那一套）。
     */
    fun loadSides(
        context: Context,
        settings: ModuleSettingsSnapshot,
    ): Pair<SimCatalog, SimCatalog> {
        val sections = readDeviceSections(context)
        if (sections != null) {
            val left = sections.toCatalog(context, if (settings.perSidePinsEnabled) SECTION_LEFT else "")
            val right = sections.toCatalog(context, if (settings.perSidePinsEnabled) SECTION_RIGHT else "")
            if (left != null || right != null) {
                val shared = sections.toCatalog(context, "")
                return (left ?: shared ?: SimCatalog.Empty) to
                    (right ?: shared ?: SimCatalog.Empty)
            }
        }
        return localCatalog(context, settings, left = true) to
            localCatalog(context, settings, left = false)
    }

    /** @author bomo 按设置本地重建（读不到真机清单时的兜底），口径与真机一致。 */
    private fun localCatalog(
        context: Context,
        settings: ModuleSettingsSnapshot,
        left: Boolean,
    ): SimCatalog {
        val packageManager = context.packageManager
        val recent = recentComponents(context)
        val outerSaved = settings.outerPinsSavedFor(left)
        val innerSaved = settings.innerPinsSavedFor(left)
        val all = if (outerSaved) emptyList() else launchableComponents(context, packageManager)
        // 预览只吃设置里的参数：外圈 = 固定项，内圈 = 内圈固定项，
        // 不掺「最近使用 / 全量」补齐 —— 补齐是 system_server 用自己那份最近任务做的，
        // App 进程拿不到同一份数据，掺进来只会让预览和设置页、和真机都对不上。
        val selection =
            if (outerSaved) {
                val outer =
                    settings.outerPinsFor(left).distinct().take(ModulePreferences.OUTER_PINNED_APPS)
                val inner = settings.innerPinsFor(left).distinct()
                (outer + inner).distinct() to outer.size
            } else if (!innerSaved) {
                // 未保存固定项时真机按「最近 + 全量」铺满整圈，内圈为空。
                val items =
                    AppSelectionPolicy.radialItems(
                        pinsSaved = false,
                        availablePins = emptyList(),
                        recent = recent,
                        all = all,
                        identity = { it },
                        limit = ModulePreferences.MAX_PINNED_APPS,
                    )
                items to items.size
            } else {
                val inner = settings.innerPinsFor(left).distinct()
                inner to 0
            }
        val (items, outerCount) = selection
        val outer = items.take(outerCount).mapNotNull { app(context, packageManager, it) }
        val inner = items.drop(outerCount).mapNotNull { app(context, packageManager, it) }
        return SimCatalog(outer = outer, inner = inner, recentsAvailable = false)
    }

    /**
     * 真机清单：system_server 每次目录刷新都会把**浮层实际渲染的那份**
     * （外圈数 + 组件/名称）写进 `Settings.Global`，预览直接照它铺，不再自己按设置重建。
     * 首段是共享清单；分侧开启时后面还有 `@L` / `@R` 两段。
     */
    private fun readDeviceSections(context: Context): DeviceSections? {
        val raw = SharedSettings.readRadialCatalog(context)?.takeIf { it.isNotBlank() } ?: return null
        val builder = LinkedHashMap<String, Pair<Int, List<CatalogLine>>>()
        var section = ""
        var pendingOuter: Int? = null
        var entries = ArrayList<CatalogLine>()
        fun flush() {
            val outer = pendingOuter ?: return
            builder[section] = outer to entries.toList()
        }
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            if (trimmed == SECTION_LEFT || trimmed == SECTION_RIGHT) {
                flush()
                section = trimmed
                pendingOuter = null
                entries = ArrayList()
                return@forEach
            }
            val outer = trimmed.toIntOrNull()
            if (outer != null && pendingOuter == null && entries.isEmpty()) {
                pendingOuter = outer
                return@forEach
            }
            val parts = line.split('\t')
            ComponentName.unflattenFromString(parts[0])?.let { component ->
                entries += CatalogLine(component, parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() })
            }
        }
        flush()
        return if (builder.isEmpty()) null else DeviceSections(builder)
    }

    private fun DeviceSections.toCatalog(
        context: Context,
        section: String,
    ): SimCatalog? {
        val (outerCount, lines) = map[section] ?: return null
        if (lines.isEmpty()) return null
        val packageManager = context.packageManager
        val deviceIcons = deviceIcons(context)
        val entries =
            lines.mapNotNull { line ->
                app(
                    context = context,
                    packageManager = packageManager,
                    component = line.component,
                    labelOverride = line.label,
                    iconOverride = deviceIcons[line.component.flattenToString()],
                )
            }
        Log.i(
            "RadialSim",
            "catalog=DEVICE section=${section.ifEmpty { "shared" }} outer=$outerCount " +
                "entries=${entries.size} icons=${deviceIcons.size}",
        )
        if (entries.isEmpty()) return null
        val outer = entries.take(outerCount.coerceIn(0, entries.size))
        return SimCatalog(
            outer = outer,
            inner = entries.drop(outer.size),
            recentsAvailable = false,
            fromDevice = true,
        )
    }

    /** @author bomo 真机清单里的一行：组件 + 名称（名称可缺省）。 */
    private class CatalogLine(
        val component: ComponentName,
        val label: String?,
    )

    /** @author bomo 真机清单文本解析结果：段标记 → (外圈数, 行列表)。 */
    private class DeviceSections(
        val map: Map<String, Pair<Int, List<CatalogLine>>>,
    )

    /**
     * 真机图标副本（system_server 广播、App 落盘）：72px WEBP，按 `flatten 组件` 索引。
     * 换机器 / 换系统版本时图标不依赖本机 `PackageManager`，预览照样能画出同一套。
     */
    private fun deviceIcons(context: Context): Map<String, ImageBitmap> {
        val catalog = RadialIconCache.read(context) ?: return emptyMap()
        return ToolCatalogCodec
            .decode(catalog)
            .mapNotNull { record ->
                val bytes = record.iconPng ?: return@mapNotNull null
                val bitmap =
                    runCatching {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }.getOrNull() ?: return@mapNotNull null
                record.alias to bitmap.asImageBitmap()
            }.toMap()
    }

    private fun app(
        context: Context,
        packageManager: PackageManager,
        component: ComponentName,
        labelOverride: String? = null,
        iconOverride: ImageBitmap? = null,
    ): SimApp? {
        val icon: Drawable? =
            runCatching {
                packageManager.getActivityIcon(component)
            }.getOrElse {
                runCatching { packageManager.getApplicationIcon(component.packageName) }.getOrNull()
            }
        val label =
            labelOverride
                ?.takeIf { it.isNotBlank() }
                ?: runCatching {
                    packageManager
                        .getActivityInfo(component, 0)
                        .loadLabel(packageManager)
                        .toString()
                }.getOrElse { component.packageName }
        // 图标优先级：真机下发的那枚（同一套外观）> 本机 PackageManager > 中性占位圆。
        val resized =
            runCatching { icon?.toBitmap(ICON_BITMAP_SIDE, ICON_BITMAP_SIDE) }.getOrNull()
        val drawn = iconOverride ?: resized?.asImageBitmap()
        return SimApp(
            component = component,
            label = label,
            icon = drawn ?: placeholderIcon().asImageBitmap(),
        )
    }

    private fun placeholderIcon(): Bitmap {
        val side = ICON_BITMAP_SIDE
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawCircle(
            side / 2f,
            side / 2f,
            side / 2f,
            Paint().apply { color = Color.argb(255, 232, 232, 232) },
        )
        return bitmap
    }

    /** 桌面可见的应用（与 launcher 用同一个查询，结果最接近真机）。 */
    private fun launchableComponents(
        context: Context,
        packageManager: PackageManager,
    ): List<ComponentName> {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val fromLauncher =
            runCatching {
                launcherApps
                    ?.getActivityList(null, Process.myUserHandle())
                    ?.map { it.componentName }
            }.getOrNull()
        if (!fromLauncher.isNullOrEmpty()) return fromLauncher.distinct()

        val intent =
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)

        @Suppress("DEPRECATION")
        val activities = packageManager.queryIntentActivities(intent, 0)
        return activities
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .distinct()
            .sortedBy { component ->
                runCatching {
                    packageManager
                        .getApplicationLabel(packageManager.getApplicationInfo(component.packageName, 0))
                        .toString()
                }.getOrDefault(component.packageName)
            }
    }

    /**
     * 最近任务：优先用 system_server 写进 `Settings.Global` 的那份真实最近列表
     * （[SharedSettings.readRecentFreeform]，和真机浮层补齐外圈用的是同一份数据）；
     * App 进程自己 `getRecentTasks` 没有 GET_TASKS 权限，必然抛 SecurityException，
     * 只有共享通道读不到时才退回它（此时列表为空，外圈回落到全量）。
     */
    private fun recentComponents(context: Context): List<ComponentName> {
        val shared = SharedSettings.readRecentFreeform(context)
        if (shared.isNotEmpty()) return shared
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return runCatching {
            @Suppress("DEPRECATION")
            activityManager
                .getRecentTasks(RECENT_LIMIT, ActivityManager.RECENT_WITH_EXCLUDED)
                .mapNotNull { it.topActivity }
        }.getOrDefault(emptyList())
    }
}

/** 模拟器状态：空闲 / 已按下未滑出阈值 / 展开中 / 稳定悬停 / 收起中。 */
internal enum class SimPhase {
    Idle,
    Armed,
    Opening,
    Hover,
    Closing,
}

/**
 * @param touchSlop 视图的 `scaledTouchSlop`（px）；阈值公式与真机共用，必须传真值。
 */
internal class RadialMenuSimulatorState(
    val settings: ModuleSettingsSnapshot,
    val screen: SimScreen,
    private val catalogLeft: SimCatalog,
    private val catalogRight: SimCatalog,
    touchSlop: Float,
    private val scope: CoroutineScope,
) {
    /** @author bomo 当前这次呼出用的是哪个角的清单（分侧时两套不同，关闭时两套相同）。 */
    val catalog: SimCatalog
        get() = if (side == CornerSide.Left) catalogLeft else catalogRight

    val leftEnabled: Boolean = settings.leftCornerEnabled
    val rightEnabled: Boolean = settings.rightCornerEnabled
    val zone: TriggerHitZone = CornerTriggerRegion.of(settings, screen.density)

    private val engine = CornerGestureEngine()
    private val config =
        AdaptiveCornerGestureConfig.create(
            displayWidth = screen.width,
            displayHeight = screen.height,
            touchSlop = touchSlop,
            density = screen.density,
            triggerZone = zone,
            leftEnabled = leftEnabled,
            rightEnabled = rightEnabled,
        )

    private val radiusScale =
        (settings.radialRadiusPercent / 100f)
            .coerceIn(CornerRadialOverlayView.RADIAL_RADIUS_SCALE_MIN, CornerRadialOverlayView.RADIAL_RADIUS_SCALE_MAX)

    val selectionRingWidthScale: Float =
        (settings.selectionRingWidthPercent / 100f)
            .coerceIn(
                CornerRadialOverlayView.SELECTION_RING_WIDTH_SCALE_MIN,
                CornerRadialOverlayView.SELECTION_RING_WIDTH_SCALE_MAX,
            )

    /** @author bomo 几何按角缓存：两套清单条目数可能不同，半径与弧长跟着变。 */
    private val metricsBySide = HashMap<Boolean, RadialVisualMetrics>()

    val metrics: RadialVisualMetrics
        get() =
            metricsBySide.getOrPut(side == CornerSide.Left) {
                RadialIconGeometry.fit(
                    width = screen.width,
                    height = screen.height,
                    density = screen.density,
                    safeInsets = OverlaySafeInsets(),
                    itemCount = catalog.outer.size + 1,
                    innerCount = catalog.inner.size.coerceAtMost(CornerRadialOverlayView.INNER_SPIN_MAX_SLOTS),
                    radiusScale = radiusScale,
                )
            }

    var phase by mutableStateOf(SimPhase.Idle)
        private set
    var side by mutableStateOf(CornerSide.Left)
        private set
    var selectedIndex by mutableIntStateOf(-1)
        private set

    /** 点在了热区上、但该角手势是关的：界面据此提示。 */
    var blockedSide by mutableStateOf<CornerSide?>(null)
        private set
    var launchedLabel by mutableStateOf<String?>(null)
        private set
    var moreHintVisible by mutableStateOf(false)
        private set

    /** 悬停进入提示的呼吸脉动（0..[CornerRadialOverlayView.HOVER_HINT_PULSE_AMPLITUDE]）。 */
    var hoverPulse by mutableFloatStateOf(0f)
        private set

    val entry = Animatable(0f)
    val exit = Animatable(0f)

    var layout by mutableStateOf(RadialLayout(CornerSide.Left, GesturePoint(0f, 0f), 0f, emptyList()))
        private set

    private val rings = mutableMapOf<Int, Animatable<Float, AnimationVector1D>>()
    private var innerTargets: List<Int> = emptyList()
    private var innerAngleOffset = 0f
    private var spinVelocity = 0f
    private var hoverJob: Job? = null
    private var spinJob: Job? = null
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var spinDragging = false

    /** 和浮层一致：拖动判定用 view 的 scaledTouchSlop。 */
    private val touchSlopPx: Float = touchSlop

    /** 末端「全部」槽被点中后打开的「全部应用」面板（预览内的简化版，见 [allApps]）。 */
    var morePanelOpen by mutableStateOf(false)
        private set

    /** 「全部」面板里要展示的全部应用：外圈 + 内圈，顺序与真机面板同源（都是已固定项）。 */
    val allApps: List<SimApp>
        get() = catalog.outer + catalog.inner

    val spinEnabled: Boolean
        get() = phase == SimPhase.Hover && catalog.inner.size >= 2

    val isOpen: Boolean
        get() = phase != SimPhase.Idle

    init {
        refreshLayout()
    }

    /** 每个布局下标的选中圈进度，供 [io.github.mangi.flymefreeform.window.drawRadialMenuItems] 使用。 */
    fun ringProgress(): List<Animatable<Float, *>> =
        layout.itemCenters.indices.map { index -> rings.getOrPut(index) { Animatable(0f) } }

    /** 布局下标 → 应用下标；末端「全部」槽返回 null。 */
    fun targetAt(index: Int): Int? =
        when {
            index < catalog.outer.size -> index
            index == catalog.outer.size -> null
            else -> innerTargets.getOrNull(index - catalog.outer.size - 1)
        }

    fun depthScaleAt(innerOrdinal: Int): Float {
        if (!settings.innerSpinDepthEffect) return 1f
        return InnerSpinMath.depthScale(
            ordinal = innerOrdinal,
            count = innerTargets.size,
            amplitude = CornerRadialOverlayView.INNER_SPIN_DEPTH_AMPLITUDE,
        )
    }

    // ---------------------------------------------------------------- 手势

    fun onDown(
        x: Float,
        y: Float,
    ) {
        launchedLabel = null
        moreHintVisible = false
        moved = false
        downX = x
        downY = y
        when (phase) {
            SimPhase.Hover -> {
                spinDragging = false
                restartHoverTimer()
                updateSelection(x, y)
            }
            SimPhase.Idle -> {
                blockedSide =
                    CornerTriggerRegion
                        .detectSide(x, y, screen.width, screen.height, zone, leftEnabled = true, rightEnabled = true)
                        ?.takeIf { it == CornerSide.Left && !leftEnabled || it == CornerSide.Right && !rightEnabled }
                val detected =
                    CornerTriggerRegion.detectSide(x, y, screen.width, screen.height, zone, leftEnabled, rightEnabled)
                engine.down(0, x, y, config)
                if (detected != null) {
                    side = detected
                    phase = SimPhase.Armed
                }
            }
            else -> Unit
        }
    }

    fun onMove(
        x: Float,
        y: Float,
    ) {
        if (hypot(x - downX, y - downY) > 2f) moved = true
        when (phase) {
            SimPhase.Armed -> {
                when (val action = engine.move(0, 1, x, y, config)) {
                    is GestureAction.Activate -> {
                        side = action.side
                        beginOpen()
                        updateSelection(action.x, action.y)
                    }
                    is GestureAction.Cancel -> resetGesture()
                    else -> Unit
                }
            }
            SimPhase.Opening, SimPhase.Hover -> {
                if (spinEnabled && moved) {
                    spinOnMove(x, y)
                } else {
                    updateSelection(x, y)
                }
            }
            else -> Unit
        }
    }

    fun onUp(
        x: Float,
        y: Float,
    ) {
        when (phase) {
            SimPhase.Armed -> {
                engine.up(0)
                resetGesture()
            }
            SimPhase.Opening -> {
                engine.up(0)
                enterHover()
            }
            SimPhase.Hover -> {
                if (spinDragging) {
                    spinOnRelease()
                } else {
                    spinOnRelease()
                    commitSelection()
                }
            }
            else -> Unit
        }
    }

    private fun resetGesture() {
        phase = SimPhase.Idle
        selectedIndex = -1
        spinDragging = false
    }

    private fun beginOpen() {
        moreHintVisible = false
        phase = SimPhase.Opening
        spinJob?.cancel()
        hoverJob?.cancel()
        innerAngleOffset = 0f
        spinVelocity = 0f
        refreshLayout()
        scope.launch {
            entry.snapTo(0f)
            entry.animateTo(1f, tween(RadialEntryMotion.DURATION_MILLIS.toInt(), easing = LinearEasing))
            if (phase == SimPhase.Opening) enterHover()
        }
    }

    private fun enterHover() {
        if (phase != SimPhase.Hover) {
            phase = SimPhase.Hover
            selectedIndex = -1
            refreshLayout()
        }
        restartHoverTimer()
        if (hoverPulse <= 0f) {
            scope.launch {
                val pulse = Animatable(0f)
                pulse.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(360, easing = LinearEasing),
                ) {
                    hoverPulse =
                        CornerRadialOverlayView.HOVER_HINT_PULSE_AMPLITUDE * (1f - abs(2f * value - 1f))
                }
                hoverPulse = 0f
            }
        }
    }

    /** 悬停静止超时自动关闭（0 = 不自动关闭），和浮层 `hoverDismissTimeout` 同语义。 */
    private fun restartHoverTimer() {
        hoverJob?.cancel()
        val timeout = settings.hoverDismissTimeoutMs
        if (timeout <= 0) return
        hoverJob =
            scope.launch {
                delay(timeout.toLong())
                if (phase == SimPhase.Hover) close()
            }
    }

    fun close() {
        if (phase == SimPhase.Closing || phase == SimPhase.Idle) return
        hoverJob?.cancel()
        spinJob?.cancel()
        phase = SimPhase.Closing
        selectedIndex = -1
        scope.launch {
            exit.snapTo(0f)
            exit.animateTo(1f, tween(200, easing = LinearEasing))
            if (phase == SimPhase.Closing) {
                phase = SimPhase.Idle
                entry.snapTo(0f)
                exit.snapTo(0f)
                rings.values.forEach { ring -> scope.launch { ring.animateTo(0f, tween(120)) } }
            }
        }
    }

    /** 条目动效：展开中取入场曲线，收起中取退场曲线。 */
    fun motion(): RadialEntryVisuals {
        val entryValue = entry.value
        if (phase != SimPhase.Closing) return RadialEntryMotion.sample(entryValue)
        val dismiss =
            io.github.mangi.flymefreeform.window.RadialDismissMotion
                .sample(exit.value)
        return RadialEntryVisuals(
            contentAlpha = dismiss.contentAlpha,
            radialProgress = dismiss.radialProgress,
            horizontalOvershoot = dismiss.horizontalOvershoot,
            rotationDegrees = dismiss.rotationDegrees,
            iconScale = dismiss.iconScale,
        )
    }

    private fun updateSelection(
        x: Float,
        y: Float,
    ) {
        val previous = selectedIndex.takeIf { it >= 0 }
        val index =
            RadialGeometry.selection(
                layout = layout,
                x = x,
                y = y,
                previous = previous,
                enterRadius = metrics.selectionEnterRadius,
                keepRadius = metrics.selectionKeepRadius,
            ) ?: -1
        if (index == selectedIndex) return
        selectedIndex = index
        refreshRings()
    }

    private fun refreshRings() {
        layout.itemCenters.indices.forEach { index ->
            val ring = rings.getOrPut(index) { Animatable(0f) }
            val target = if (selectedIndex == index) 1f else 0f
            if (spinDragging && index >= catalog.outer.size + 1) return@forEach
            scope.launch { ring.animateTo(target, tween(RadialEntryMotion.SELECTION_DURATION_MILLIS.toInt())) }
        }
    }

    private fun commitSelection() {
        val index = selectedIndex
        if (index < 0) {
            close()
            return
        }
        val target = targetAt(index)
        if (target == null) {
            // @author bomo 与浮层 finishInnerSpinGesture 同分支：点中「全部」槽 = 请求打开全部面板。
            moreHintVisible = true
            morePanelOpen = true
            close()
            return
        }
        val app = catalog.outer.getOrNull(target) ?: catalog.inner.getOrNull(target - catalog.outer.size)
        launchedLabel = app?.label
        close()
    }

    /** 「全部应用」面板里点中某个应用：直接给出「会启动谁」，并关掉面板。 */
    fun launchFromMorePanel(app: SimApp) {
        morePanelOpen = false
        moreHintVisible = false
        launchedLabel = app.label
    }

    fun closeMorePanel() {
        morePanelOpen = false
        moreHintVisible = false
    }

    // ---------------------------------------------------------- 内圈滚轮

    private fun spinOnMove(
        x: Float,
        y: Float,
    ) {
        if (!spinDragging) {
            // 和浮层 handleInnerSpinDrag 同一个判据：位移超过 view 的 scaledTouchSlop 才算拖动。
            if (hypot(x - downX, y - downY) > touchSlopPx) {
                spinDragging = true
                selectedIndex = -1
                refreshRings()
                spinLastAngle = Float.NaN
                spinLastTimeMillis = SystemClock.uptimeMillis()
            } else {
                updateSelection(x, y)
                return
            }
        }
        val origin = layout.origin
        val previousAngle = atan2(y - origin.y, x - origin.x)
        if (spinLastAngle.isNaN()) {
            spinLastAngle = previousAngle
            spinLastTimeMillis = SystemClock.uptimeMillis()
            return
        }
        var delta = previousAngle - spinLastAngle
        if (delta > PI) delta -= (2 * PI).toFloat()
        if (delta < -PI) delta += (2 * PI).toFloat()
        spinLastAngle = previousAngle
        var degrees = Math.toDegrees(delta.toDouble()).toFloat()
        // @author bomo 与浮层 stepInnerSpinDrag 逐位一致：左侧取反、右侧取原值，
        // 两个方向都能转（之前按 side 强制 abs，导致只能单向滑）。
        degrees = if (side == CornerSide.Left) -degrees else degrees
        degrees =
            degrees.coerceIn(
                -CornerRadialOverlayView.INNER_SPIN_MAX_DELTA_DEGREES,
                CornerRadialOverlayView.INNER_SPIN_MAX_DELTA_DEGREES,
            )
        val now = SystemClock.uptimeMillis()
        val dt =
            ((now - spinLastTimeMillis) / 1000f).coerceIn(
                0.001f,
                CornerRadialOverlayView.INNER_SPIN_MAX_FRAME_SECONDS,
            )
        spinLastTimeMillis = now
        // 浮层的 innerSpinVelocity 单位是「度/秒」，惯性按 dt 积分；这里保持同一单位。
        spinVelocity = degrees / dt
        innerAngleOffset += degrees
        normalizeSpinOffset()
        refreshLayout()
    }

    private var spinLastAngle = Float.NaN
    private var spinLastTimeMillis = 0L

    private fun spinOnRelease() {
        if (!spinDragging) return
        spinDragging = false
        spinLastAngle = Float.NaN
        val damping = settings.innerSpinDampingPercent
        spinJob?.cancel()
        spinJob =
            scope.launch {
                // @author bomo 惯性：逐帧按阻尼衰减，低于吸附阈值后回弹到最近档位（同浮层 startInnerSpinInertia）。
                var velocity = spinVelocity
                var last = SystemClock.uptimeMillis()
                while (abs(velocity) >= CornerRadialOverlayView.INNER_SPIN_ADSORB_VELOCITY_DEG &&
                    phase == SimPhase.Hover
                ) {
                    val now = SystemClock.uptimeMillis()
                    val dt = ((now - last) / 1000f).coerceAtMost(CornerRadialOverlayView.INNER_SPIN_MAX_FRAME_SECONDS)
                    last = now
                    velocity = InnerSpinMath.decayedVelocity(velocity, damping)
                    innerAngleOffset += velocity * dt
                    normalizeSpinOffset()
                    refreshLayout()
                    delay(8)
                }
                spinVelocity = 0f
                val step = spinStepDegrees()
                val from = innerAngleOffset
                val to = InnerSpinMath.snapTarget(from, step)
                if (abs(to - from) < 0.01f) {
                    normalizeSpinOffset()
                    refreshLayout()
                    return@launch
                }
                val snap = Animatable(from)
                snap.animateTo(
                    targetValue = to,
                    animationSpec =
                        tween(
                            CornerRadialOverlayView.INNER_SPIN_SNAP_MS.toInt(),
                            easing = { t -> InnerSpinMath.snapEasing(t) },
                        ),
                ) {
                    innerAngleOffset = value
                    refreshLayout()
                }
                normalizeSpinOffset()
                refreshLayout()
            }
    }

    private fun normalizeSpinOffset() {
        innerAngleOffset =
            InnerSpinMath.normalizeOffset(
                offset = innerAngleOffset,
                count = catalog.inner.size,
                stepDegrees = spinStepDegrees(),
            )
    }

    private fun spinStepDegrees(): Float =
        InnerSpinMath.stepDegrees(
            count = catalog.inner.size,
            maxSlots = CornerRadialOverlayView.INNER_SPIN_MAX_SLOTS,
            fixedStepDegrees = CornerRadialOverlayView.INNER_SPIN_STEP_DEGREES,
            spanDegrees = CornerRadialOverlayView.INNER_SPAN_DEGREES,
        )

    // ------------------------------------------------------------- 几何

    private fun refreshLayout() {
        val outerLayout =
            RadialGeometry.layout(
                side = side,
                width = screen.width,
                height = screen.height,
                radius = metrics.radius,
                itemCount = catalog.outer.size + 1,
            )
        val inner = computeInnerCenters(metrics.innerRadius, outerLayout.origin)
        innerTargets = inner.second
        layout =
            RadialLayout(
                side = side,
                origin = outerLayout.origin,
                radius = outerLayout.radius,
                itemCenters = outerLayout.itemCenters + inner.first,
            )
    }

    private fun computeInnerCenters(
        innerRadius: Float,
        origin: GesturePoint,
    ): Pair<List<GesturePoint>, List<Int>> {
        if (catalog.inner.isEmpty() || innerRadius <= 0f) {
            return emptyList<GesturePoint>() to emptyList()
        }
        if (!spinEnabled) {
            val visibleCount = catalog.inner.size.coerceAtMost(CornerRadialOverlayView.INNER_SPIN_MAX_SLOTS)
            val centers =
                RadialGeometry
                    .layoutInner(
                        side = side,
                        width = screen.width,
                        height = screen.height,
                        radiusInner = innerRadius,
                        itemCount = visibleCount,
                    ).itemCenters
            return centers to
                catalog.inner.indices
                    .take(visibleCount)
                    .map { catalog.outer.size + it }
        }
        val items =
            catalog.inner.indices
                .mapNotNull { k ->
                    InnerSpinMath
                        .windowPosition(
                            k = k,
                            count = catalog.inner.size,
                            angleOffset = innerAngleOffset,
                            stepDegrees = spinStepDegrees(),
                            spanDegrees = CornerRadialOverlayView.INNER_SPAN_DEGREES,
                        )?.let { position -> position to k }
                }.sortedBy { it.first }
        val centers =
            items.map { (position, _) ->
                val radians =
                    InnerSpinMath.displayAngle(
                        position = position,
                        leftSide = side == CornerSide.Left,
                        safeDegrees = CornerRadialOverlayView.INNER_SAFE_DEGREES,
                    ) * PI.toFloat() / 180f
                GesturePoint(
                    x = origin.x + cos(radians) * innerRadius,
                    y = origin.y + sin(radians) * innerRadius,
                )
            }
        val targets = items.map { (_, k) -> catalog.outer.size + k }
        return centers to targets
    }
}
