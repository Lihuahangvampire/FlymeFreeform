package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flymefreeform.R
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TooltipAnchorPosition
import io.github.suqi8.coui.kmp.basic.TooltipBox
import io.github.suqi8.coui.kmp.basic.TooltipBubble
import io.github.suqi8.coui.kmp.basic.TooltipMode
import io.github.suqi8.coui.kmp.basic.rememberTooltipState
import io.github.suqi8.coui.kmp.popup.OverlayDropdownPopup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch

/**
 * @author bomo COUI 17 设置页零件：分组标题 + 卡片 + 行。
 *
 * 页面按「一个主题一张卡」组织：
 * ```
 * CouiCardGroup(stringResource(R.string.xxx_section)) {
 *     item { CouiSwitch(...) }
 *     item { CouiPick(...) }
 * }
 * ```
 * 卡片自带 16dp 页边与 16dp 卡间距（COUI 17 的量），[CardListGroup] 负责首尾圆角与分割线，
 * 行组件来自 coui-preference（不再有自绘的行）。
 */

/** 页面左右边距。 */
internal val CouiScreenMargin: Dp = 16.dp

/** 卡与卡之间的间距。 */
internal val CouiCardSpacing: Dp = 16.dp

/** 设置卡：分组标题（可空）+ 卡片 + 行组。 */
@Composable
internal fun CouiCardGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: CardListGroupScope.() -> Unit,
) {
    if (title != null) PreferenceCategory(title = title)
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = CouiScreenMargin)
                .padding(bottom = CouiCardSpacing),
    ) {
        CardListGroup(content = content)
    }
}

/** 自由内容卡（日志预览、状态文字这类不是偏好行的块）。 */
@Composable
internal fun CouiSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (title != null) PreferenceCategory(title = title)
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = CouiScreenMargin)
                .padding(bottom = CouiCardSpacing),
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) { content() }
    }
}

/** 行首图标：COUI 偏好行的 startAction，24dp，行自己会留间距。 */
@Composable
internal fun CouiIcon(
    icon: ImageVector,
    enabled: Boolean = true,
) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint =
            if (enabled) {
                COUITheme.colorScheme.labelPrimary
            } else {
                COUITheme.colorScheme.labelTertiary
            },
    )
}

/** 行尾次要文字（状态、数值）。单行截断，行高固定。 */
@Composable
internal fun CouiValueText(
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        textAlign = TextAlign.End,
        style = COUITheme.textStyles.bodyS,
        color =
            if (enabled) {
                COUITheme.colorScheme.labelSecondary
            } else {
                COUITheme.colorScheme.labelTertiary
            },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * @author bomo 行尾的 `?` 说明入口，走 COUI 17 的 `TooltipBox` + `TooltipBubble(Info)`。
 *
 * 说明收进气泡而不是压在标题下，行高才稳定；气泡由库画（含尖角、圆角、材质），
 * 点击屏幕别处即收，和系统设置里的那种说明一致。
 */
@Composable
internal fun CouiHelpMark(
    text: String,
    modifier: Modifier = Modifier,
) {
    val state = rememberTooltipState()
    val scope = rememberCoroutineScope()
    val description = stringResource(R.string.settings_help_mark)
    TooltipBox(
        state = state,
        tooltip = {
            TooltipBubble(mode = TooltipMode.Info) {
                Text(
                    text = text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        },
        modifier = modifier.padding(start = 8.dp),
        placement = TooltipAnchorPosition.Above,
        dismissOnTouchOutside = true,
        enableUserInput = true,
    ) {
        Box(
            modifier =
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable { scope.launch { state.show() } }
                    .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(18.dp)
                        .background(
                            COUITheme.colorScheme.labelTertiary.copy(alpha = 0.06f),
                            CircleShape,
                        ).border(1.dp, COUITheme.colorScheme.labelTertiary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "?",
                    style =
                        COUITheme.textStyles.bodyS.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    color = COUITheme.colorScheme.labelTertiary,
                )
            }
        }
    }
}

/** 行尾一簇：`值 … ?`；「?」固定在行尾，不参与压缩。 */
@Composable
internal fun CouiTrailingValue(
    valueText: String?,
    summary: String?,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (valueText != null) {
            CouiValueText(
                text = valueText,
                enabled = enabled,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
        } else if (summary != null) {
            Spacer(modifier = Modifier.weight(1f))
        }
        summary?.let { CouiHelpMark(it) }
    }
}

/** 开关行。 */
@Composable
internal fun CouiSwitch(
    icon: ImageVector,
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    SwitchPreference(
        checked = checked,
        onCheckedChange = onCheckedChange,
        title = title,
        summary = null,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = { summary?.let { CouiHelpMark(it) } },
    )
}

/** 跳转行（右侧箭头）。[summaryPinned] 用于必须常驻的状态文案。 */
@Composable
internal fun CouiArrow(
    icon: ImageVector,
    title: String,
    summary: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    valueText: String? = null,
    summaryPinned: Boolean = false,
) {
    ArrowPreference(
        title = title,
        summary = if (summaryPinned) summary else null,
        onClick = onClick,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = {
            if (summaryPinned) {
                if (valueText != null) CouiValueText(valueText, enabled)
            } else {
                CouiTrailingValue(valueText, summary, enabled)
            }
        },
    )
}

/** 只读信息行：标题 + 行尾内容；说明走 `?`。 */
@Composable
internal fun CouiInfo(
    icon: ImageVector,
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    summaryPinned: Boolean = false,
    endActions: (@Composable RowScope.() -> Unit)? = null,
) {
    BasicComponent(
        title = title,
        summary = if (summaryPinned) summary else null,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = {
            endActions?.invoke(this)
            if (!summaryPinned) summary?.let { CouiHelpMark(it) }
        },
    )
}

/** 滑条行：拖动态由调用方持有（远端配置要等松手才提交）。 */
@Composable
internal fun CouiSlider(
    icon: ImageVector,
    title: String,
    summary: String?,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    keyPoints: List<Float>? = null,
) {
    SliderPreference(
        value = value,
        onValueChange = onValueChange,
        title = title,
        summary = null,
        valueText = valueText,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = { summary?.let { CouiHelpMark(it) } },
        valueRange = valueRange,
        steps = steps,
        showKeyPoints = keyPoints != null,
        keyPoints = keyPoints,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/**
 * 下拉选择行：行尾「当前值 + 箭头」，点开是 COUI 的 `OverlayDropdownPopup`（原生菜单 + 材质模糊）。
 *
 * 说明为什么用 `BasicComponent` 承载而不是 `OverlayDropdownPreference`：后者把行尾槽位留给自己的
 * 选中值，插不进说明入口 `?`；这里用同样的偏好行 + 库的下拉浮层，行尾仍然保持「值 / ? / 箭头」一列。
 */
@Composable
internal fun CouiPick(
    icon: ImageVector,
    title: String,
    summary: String?,
    entries: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelectedIndexChange: (Int) -> Unit,
    valueText: String? = entries.getOrNull(selectedIndex),
) {
    var expanded by remember { mutableStateOf(false) }
    val items =
        remember(entries, selectedIndex) {
            entries.mapIndexed { index, text ->
                DropdownItem(
                    text = text,
                    selected = index == selectedIndex,
                    onClick = {
                        expanded = false
                        onSelectedIndexChange(index)
                    },
                )
            }
        }
    Box {
        BasicComponent(
            title = title,
            summary = null,
            enabled = enabled,
            startAction = { CouiIcon(icon, enabled) },
            endActions = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (valueText != null) {
                        CouiValueText(
                            text = valueText,
                            enabled = enabled,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint =
                            if (enabled) {
                                COUITheme.colorScheme.labelSecondary
                            } else {
                                COUITheme.colorScheme.labelTertiary
                            },
                    )
                    summary?.let { CouiHelpMark(it) }
                }
            },
            onClick = { expanded = true },
        )
        OverlayDropdownPopup(
            entries = listOf(DropdownEntry(items = items)),
            show = expanded,
            onDismiss = { expanded = false },
            onDismissFinished = { expanded = false },
            maxHeight = null,
            dropdownColors = DropdownDefaults.dropdownColors(),
            renderInRootScaffold = true,
        )
    }
}
