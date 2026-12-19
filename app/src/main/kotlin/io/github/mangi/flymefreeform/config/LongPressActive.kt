package io.github.mangi.flymefreeform.config

/**
 * @author bomo 长按静音/暂停播放的「生效判定」。
 *
 * 2026-12-19 从 [ModuleSettingsSnapshot] 搬出来：迷你小窗与贴边浮标条拆成两套独立开关后，
 * 快照里要多 4 个 effective 属性 + 2 个聚合属性，把 `ModuleSettingsSnapshot.kt` 顶出了行数基线，
 * 而它们本质只是「大类总闸 && 开关」的纯派生读，放在扩展文件里语义不变。
 *
 * 口径：静音/暂停都受 `categoryZoomEnabled`（小窗大类总闸）约束，总闸关掉一律视为未生效，
 * 这样总闸一关 [hook.zoom.MiniWindowMute] 会走 releaseAll，不会留下静着的应用。
 */
internal val ModuleSettingsSnapshot.miniLongPressMuteActive: Boolean
    get() = categoryZoomEnabled && miniLongPressMute

internal val ModuleSettingsSnapshot.miniLongPressPauseActive: Boolean
    get() = categoryZoomEnabled && miniLongPressPause

/** 贴边浮标条（应用浮标）独立的一套，与迷你小窗互不影响。 */
internal val ModuleSettingsSnapshot.floatStripLongPressMuteActive: Boolean
    get() = categoryZoomEnabled && floatStripLongPressMute

internal val ModuleSettingsSnapshot.floatStripLongPressPauseActive: Boolean
    get() = categoryZoomEnabled && floatStripLongPressPause

/** 两套里任意一个静音生效：决定是否需要回收 per-uid 增益。 */
internal val ModuleSettingsSnapshot.longPressMuteActive: Boolean
    get() = miniLongPressMuteActive || floatStripLongPressMuteActive

/** 两套里任意一档生效（含暂停）：决定 [ModuleSettingsSnapshot] 下长按链路是否要挂起来。 */
internal val ModuleSettingsSnapshot.longPressAnyActive: Boolean
    get() = longPressMuteActive || miniLongPressPauseActive || floatStripLongPressPauseActive
