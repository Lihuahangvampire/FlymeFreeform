package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPage
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import io.github.mangi.flymefreeform.ui.coui.isWideWindow
import io.github.mangi.flymefreeform.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.TabRowWithContour
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.BottomSheetDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * @author bomo 扇形应用编排页（COUI 17 重写）。
 * 外圈与内圈两段结构、长按拖动排序、跨圈覆盖确认的行为一律保持原样，只换外观：
 * 页面是 CouiPage（自己的顶栏 + 页面背景模糊），
 * 应用选择器与「跨圈覆盖」对话框放进 overlays，不在 lazy item 里。
 */

@Composable
internal fun PinnedAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onPinnedComponentsChange: (List<ComponentName>) -> Unit,
    onInnerPinnedComponentsChange: (List<ComponentName>) -> Unit,
    onPerSidePinsEnabledChange: (Boolean) -> Unit,
    onSidePinnedComponentsChange: (left: Boolean, List<ComponentName>) -> Unit,
    onSideInnerPinnedComponentsChange: (left: Boolean, List<ComponentName>) -> Unit,
    initialLeftSide: Boolean = true,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerQuery by remember { mutableStateOf("") }
    // 本轮添加/移除的目标圈：false=外圈，true=内圈
    var addingToInner by remember { mutableStateOf(false) }
    // 跨圈重复选择待确认：非空时弹「取消 / 覆盖」对话框。
    var conflictApp by remember { mutableStateOf<InstalledLauncherApp?>(null) }
    // 内圈本地顺序；远端配置回读同步前以它为准
    var localInnerOrder by remember { mutableStateOf<List<ComponentName>?>(null) }
    // 拖动或增删后的本地顺序；远端配置回读同步前以它为准，避免列表闪回旧顺序
    var localOrder by remember { mutableStateOf<List<ComponentName>?>(null) }
    // @author bomo 单一拖拽会话：一个手指只拖一项，但可以在两圈之间来回移动。
    var draggingComponent by remember { mutableStateOf<ComponentName?>(null) }
    var draggingInner by remember { mutableStateOf(false) }
    // 手指在窗口坐标里的纵坐标；拖动行（浮动层）按它定位
    var pointerY by remember { mutableFloatStateOf(0f) }
    var grabOffsetY by remember { mutableFloatStateOf(0f) }
    var ghostTop by remember { mutableFloatStateOf(0f) }
    var ghostLeft by remember { mutableFloatStateOf(0f) }
    var ghostWidth by remember { mutableFloatStateOf(0f) }
    // overlays 层在窗口里的原点；用于把窗口坐标换算成层内偏移
    var overlayOriginX by remember { mutableFloatStateOf(0f) }
    var overlayOriginY by remember { mutableFloatStateOf(0f) }
    // 行高（弹簧让位动画用实测值）：两圈各记一份
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    var innerRowHeightPx by remember { mutableFloatStateOf(0f) }
    // 行在窗口坐标里的位置；只给拖拽命中判定用，刻意不做成 state（不触发重组）
    val rowBounds = remember { mutableMapOf<ComponentName, Rect>() }
    // 按下瞬间两圈各自的「第 0 行顶边 + 行距」；行被滚出视野也能靠序号反推，拖动全程按它算落点
    var dragStartOuterTop by remember { mutableFloatStateOf(Float.NaN) }
    var dragStartOuterPitch by remember { mutableFloatStateOf(0f) }
    var dragStartInnerTop by remember { mutableFloatStateOf(Float.NaN) }
    var dragStartInnerPitch by remember { mutableFloatStateOf(0f) }
    // @author bomo 落点只在松手时才真正写进列表：拖动期间两圈的行都不动，
    // 这样被拖的那一行不会被搬到另一张卡片里重新挂载（一搬家手势就断，表现就是「跳过去」）。
    var dropInner by remember { mutableStateOf(false) }
    var dropIndex by remember { mutableIntStateOf(0) }
    var dropTop by remember { mutableFloatStateOf(0f) }
    var dropHeight by remember { mutableFloatStateOf(0f) }
    val perSide = state.settings.perSidePinsEnabled
    // @author bomo 分侧开启时页面只编辑「当前这一角」，分段切换在顶部卡片上。
    var activeLeft by remember { mutableStateOf(initialLeftSide) }
    val activeSideLabel =
        if (activeLeft) stringResource(R.string.radial_side_left) else stringResource(R.string.radial_side_right)
    val pinned = state.settings.outerPinsFor(activeLeft)
    LaunchedEffect(pinned) {
        if (localOrder != null && pinned == localOrder) localOrder = null
    }
    val displayed = localOrder ?: pinned
    val pinnedInner = state.settings.innerPinsFor(activeLeft)
    LaunchedEffect(pinnedInner) {
        if (localInnerOrder != null && pinnedInner == localInnerOrder) localInnerOrder = null
    }
    val displayedInner = localInnerOrder ?: pinnedInner
    // 切角 / 开关分侧时丢弃本地顺序，避免把上一套的拖拽结果写到另一套里。
    LaunchedEffect(activeLeft, perSide) {
        localOrder = null
        localInnerOrder = null
    }
    val updateOuter: (List<ComponentName>) -> Unit =
        if (perSide) {
            { list -> onSidePinnedComponentsChange(activeLeft, list) }
        } else {
            onPinnedComponentsChange
        }
    val updateInner: (List<ComponentName>) -> Unit =
        if (perSide) {
            { list -> onSideInnerPinnedComponentsChange(activeLeft, list) }
        } else {
            onInnerPinnedComponentsChange
        }
    val appByComponent = remember(apps) { apps.associateBy(InstalledLauncherApp::component) }

    /**
     * @author bomo 一圈的几何：第 0 行顶边 + 行距。
     * 行距用相邻两行的实测间距反推 —— 单独测「行高」不含行间分隔，直接拿来除会逐格累积偏移。
     */
    fun ringGeoOf(
        list: List<ComponentName>,
        bounds: Map<ComponentName, Rect>,
        fallback: Float,
    ): Pair<Float, Float> {
        for (index in 1 until list.size) {
            val previous = bounds[list[index - 1]] ?: continue
            val current = bounds[list[index]] ?: continue
            val pitch = current.top - previous.top
            if (pitch > 0f) return previous.top - (index - 1) * pitch to pitch
        }
        for (index in list.indices) {
            val bound = bounds[list[index]] ?: continue
            return bound.top - index * fallback to fallback
        }
        return Float.NaN to fallback
    }

    /** 手指离这一圈整条横带（第 0 行顶边 → 最后一行底边）多远；落在带内算 0。 */
    fun bandDistance(top: Float, count: Int, pitch: Float, y: Float): Float {
        if (top.isNaN() || count <= 0 || pitch <= 0f) return Float.MAX_VALUE
        val bottom = top + count * pitch
        return when {
            y < top -> top - y
            y > bottom -> y - bottom
            else -> 0f
        }
    }

    /**
     * @author bomo 落点是第几行：手指落在某一格正中间时插到该格（floor），
     * 落在两格交界线上时插到下面那一格；只跟手指位置有关，目标圈的行滚出屏幕也不影响序号。
     */
    fun slotAt(top: Float, pitch: Float, y: Float, count: Int): Int =
        if (top.isNaN() || pitch <= 0f) 0 else floor((y - top) / pitch).toInt().coerceIn(0, count)

    /**
     * @author bomo 把被拖动项放到目标圈的目标位置（只改本地顺序，松手才落库）。
     * 外圈有 6 个上限：内圈拖进已满的外圈时按「交换」处理 ——
     * 拖动项占住落点那一格，被顶掉的那一项回到拖动项原来的内圈位置。
     */
    fun moveDragged(toInner: Boolean, index: Int) {
        val dragged = draggingComponent ?: return
        val outerBase = localOrder ?: pinned
        val innerBase = localInnerOrder ?: pinnedInner
        val outer = outerBase.toMutableList()
        val inner = innerBase.toMutableList()
        val inOuter = outer.indexOf(dragged)
        val inInner = inner.indexOf(dragged)
        if (toInner) {
            if (inInner >= 0) {
                if (inInner == index) return
                inner.removeAt(inInner)
                inner.add(index, dragged)
            } else {
                if (inOuter < 0) return
                outer.removeAt(inOuter)
                inner.add(index.coerceIn(0, inner.size), dragged)
            }
        } else {
            if (inOuter >= 0) {
                if (inOuter == index) return
                outer.removeAt(inOuter)
                outer.add(index, dragged)
            } else {
                if (inInner < 0) return
                inner.removeAt(inInner)
                if (outer.size >= ModulePreferences.OUTER_PINNED_APPS) {
                    val at = index.coerceIn(0, outer.size - 1)
                    val displaced = outer.removeAt(at)
                    outer.add(at, dragged)
                    inner.add(inInner.coerceIn(0, inner.size), displaced)
                } else {
                    outer.add(index.coerceIn(0, outer.size), dragged)
                }
            }
        }
        val newOuter = outer.toList()
        val newInner = inner.toList()
        if (newOuter != outerBase) localOrder = newOuter
        if (newInner != innerBase) localInnerOrder = newInner
    }

    fun startDrag(component: ComponentName, fromInner: Boolean, grabY: Float) {
        if (!state.canChangeSettings) return
        val bounds = rowBounds[component] ?: return
        localOrder = displayed
        localInnerOrder = displayedInner
        draggingComponent = component
        draggingInner = fromInner
        grabOffsetY = grabY
        pointerY = bounds.top + grabY
        ghostLeft = bounds.left
        ghostWidth = bounds.width
        ghostTop = bounds.top
        val (outerTop, outerPitch) = ringGeoOf(displayed, rowBounds, rowHeightPx)
        val (innerTop, innerPitch) = ringGeoOf(displayedInner, rowBounds, innerRowHeightPx)
        dragStartOuterTop = outerTop
        dragStartOuterPitch = outerPitch
        dragStartInnerTop = innerTop
        dragStartInnerPitch = innerPitch
    }

    fun handleDrag(delta: Float) {
        if (draggingComponent == null) return
        pointerY += delta
        ghostTop = pointerY - grabOffsetY
        val outer = localOrder ?: pinned
        val inner = localInnerOrder ?: pinnedInner
        val toInner =
            when {
                inner.isEmpty() -> false
                outer.isEmpty() -> true
                else ->
                    bandDistance(dragStartInnerTop, inner.size, dragStartInnerPitch, pointerY) <
                        bandDistance(dragStartOuterTop, outer.size, dragStartOuterPitch, pointerY)
            }
        val index =
            if (toInner) {
                slotAt(dragStartInnerTop, dragStartInnerPitch, pointerY, inner.size)
            } else {
                slotAt(dragStartOuterTop, dragStartOuterPitch, pointerY, outer.size)
            }
        val target = if (toInner) inner else outer
        val rowH = if (toInner) dragStartInnerPitch else dragStartOuterPitch
        val top0 = if (toInner) dragStartInnerTop else dragStartOuterTop
        dropInner = toInner
        dropIndex = index
        // 落点指示条画在目标圈的第 index 行上；index 到了末尾就画成最后一行底部的细条，表示「插到最后」
        val last = (target.size - 1).coerceAtLeast(0)
        if (index >= target.size) {
            dropTop = top0 + last * rowH + rowH * 0.55f
            dropHeight = rowH * 0.45f
        } else {
            dropTop = top0 + index * rowH
            dropHeight = rowH
        }
    }

    fun endDrag() {
        if (draggingComponent == null) return
        // 拖动期间列表没动过，这里才真正搬一次；搬完立刻落库
        moveDragged(dropInner, dropIndex)
        val outer = localOrder
        val inner = localInnerOrder
        draggingComponent = null
        draggingInner = false
        dragStartOuterTop = Float.NaN
        dragStartInnerTop = Float.NaN
        dragStartOuterPitch = 0f
        dragStartInnerPitch = 0f
        dropTop = 0f
        if (outer != null) {
            if (outer == pinned) localOrder = null else updateOuter(outer)
        }
        if (inner != null) {
            if (inner == pinnedInner) localInnerOrder = null else updateInner(inner)
        }
    }

    // 勾选状态跟随目标圈：外圈看 displayed，内圈看 displayedInner
    val targetList = if (addingToInner) displayedInner else displayed
    val addedSet = remember(targetList) { targetList.toSet() }
    val candidates =
        remember(apps, pickerQuery) {
            if (pickerQuery.isBlank()) {
                apps
            } else {
                apps.filter {
                    it.label.contains(pickerQuery, ignoreCase = true) ||
                        it.component.packageName.contains(pickerQuery, ignoreCase = true)
                }
            }
        }

    val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
    val dialogBlur = panelBlur(MaterialBlurDefaults::dialog)

    CouiPage(
        title = stringResource(R.string.radial_apps_screen_title),
        subtitle = stringResource(R.string.radial_apps_screen_subtitle),
        onBack = onBack,
        wide = isWideWindow(),
        overlays = {
            // 只测量原点、不接收触摸；拖动时浮动行按窗口坐标摆在这一层里。
            Box(
                Modifier
                    .fillMaxSize()
                    .onGloballyPositioned {
                        val bounds = it.boundsInWindow()
                        overlayOriginX = bounds.left
                        overlayOriginY = bounds.top
                    },
            )
            if (draggingComponent != null && dropHeight > 0f) {
                val density = LocalDensity.current
                // @author bomo 落点指示条：拖动全程两圈的行都不动，靠这条占位告诉用户松手插到哪
                Box(
                    Modifier
                        .offset {
                            IntOffset(
                                (ghostLeft - overlayOriginX).roundToInt(),
                                (dropTop - overlayOriginY).roundToInt(),
                            )
                        }
                        .width(with(density) { ghostWidth.toDp() })
                        .height(with(density) { (dropHeight - 12.dp.toPx()).toDp() })
                        .graphicsLayer {
                            shape = RoundedCornerShape(20.dp)
                            clip = true
                        }
                        .background(COUITheme.colorScheme.primary.copy(alpha = 0.10f)),
                )
            }
            draggingComponent?.let { dragged ->
                val density = LocalDensity.current
                Box(
                    Modifier
                        .offset {
                            IntOffset(
                                (ghostLeft - overlayOriginX).roundToInt(),
                                (ghostTop - overlayOriginY).roundToInt(),
                            )
                        }
                        .width(with(density) { ghostWidth.toDp() })
                        .graphicsLayer {
                            scaleX = 1.02f
                            scaleY = 1.02f
                            shadowElevation = with(density) { 16.dp.toPx() }
                            shape = RoundedCornerShape(20.dp)
                            clip = true
                        }
                        .background(COUITheme.colorScheme.card),
                ) {
                    AddedAppRow(
                        component = dragged,
                        app = appByComponent[dragged],
                        index = 0,
                        enabled = true,
                        draggable = false,
                        dragging = false,
                        dragOffsetY = 0f,
                        rowHeightPx = 0f,
                        onRowHeight = {},
                        onBounds = {},
                        onRemove = {},
                        onDragStart = {},
                        onDrag = {},
                        onDragEnd = {},
                    )
                }
            }
            OverlayBottomSheet(
                show = pickerOpen,
                title = stringResource(R.string.select_apps_action),
                onDismissRequest = { pickerOpen = false },
                backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
                backgroundColor =
                    sheetBlur?.backgroundColor ?: BottomSheetDefaults.backgroundColor(),
                materialStroke = sheetBlur != null,
            ) {
                // 限高：COUI 底部弹层默认按内容撑高，列表无限高会把整屏顶满。
                Column(modifier = Modifier.fillMaxHeight(0.75f)) {
                    TextField(
                        value = pickerQuery,
                        onValueChange = { pickerQuery = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        label = stringResource(R.string.search_apps_placeholder),
                        useLabelAsPlaceholder = true,
                        showClearButton = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = COUITheme.colorScheme.labelSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp),
                    ) {
                        when {
                            apps.isEmpty() ->
                                item(key = "apps_loading") {
                                    BasicComponent(
                                        title = stringResource(R.string.available_apps_loading),
                                        summary =
                                            stringResource(
                                                R.string.available_apps_loading_summary,
                                            ),
                                        enabled = false,
                                    )
                                }

                            candidates.isEmpty() ->
                                item(key = "apps_no_match") {
                                    BasicComponent(
                                        title = stringResource(R.string.no_matching_apps),
                                        enabled = false,
                                    )
                                }

                            else ->
                                items(candidates, key = { it.component.flattenToString() }) { app ->
                                    val added = app.component in addedSet
                                    BasicComponent(
                                        title = app.label,
                                        summary =
                                            when {
                                                ModulePreferences.isToolComponent(
                                                    app.component,
                                                ) ->
                                                    stringResource(R.string.tool_entry_summary)

                                                app.component in displayedInner ->
                                                    stringResource(R.string.inner_ring_name)

                                                app.component in displayed ->
                                                    stringResource(R.string.outer_ring_name)

                                                else -> app.component.packageName
                                            },
                                        startAction = { AppIcon(app) },
                                        endActions =
                                            if (added) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(20.dp),
                                                        tint = COUITheme.colorScheme.primary,
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                        onClick = {
                                            if (added) {
                                                // 已勾选：从当前目标圈移除
                                                if (addingToInner) {
                                                    val updated =
                                                        displayedInner.filterNot {
                                                            it == app.component
                                                        }
                                                    localInnerOrder = updated
                                                    updateInner(updated)
                                                } else {
                                                    val updated =
                                                        displayed.filterNot { it == app.component }
                                                    localOrder = updated
                                                    updateOuter(updated)
                                                }
                                            } else {
                                                // 未勾选：检测是否已在另一圈（跨圈重复）
                                                val otherList =
                                                    if (addingToInner) displayed else displayedInner
                                                if (app.component in otherList) {
                                                    conflictApp = app
                                                } else {
                                                    if (addingToInner) {
                                                        val updated =
                                                            (displayedInner + app.component)
                                                                .take(
                                                                    ModulePreferences.MAX_INNER_APPS,
                                                                )
                                                        localInnerOrder = updated
                                                        updateInner(updated)
                                                    } else {
                                                        val updated =
                                                            (displayed + app.component)
                                                                .take(
                                                                    ModulePreferences
                                                                        .OUTER_PINNED_APPS,
                                                                )
                                                        localOrder = updated
                                                        updateOuter(updated)
                                                    }
                                                }
                                            }
                                        },
                                        enabled =
                                            state.canChangeSettings &&
                                                (
                                                    added ||
                                                        targetList.size <
                                                        if (addingToInner) {
                                                            ModulePreferences.MAX_INNER_APPS
                                                        } else {
                                                            ModulePreferences.OUTER_PINNED_APPS
                                                        }
                                                ),
                                    )
                                }
                        }
                    }
                }
            }

            // 跨圈重复选择：COUI 对话框（材质模糊 + 按钮条）。
            OverlayDialog(
                show = conflictApp != null,
                title = stringResource(R.string.duplicate_app_title),
                summary =
                    conflictApp?.let { app ->
                        stringResource(
                            R.string.duplicate_app_message,
                            app.label,
                            if (app.component in displayedInner) {
                                stringResource(R.string.inner_ring_name)
                            } else {
                                stringResource(R.string.outer_ring_name)
                            },
                            if (addingToInner) {
                                stringResource(R.string.inner_ring_name)
                            } else {
                                stringResource(R.string.outer_ring_name)
                            },
                        )
                    },
                onDismissRequest = { conflictApp = null },
                backgroundModifier = dialogBlur?.backgroundModifier ?: Modifier,
                backgroundColor = dialogBlur?.backgroundColor ?: DialogDefaults.backgroundColor(),
                materialStroke = dialogBlur != null,
            ) {
                DialogButtonBar(
                    negative =
                        DialogButtonBarAction(
                            text = stringResource(R.string.action_cancel),
                            onClick = { conflictApp = null },
                        ),
                    positive =
                        DialogButtonBarAction(
                            text = stringResource(R.string.action_overwrite),
                            onClick = {
                                // 覆盖：从另一圈移除该应用，再加入当前目标圈。
                                val app = conflictApp ?: return@DialogButtonBarAction
                                if (addingToInner) {
                                    val outerUpdated = displayed.filterNot { it == app.component }
                                    localOrder = outerUpdated
                                    updateOuter(outerUpdated)
                                    val innerUpdated =
                                        (displayedInner + app.component)
                                            .take(ModulePreferences.MAX_INNER_APPS)
                                    localInnerOrder = innerUpdated
                                    updateInner(innerUpdated)
                                } else {
                                    val innerUpdated = displayedInner.filterNot { it == app.component }
                                    localInnerOrder = innerUpdated
                                    updateInner(innerUpdated)
                                    val outerUpdated =
                                        (displayed + app.component)
                                            .take(ModulePreferences.OUTER_PINNED_APPS)
                                    localOrder = outerUpdated
                                    updateOuter(outerUpdated)
                                }
                                conflictApp = null
                            },
                        ),
                )
            }
        },
    ) {
        item(key = "side_mode") {
            CouiCardGroup {
                item {
                    CouiSwitch(
                        icon = Icons.Rounded.ScreenRotation,
                        title = stringResource(R.string.radial_side_switch_title),
                        summary = stringResource(R.string.radial_side_switch_summary),
                        checked = perSide,
                        onCheckedChange = onPerSidePinsEnabledChange,
                        enabled = state.canChangeSettings,
                    )
                }
            }
        }
        if (perSide) {
            // @author bomo 分段控件自带「左角 / 右角」文案，卡片不再重复标题。
            item(key = "side_tabs") {
                CouiCardGroup {
                    item {
                        TabRowWithContour(
                            listOf(
                                stringResource(R.string.radial_side_left),
                                stringResource(R.string.radial_side_right),
                            ),
                            if (activeLeft) 0 else 1,
                            { index -> activeLeft = index == 0 },
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        } else {
            item(key = "side_shared_hint") {
                CouiCardGroup {
                    item {
                        BasicComponent(
                            title = stringResource(R.string.radial_side_shared_hint),
                            enabled = false,
                        )
                    }
                }
            }
        }
        item(key = "outer") {
            CouiCardGroup(
                title =
                    if (perSide) {
                        stringResource(R.string.radial_outer_side_title, activeSideLabel)
                    } else {
                        stringResource(R.string.outer_apps_section_title)
                    },
            ) {
                displayed.forEachIndexed { index, component ->
                    item(key = component.flattenToString()) {
                        AddedAppRow(
                            component = component,
                            app = appByComponent[component],
                            index = index,
                            enabled = state.canChangeSettings,
                            draggable = state.canChangeSettings,
                            dragging = draggingComponent == component,
                            dragOffsetY = 0f,
                            rowHeightPx = rowHeightPx,
                            onRowHeight = { height ->
                                if (rowHeightPx != height) rowHeightPx = height
                            },
                            onBounds = { bounds ->
                                if (bounds == null) {
                                    rowBounds.remove(component)
                                } else {
                                    rowBounds[component] = bounds
                                }
                            },
                            onRemove = {
                                val updated = displayed.filterNot { it == component }
                                localOrder = updated
                                updateOuter(updated)
                            },
                            onDragStart = { grab -> startDrag(component, false, grab) },
                            onDrag = { delta -> handleDrag(delta) },
                            onDragEnd = { endDrag() },
                        )
                    }
                }
                if (displayed.isEmpty()) {
                    item {
                        BasicComponent(
                            title = stringResource(R.string.added_apps_empty),
                            summary = stringResource(R.string.added_apps_empty_summary),
                            enabled = false,
                        )
                    }
                }
                item {
                    AddAppRow(
                        enabled = state.canChangeSettings,
                        onClick = {
                            pickerQuery = ""
                            addingToInner = false
                            pickerOpen = true
                        },
                    )
                }
            }
        }
        item(key = "inner") {
            CouiCardGroup(
                title =
                    if (perSide) {
                        stringResource(R.string.radial_inner_side_title, activeSideLabel)
                    } else {
                        stringResource(R.string.inner_apps_section_title)
                    },
            ) {
                displayedInner.forEachIndexed { index, component ->
                    item(key = component.flattenToString()) {
                        AddedAppRow(
                            component = component,
                            app = appByComponent[component],
                            index = index,
                            enabled = state.canChangeSettings,
                            draggable = state.canChangeSettings,
                            dragging = draggingComponent == component,
                            dragOffsetY = 0f,
                            rowHeightPx = innerRowHeightPx,
                            onRowHeight = { height ->
                                if (innerRowHeightPx != height) innerRowHeightPx = height
                            },
                            onBounds = { bounds ->
                                if (bounds == null) {
                                    rowBounds.remove(component)
                                } else {
                                    rowBounds[component] = bounds
                                }
                            },
                            onRemove = {
                                val updated = displayedInner.filterNot { it == component }
                                localInnerOrder = updated
                                updateInner(updated)
                            },
                            onDragStart = { grab -> startDrag(component, true, grab) },
                            onDrag = { delta -> handleDrag(delta) },
                            onDragEnd = { endDrag() },
                        )
                    }
                }
                if (displayedInner.isEmpty()) {
                    item {
                        BasicComponent(
                            title = stringResource(R.string.inner_apps_empty),
                            summary = stringResource(R.string.inner_apps_empty_summary),
                            enabled = false,
                        )
                    }
                }
                item {
                    AddAppRow(
                        enabled = state.canChangeSettings,
                        onClick = {
                            pickerQuery = ""
                            addingToInner = true
                            pickerOpen = true
                        },
                    )
                }
            }
        }
    }
}
