package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
    var draggingComponent by remember { mutableStateOf<ComponentName?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    // 内圈拖动状态（与外圈相互独立）；内圈行复用 AddedAppRow
    var draggingInnerComponent by remember { mutableStateOf<ComponentName?>(null) }
    var dragOffsetInnerY by remember { mutableFloatStateOf(0f) }
    var innerRowHeightPx by remember { mutableFloatStateOf(0f) }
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
                            draggable = state.canChangeSettings && displayed.size > 1,
                            dragging = draggingComponent == component,
                            dragOffsetY = dragOffsetY,
                            rowHeightPx = rowHeightPx,
                            onRowHeight = { height ->
                                if (rowHeightPx != height) rowHeightPx = height
                            },
                            onRemove = {
                                val updated = displayed.filterNot { it == component }
                                localOrder = updated
                                updateOuter(updated)
                            },
                            onDragStart = {
                                localOrder = displayed
                                draggingComponent = component
                                dragOffsetY = 0f
                            },
                            onDrag = { deltaY ->
                                if (rowHeightPx > 0f) {
                                    dragOffsetY += deltaY
                                    val order = (localOrder ?: displayed).toMutableList()
                                    var current = order.indexOf(component)
                                    while (current >= 0 &&
                                        dragOffsetY > rowHeightPx / 2 &&
                                        current < order.size - 1
                                    ) {
                                        order.add(current + 1, order.removeAt(current))
                                        dragOffsetY -= rowHeightPx
                                        current++
                                    }
                                    while (current >= 0 &&
                                        dragOffsetY < -rowHeightPx / 2 &&
                                        current > 0
                                    ) {
                                        order.add(current - 1, order.removeAt(current))
                                        dragOffsetY += rowHeightPx
                                        current--
                                    }
                                    localOrder = order
                                }
                            },
                            onDragEnd = {
                                val order = localOrder
                                draggingComponent = null
                                dragOffsetY = 0f
                                if (order != null) {
                                    if (order == pinned) {
                                        localOrder = null
                                    } else {
                                        updateOuter(order)
                                    }
                                }
                            },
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
                            draggable = state.canChangeSettings && displayedInner.size > 1,
                            dragging = draggingInnerComponent == component,
                            dragOffsetY = dragOffsetInnerY,
                            rowHeightPx = innerRowHeightPx,
                            onRowHeight = { height ->
                                if (innerRowHeightPx != height) innerRowHeightPx = height
                            },
                            onRemove = {
                                val updated = displayedInner.filterNot { it == component }
                                localInnerOrder = updated
                                updateInner(updated)
                            },
                            onDragStart = {
                                localInnerOrder = displayedInner
                                draggingInnerComponent = component
                                dragOffsetInnerY = 0f
                            },
                            onDrag = { deltaY ->
                                if (innerRowHeightPx > 0f) {
                                    dragOffsetInnerY += deltaY
                                    val order =
                                        (localInnerOrder ?: displayedInner).toMutableList()
                                    var current = order.indexOf(component)
                                    while (current >= 0 &&
                                        dragOffsetInnerY > innerRowHeightPx / 2 &&
                                        current < order.size - 1
                                    ) {
                                        order.add(current + 1, order.removeAt(current))
                                        dragOffsetInnerY -= innerRowHeightPx
                                        current++
                                    }
                                    while (current >= 0 &&
                                        dragOffsetInnerY < -innerRowHeightPx / 2 &&
                                        current > 0
                                    ) {
                                        order.add(current - 1, order.removeAt(current))
                                        dragOffsetInnerY += innerRowHeightPx
                                        current--
                                    }
                                    localInnerOrder = order
                                }
                            },
                            onDragEnd = {
                                val order = localInnerOrder
                                draggingInnerComponent = null
                                dragOffsetInnerY = 0f
                                if (order != null) {
                                    if (order == pinnedInner) {
                                        localInnerOrder = null
                                    } else {
                                        updateInner(order)
                                    }
                                }
                            },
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
