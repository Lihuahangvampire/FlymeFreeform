package io.github.mangi.flymefreeform.ui.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.ArrowPreference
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

/**
 * 行尾次要文字（状态、数值）。长文本单行截断：行高固定，列表不会被撑歪。
 *
 * 占满「值」这一格并右对齐（由调用方给 `weight(1f)`）：长短不一的文案（`未选择` / `切换窗口形态`）
 * 都贴着后面的 `?` 收口，说明入口就落在同一条竖线上；标题再长也只是把这一格挤窄、省略号收尾，
 * 不会像写死宽度那样把 `?` 压成一根竖条。
 */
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
            if (enabled) COUITheme.colorScheme.labelSecondary
            else COUITheme.colorScheme.labelTertiary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 行尾一簇：`值 … ?`。整簇占满行尾剩下的宽度，`?` 因此始终贴着行尾、且大小固定 28dp。
 *
 * 之前把「值」写成固定 104dp：标题一长（`触发热区形状` / `横屏小窗位置`）整簇超出可用宽度，
 * Compose 按顺序压缩子项，最后那个 `?` 被压成 24px 的竖条。改成「值」可伸缩、`?` 不参与压缩。
 */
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
        // 说明统一收进行尾 `?`（见 CouiHelpMark），不占行高。
        summary = null,
        enabled = enabled,
        startAction = { CouiIcon(icon, enabled) },
        endActions = { summary?.let { CouiHelpMark(it) } },
    )
}

/** 跳转行（右侧箭头）。[summaryPinned] 见 [CouiSwitchRow]。 */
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

/**
 * 只读信息行：标题 + 行尾内容，不响应点击；说明走 `?`。
 *
 * [endActions] 用于放状态文字或自定义色块（如选中圈颜色样本）。
 * [summaryPinned] 给「状态」用（版本号、连接状态），照旧显示在标题下。
 */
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
        // @author bomo 原生 ColorOS 滑条不画步进圆点；我们的滑条步进动辄几十上百档，
        // 画出来会变成一串珠子，所以步进点一律关掉。真要标刻度（如「推荐值」）
        // 就传 [keyPoints]：只画这几个点，并且拖到附近会自动吸附。
        showKeyPoints = keyPoints != null,
        keyPoints = keyPoints,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/**
 * 下拉选择行：行尾显示当前值，点开是一张选项卡。
 *
 * 为什么不用 COUI 的 `OverlaySpinnerPreference`：那个组件的槽位只有 startAction / bottomAction，
 * 没法把说明收成行尾 `?`（插在行首会把标题挤得和同卡其它行不对齐）。这里用跳转行 + 选项卡，
 * 行尾槽位就能放「当前值 + ?」，和开关行、滑条行的说明入口对齐。
 */
@Composable
internal fun CouiSpinner(
    icon: ImageVector,
    title: String,
    summary: String?,
    entries: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelectedIndexChange: (Int) -> Unit,
    /** 行尾显示的值；默认用选中项文本，选项文案太长时由调用方给短标签。 */
    valueText: String? = entries.getOrNull(selectedIndex),
) {
    val overlay = LocalCouiOverlay.current
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Box(modifier = Modifier.onGloballyPositioned { anchor = it.boundsInRoot() }) {
        ArrowPreference(
            title = title,
            summary = null,
            onClick = {
                overlay?.showMenu(
                    items = entries,
                    selectedIndex = selectedIndex,
                    enabled = enabled,
                    anchor = anchor,
                    onSelect = onSelectedIndexChange,
                )
            },
            enabled = enabled,
            startAction = { CouiIcon(icon, enabled) },
            endActions = { CouiTrailingValue(valueText.orEmpty(), summary, enabled) },
        )
    }
}
