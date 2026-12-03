package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlaySpinnerPreference
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo P2 UI 重构：COUI 行级零件（ColorOS 17 设置页的行）。
 *
 * 页面按"一张卡 = 多行"的方式组织：
 * ```
 * CouiRowGroup {
 *     item { CouiSwitch(...) }
 *     item { CouiSlider(...) }
 * }
 * ```
 * [CardListGroup][CouiRowGroup] 负责首尾圆角与分割线，行自己只管内容；
 * 单行成卡的场景（某大类总闸）用 [CouiSwitchRow]。
 */

/**
 * 一张卡片内的行容器：自动处理首行/中间/末行的圆角与分割线。
 *
 * [content] 里用 `item { ... }` 添加行，顺序即视觉顺序。
 */
@Composable
internal fun CouiRowGroup(
    modifier: Modifier = Modifier,
    content: CardListGroupScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        CardListGroup(content = content)
    }
}

/** 行首图标：与 COUI 偏好行保持同一 24dp 与 10dp 间距。 */
@Composable
internal fun CouiIcon(icon: ImageVector, enabled: Boolean = true) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.padding(end = 10.dp).size(24.dp),
        tint =
            if (enabled) COUITheme.colorScheme.labelPrimary
            else COUITheme.colorScheme.labelTertiary,
    )
}

/** 行尾次要文字（状态、数值）。 */
@Composable
internal fun CouiValueText(text: String, enabled: Boolean = true) {
    Text(
        text = text,
        style = COUITheme.textStyles.bodyS,
        color =
            if (enabled) COUITheme.colorScheme.labelSecondary
            else COUITheme.colorScheme.labelTertiary,
    )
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
        summary = summary,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
    )
}

/** 跳转行（右侧箭头）。 */
@Composable
internal fun CouiArrow(
    icon: ImageVector,
    title: String,
    summary: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    valueText: String? = null,
) {
    ArrowPreference(
        title = title,
        summary = summary,
        onClick = onClick,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = { if (valueText != null) CouiValueText(valueText, enabled) },
    )
}

/**
 * 只读信息行：标题 + 说明 + 行尾内容，不响应点击。
 *
 * [endActions] 用于放状态文字或自定义色块（如选中圈颜色样本）。
 */
@Composable
internal fun CouiInfo(
    icon: ImageVector,
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    endActions: (@Composable RowScope.() -> Unit)? = null,
) {
    BasicComponent(
        title = title,
        summary = summary,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = endActions,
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
        summary = summary,
        valueText = valueText,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        valueRange = valueRange,
        steps = steps,
        // @author bomo 原生 ColorOS 滑条不画步进圆点；我们的滑条步进动辄几十上百档，
        // 画出来会变成一串珠子，所以步进点一律关掉。真要标刻度（如「推荐值」）
        // 就传 [keyPoints]：只画这几个点，并且拖到附近会自动吸附。
        showKeyPoints = keyPoints != null,
        keyPoints = keyPoints,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/** 下拉选择行（COUI 原生 spinner，展开为就地浮层）。 */
@Composable
internal fun CouiSpinner(
    icon: ImageVector,
    title: String,
    summary: String?,
    entries: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelectedIndexChange: (Int) -> Unit,
) {
    OverlaySpinnerPreference(
        items = entries.map { DropdownItem(text = it) },
        selectedIndex = selectedIndex.coerceAtLeast(0),
        title = title,
        summary = summary,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        onSelectedIndexChange = onSelectedIndexChange,
    )
}
