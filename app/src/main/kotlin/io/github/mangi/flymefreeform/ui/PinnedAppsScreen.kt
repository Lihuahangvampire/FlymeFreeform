package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardSpacing
import io.github.mangi.flymefreeform.ui.coui.CouiIcon
import io.github.mangi.flymefreeform.ui.coui.CouiRowGroup
import io.github.mangi.flymefreeform.ui.coui.CouiScreenMargin
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * @author bomo 扇形应用编排页（P2 起整体走 COUI：顶栏 / 分组 / 行 / 底部选择器 / 冲突弹窗）。
 * 外圈与内圈两段结构、长按拖动排序、跨圈覆盖确认的行为一律保持原样，只换外观。
 *
 * 注意：选择器必须写在 Scaffold 的 content 里，COUI 的 OverlayBottomSheet 依赖
 * Scaffold 向下提供的浮层宿主（LocalDialogStates）；放在 Scaffold 外面拿不到宿主，
 * show=true 也不会画出任何东西（2026-12-01 真机踩坑）。
 */

@Composable
internal fun PinnedAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onPinnedComponentsChange: (List<ComponentName>) -> Unit,
    onInnerPinnedComponentsChange: (List<ComponentName>) -> Unit,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerQuery by remember { mutableStateOf("") }
    // 本轮添加/移除的目标圈：false=外圈，true=内圈
    var addingToInner by remember { mutableStateOf(false) }
    // @author bomo 跨圈重复选择待确认：非空时弹「取消 / 覆盖」卡片。
    var conflictApp by remember { mutableStateOf<InstalledLauncherApp?>(null) }
    // 内圈本地顺序；远端配置回读同步前以它为准
    var localInnerOrder by remember { mutableStateOf<List<ComponentName>?>(null) }
    // 拖动或增删后的本地顺序；远端配置回读同步前以它为准，避免列表闪回旧顺序
    var localOrder by remember { mutableStateOf<List<ComponentName>?>(null) }
    var draggingComponent by remember { mutableStateOf<ComponentName?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    // @author bomo 内圈拖动状态（与外圈相互独立）；内圈行复用 AddedAppRow 后样式与排序能力同源
    var draggingInnerComponent by remember { mutableStateOf<ComponentName?>(null) }
    var dragOffsetInnerY by remember { mutableFloatStateOf(0f) }
    var innerRowHeightPx by remember { mutableFloatStateOf(0f) }
    val pinned = state.settings.pinnedComponents
    LaunchedEffect(pinned) {
        if (localOrder != null && pinned == localOrder) localOrder = null
    }
    val displayed = localOrder ?: pinned
    val pinnedInner = state.settings.innerPinnedComponents
    LaunchedEffect(pinnedInner) {
        if (localInnerOrder != null && pinnedInner == localInnerOrder) localInnerOrder = null
    }
    val displayedInner = localInnerOrder ?: pinnedInner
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

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(R.string.radial_apps_screen_title),
                subtitle = stringResource(R.string.radial_apps_screen_subtitle),
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(CouiCardSpacing),
                contentPadding =
                    PaddingValues(
                        start = CouiScreenMargin,
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        end = CouiScreenMargin,
                        bottom = innerPadding.calculateBottomPadding() + 16.dp,
                    ),
            ) {
                item(key = "added_intro") {
                    PreferenceCategory(title = stringResource(R.string.outer_apps_section_title))
                }
                item(key = "added") {
                    CouiRowGroup {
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
                                        onPinnedComponentsChange(updated)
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
                                                onPinnedComponentsChange(order)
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
                item(key = "inner_intro") {
                    PreferenceCategory(title = stringResource(R.string.inner_apps_section_title))
                }
                item(key = "inner") {
                    CouiRowGroup {
                        // @author bomo 内圈行改为复用 AddedAppRow：与外圈同一样式（红色圆形移除钮）
                        // + 长按拖动排序。原先内联 BasicComponent + 灰色 Remove 图标，
                        // 既与外圈观感不一致，也没有实现副标题承诺的拖动排序（用户 2026-09-22 反馈）。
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
                                        onInnerPinnedComponentsChange(updated)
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
                                                onInnerPinnedComponentsChange(order)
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

            // 选择器浮层：必须在 Scaffold 内，才能用上 COUI Scaffold 的浮层宿主。
            OverlayBottomSheet(
                show = pickerOpen,
                title = stringResource(R.string.select_apps_action),
                onDismissRequest = { pickerOpen = false },
            ) {
                // 限高：COUI 底部弹层默认按内容撑高，列表无限高会把整屏顶满（真机 2026-12-01）
                Column(modifier = Modifier.fillMaxHeight(0.75f)) {
                    TextField(
                        value = pickerQuery,
                        onValueChange = { pickerQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.search_apps_placeholder),
                        useLabelAsPlaceholder = true,
                        showClearButton = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = COUITheme.colorScheme.labelSecondary,
                                modifier = Modifier.padding(start = 4.dp, end = 8.dp).size(20.dp),
                            )
                        },
                    )
                    LazyColumn(
                        modifier =
                            Modifier.fillMaxWidth()
                                .weight(1f)
                                .padding(top = 12.dp),
                    ) {
                        when {
                            apps.isEmpty() ->
                                item(key = "apps_loading") {
                                    BasicComponent(
                                        title = stringResource(R.string.available_apps_loading),
                                        summary =
                                            stringResource(
                                                R.string.available_apps_loading_summary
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
                                                ModulePreferences.isToolComponent(app.component) ->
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
                                                    onInnerPinnedComponentsChange(updated)
                                                } else {
                                                    val updated =
                                                        displayed.filterNot { it == app.component }
                                                    localOrder = updated
                                                    onPinnedComponentsChange(updated)
                                                }
                                            } else {
                                                // 未勾选：检测是否已在另一圈（跨圈重复）
                                                val otherList =
                                                    if (addingToInner) displayed else displayedInner
                                                if (app.component in otherList) {
                                                    // @author bomo 跨圈重复 → 弹「取消 / 覆盖」卡片。
                                                    conflictApp = app
                                                } else {
                                                    if (addingToInner) {
                                                        val updated =
                                                            (displayedInner + app.component)
                                                                .take(
                                                                    ModulePreferences
                                                                        .MAX_INNER_APPS
                                                                )
                                                        localInnerOrder = updated
                                                        onInnerPinnedComponentsChange(updated)
                                                    } else {
                                                        val updated =
                                                            (displayed + app.component)
                                                                .take(
                                                                    ModulePreferences
                                                                        .OUTER_PINNED_APPS
                                                                )
                                                        localOrder = updated
                                                        onPinnedComponentsChange(updated)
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
        }
    }

    // @author bomo 跨圈重复选择：弹「取消 / 覆盖」卡片。
    conflictApp?.let { app ->
        Dialog(onDismissRequest = { conflictApp = null }) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.duplicate_app_title),
                        style = COUITheme.textStyles.headlineXS,
                        color = COUITheme.colorScheme.labelPrimary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text =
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
                            ),
                        style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = stringResource(R.string.action_cancel),
                            onClick = { conflictApp = null },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                // 覆盖：从另一圈移除该应用，再加入当前目标圈。
                                if (addingToInner) {
                                    val outerUpdated =
                                        displayed.filterNot { it == app.component }
                                    localOrder = outerUpdated
                                    onPinnedComponentsChange(outerUpdated)
                                    val innerUpdated =
                                        (displayedInner + app.component)
                                            .take(ModulePreferences.MAX_INNER_APPS)
                                    localInnerOrder = innerUpdated
                                    onInnerPinnedComponentsChange(innerUpdated)
                                } else {
                                    val innerUpdated =
                                        displayedInner.filterNot { it == app.component }
                                    localInnerOrder = innerUpdated
                                    onInnerPinnedComponentsChange(innerUpdated)
                                    val outerUpdated =
                                        (displayed + app.component)
                                            .take(ModulePreferences.OUTER_PINNED_APPS)
                                    localOrder = outerUpdated
                                    onPinnedComponentsChange(outerUpdated)
                                }
                                conflictApp = null
                            },
                        ) {
                            Text(text = stringResource(R.string.action_overwrite))
                        }
                    }
                }
            }
        }
    }
}

/** @author bomo 「选择应用」行：方形 + 号按钮 + 标题，两圈共用。 */
@Composable
private fun AddAppRow(enabled: Boolean, onClick: () -> Unit) {
    BasicComponent(
        title = stringResource(R.string.select_apps_action),
        onClick = onClick,
        enabled = enabled,
        startAction = {
            Box(
                modifier =
                    Modifier
                        .padding(end = 10.dp)
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(COUITheme.colorScheme.cardPressed),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = COUITheme.colorScheme.labelSecondary,
                )
            }
        },
    )
}

@Composable
private fun AddedAppRow(
    component: ComponentName,
    app: InstalledLauncherApp?,
    index: Int,
    enabled: Boolean,
    draggable: Boolean,
    dragging: Boolean,
    dragOffsetY: Float,
    rowHeightPx: Float,
    onRowHeight: (Float) -> Unit,
    onRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    // 被拖行换位时，其余行先从旧视觉位置吸附再弹簧归位，形成实时让位动画
    val offsetAnim = remember { Animatable(0f) }
    var restIndex by remember { mutableIntStateOf(index) }
    LaunchedEffect(index, dragging) {
        if (dragging || index == restIndex) {
            restIndex = index
        } else {
            offsetAnim.snapTo(offsetAnim.value + (restIndex - index) * rowHeightPx)
            restIndex = index
            offsetAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
        }
    }
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val dragModifier =
        if (draggable) {
            Modifier.pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { currentOnDragStart() },
                    onDragCancel = { currentOnDragEnd() },
                    onDragEnd = { currentOnDragEnd() },
                    onDrag = { change, amount ->
                        change.consume()
                        currentOnDrag(amount.y)
                    },
                )
            }
        } else {
            Modifier
        }
    BasicComponent(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { size -> onRowHeight(size.height.toFloat()) }
                .graphicsLayer { translationY = if (dragging) dragOffsetY else offsetAnim.value }
                .zIndex(if (dragging) 1f else 0f)
                .then(dragModifier),
        title = app?.label ?: component.packageName,
        summary = if (app == null) stringResource(R.string.pinned_app_missing) else null,
        startAction = {
            if (app != null) {
                AppIcon(app)
            } else {
                Box(
                    modifier =
                        Modifier
                            .padding(end = 10.dp)
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(COUITheme.colorScheme.cardPressed),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "?",
                        style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
            }
        },
        endActions = {
            Box(
                modifier =
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(COUITheme.colorScheme.error)
                        .clickable(enabled = enabled, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription =
                        stringResource(
                            R.string.remove_named_app_action,
                            app?.label ?: component.packageName,
                        ),
                    modifier = Modifier.size(16.dp),
                    tint = COUITheme.colorScheme.onError,
                )
            }
        },
        enabled = enabled,
    )
}

@Composable
private fun AppIcon(app: InstalledLauncherApp) {
    Image(
        bitmap = app.icon.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier.padding(end = 10.dp).size(44.dp).clip(RoundedCornerShape(12.dp)),
    )
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    Box(
        modifier = Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        CouiIcon(icon = Icons.AutoMirrored.Rounded.ArrowBack)
    }
}
