package io.github.mangi.flymefreeform.framework

import io.github.mangi.flymefreeform.config.BubbleSettingChange
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.applyBubbleSetting

/**
 * 气泡 v4 设置的唯一写入口。
 *
 * 单独成文件是因为 [FrameworkConnectionRepository] 已顶到行数门禁基线（只许变瘦）：
 * 设置页把每条修改封成 [BubbleSettingChange]，这里统一走 updateSettings 下发快照。
 */
internal fun FrameworkConnectionRepository.setBubbleSetting(change: BubbleSettingChange) =
    updateSettings { applyBubbleSetting(it, change) }

internal fun FrameworkConnectionRepository.setBubbleMaxExpanded(count: Int) =
    updateSettings {
        it.copy(bubbleMaxExpanded = ModulePreferences.coerceBubbleMaxExpanded(count))
    }