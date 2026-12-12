package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.withTimeoutOrNull

/*
 * @author bomo 扇形应用编辑页的行级组件（从 PinnedAppsScreen 拆出，控制单文件行数）。
 * 行为与拆分前逐行为等价：同上加号行、可长按拖动排序的已选行、应用图标方块。
 */

/** @author bomo 「选择应用」行：方形 + 号按钮 + 标题，两圈共用。 */
@Composable
internal fun AddAppRow(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = stringResource(R.string.select_apps_action),
        onClick = onClick,
        enabled = enabled,
        startAction = {
            Box(
                modifier =
                    Modifier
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
internal fun AddedAppRow(
    component: ComponentName,
    app: InstalledLauncherApp?,
    index: Int,
    enabled: Boolean,
    draggable: Boolean,
    dragging: Boolean,
    dragOffsetY: Float,
    rowHeightPx: Float,
    onRowHeight: (Float) -> Unit,
    // @author bomo 行在窗口里的位置；拖拽用它判定落在哪一圈哪一格（null = 行已离屏）
    onBounds: (Rect?) -> Unit,
    onRemove: () -> Unit,
    // 手指按下点在这一行内的纵向偏移，供跨圈拖动时保持手指与行的相对位置
    onDragStart: (Float) -> Unit,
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
    val currentOnBounds by rememberUpdatedState(onBounds)
    DisposableEffect(component) {
        onDispose { currentOnBounds(null) }
    }
    val dragModifier =
        if (draggable) {
            Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    // 自己判长按：BasicComponent 自带点击处理，用库的 detectDragGesturesAfterLongPress
                    // 时会拿不到未被消费的按下事件，导致长按永远不触发、手势退化成列表滚动。
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val canceled =
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var aborted = false
                            while (!aborted) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) return@withTimeoutOrNull true
                                val moved = (change.position - down.position).getDistance()
                                if (moved > viewConfiguration.touchSlop) aborted = true
                            }
                            true
                        }
                    if (canceled == null) {
                        currentOnDragStart(down.position.y)
                        drag(down.id) { change ->
                            change.consume()
                            currentOnDrag(change.position.y - change.previousPosition.y)
                        }
                        currentOnDragEnd()
                    }
                }
            }
        } else {
            Modifier
        }
    BasicComponent(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { size -> onRowHeight(size.height.toFloat()) }
                .onGloballyPositioned { coordinates -> currentOnBounds(coordinates.boundsInWindow()) }
                .graphicsLayer {
                    // 拖动中的那一行由页面顶层的浮动行接替，原位只留一个空位
                    alpha = if (dragging) 0f else 1f
                    translationY = if (dragging) dragOffsetY else offsetAnim.value
                }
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
internal fun AppIcon(app: InstalledLauncherApp) {
    Image(
        bitmap = app.icon.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)),
    )
}
