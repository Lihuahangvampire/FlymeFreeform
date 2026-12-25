package io.github.mangi.flymefreeform.framework

import io.github.mangi.flymefreeform.config.ModulePreferences

/**
 * 气泡通知展开条数的写入口。
 *
 * 单独成文件是因为 [FrameworkConnectionRepository] 已顶到行数门禁基线（只许变瘦），
 * 写法和既有 `setBubble*` 完全一致：改配置快照后由 [updateSettings] 统一下发。
 */
internal fun FrameworkConnectionRepository.setBubbleMaxExpanded(count: Int) =
    updateSettings {
        it.copy(bubbleMaxExpanded = ModulePreferences.coerceBubbleMaxExpanded(count))
    }