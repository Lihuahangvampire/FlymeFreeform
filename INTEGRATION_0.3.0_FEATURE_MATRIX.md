# 功能对照表 · 增量（0.3.0 第二批）

> 只追加本批新增/改判的行，不重写整份。字段口径同 `INTEGRATION_0.3.0_REPORT.md`。
> 判定取值：已有 / 已修 / 缺失 / 不适用 / 冻结区 / 待真机

| 模块 | 项 | 上游来源 | 判定 | 本仓落点 | 本批动作 |
| --- | --- | --- | --- | --- | --- |
| 工具 | 最近文件面板 | Free `afd8b1f` | 已修 | `platform/coloros/ColorOsToolCatalog.kt` | `7a8ec1c`（上批） |
| 锁屏 | 滑动输入状态机 | Oupao `4712`~`4716` | 已修 | `hook/keyguard/KeyguardSlideHook.kt` | `4c8322f`（上批） |
| 角区 | SystemUI SPY 抢流 | Free `8bd0bc9` | 已有（更严格：恒关） | `hook/SystemUiHookInstaller.kt:91-95,132` | 无改动，出证据 |
| 角区 | 抢流限 C17 | Free `203fdb6` | 冻结区/差异记录 | `platform/coloros/ColorOsFreeformCoordinator.kt:293` | 不并入，写明一行改法 |
| 通知 | 滚动通知滚完收回 | Free `5cb561e` | 已有 | `hook/notify/StatusTickerController.kt:84,103,112,120,130` | 无改动 |
| 通知 | 面板展开即停 | Free `2e1fc55` | 待真机（V-02） | `hook/notify/StatusTickerController.kt` | 无改动 |
| 通知 | 气泡触摸区裁圆 | Free `cb70022` | 缺失（系统侧 hook） | `hook/notify/bubble/`（无 title、无 touchRegion） | 挂起，下一轮第一项 |
| 通知 | 气泡到点消失 | Free `e1a814a`/`bfd8f7a` | 已有 | `BubbleTimeoutAction.DOCK`/`DIM`/`DISMISS` | 无改动 |
| 小窗 | 自动收窗残留 | Free `0cfdb0c` | 待真机（V-04） | `AutoDockPolicy` | 无改动 |
| 手势 | 桌面手势双类名 | origin `6e64c34` / Flyna `2a1b3ce` | 已有 | `hook/LauncherHookInstaller.kt:49,308` | 无改动 |
| 手势 | 侧滑上滑被提前取消 | Free `022dd31` | 待真机（V-03） | `SideSwipeMath.UPWARD_FACTOR` | 无改动 |
| 小窗 | 窗口数量上限 | Free `758e000` | 缺失（P3-A） | — | 未做 |
| 通用 | 启动检查更新 | Free `4f11d2d` | 缺失（P2） | `UpdateCheck`（仅 UI 调用） | 未做 |
| 系统 | 字母索引 | origin 5 提交 | 缺失（P3-C） | — | 未做 |

## 第三批（P2 补全）

| 模块 | 项 | 上游来源 | 判定 | 本仓落点 | 本批动作 |
| --- | --- | --- | --- | --- | --- |
| 通用 | 启动时检查更新 | Free `4f11d2d` | 已实现 | `update/UpdateLaunchCheck.kt`、`FlymeFreeformApplication.kt`、`ui/UpdateCard.kt` | `fee2f4b`（含真机 A-07~A-11 验证） |
| 小窗 | 窗口数量上限 | Free `758e000` | 已有（上轮误判缺失，本轮改判） | `config/ModulePreferences.zoomMaxWindows` + `ui/ZoomLimitCard.kt:29` + `hook/zoom/FlexibleWindowLimitHook.kt:132-138` | 无改动，档位上限差异记表 4 |

## 第四批（面板入口补全）

| 模块 | 项 | 上游来源 | 判定 | 本仓落点 | 本批动作 |
| --- | --- | --- | --- | --- | --- |
| 侧边栏 | 面板内点「最近文件」→ 真实文件面板 | Free `afd8b1f`（本仓多一条入口，需补全） | 已修复 | `platform/coloros/SidebarToolClickRedirect.kt`、`ColorOsToolCatalog.openRecentPanel`、`hook/SidebarHookInstaller.kt` | `c9f5d53`（钩子 `count=1`；点按效果走 V-07） |

> 第四批判定更正：上述「面板入口补全」经用户反馈与复验确认属误判（原厂路径本来就正常），
> 已在 `3ad43a0` 撤销，`SidebarToolClickRedirect.kt` 删除，`SidebarHookInstaller` 回到
> `c9f5d53^`。本表保留原行以便追溯，不再作为「已修复」计入。

## 第五批（P3-A 小窗落点）

| 模块 | 项 | 上游来源 | 判定 | 本仓落点 | 本批动作 |
| --- | --- | --- | --- | --- | --- |
| 小窗 | 竖屏小窗默认落点居中 | Free `b61afc2` | 已实现（本机原生已居中，钩子在本机 dormant） | `hook/zoom/ZoomCenterHook.kt`、`hook/zoom/ZoomCenterGeometry.kt`、`hook/SystemServerHookInstaller.kt`（`ZOOM_CENTER`） | `491947a`；真机实测左边距 123 / 右边距 121（§18），APPLIED 需 `screenType != 1` 机型（V-08） |

## 第六批（表 2 复核）

| 模块 | 项 | 上游来源 | 判定 | 本仓落点 | 本批动作 |
| --- | --- | --- | --- | --- | --- |
| 全表 | 表 2「缺失 74 项」逐项复核 | PLAN_0_3_1 表 2 | 20 项有证据、18 项仍缺、5 项部分、1 项待上游参数 | `AUDIT_0_3_1_TABLE2.md` | 本轮文档批次；18 项缺口排入下一轮入口 |

| 第七批 43b4880 | 小窗多开：钩 moveAllZoomTaskToBack，仅拦 enterZoomWindow 的非空参数调用，hideZoomWindow(null) 放行 | 反编译 oplus-services.jar 定位 | C16 待 V-11 手指验证 |

| 第八批 8722cbe | 迷你浮窗停靠：钩 getDefaultMiniRect(6)/getDefaultMulitMiniRect(4)，仅在本模块收起的时间窗内改写落点；算法 = 右上角起、从右往左、排满换行 | 反编译 FlexibleTaskController L4289/L11268/L11465 | C16 待 V-15 手指验证 | `hook/zoom/MiniDockHook.kt`、`config/MiniDockLayout.kt` |

| 第九批 db9d249 | 迷你浮窗间隙改取原厂 `getLeftRightLimitInMini`；`collapseAllToMini` 延迟 450ms + 窗数校验，修「开第二扇时第一扇被误收」 | `hook/zoom/MiniDockHook.kt`、`hook/OutsideTapCloseHookInstaller.kt` |

| 第十批 b428851 | 扇形菜单位于前台时跳过「点窗外」判定（穿透触摸误收）；真机 adb 复现并对照验证 | `hook/ModuleOverlayState.kt`、`hook/OutsideTapCloseHookInstaller.kt`、`platform/coloros/ColorOsFreeformCoordinator.kt` |

| 第十一批 38cca49 | 迷你浮窗「填空」：已停靠的浮窗原地不动（`KEEP_l…`），新窗填第一个空位；占位去重 + 剔除本扇；记账键改字符串。真机 4 轮验证：872 → 504 → 136，挖洞后新窗回到 504 | `hook/zoom/MiniDockHook.kt`、`config/MiniDockLayout.kt`、`config/MiniDockAllocator.kt`；单测 14 例全绿 |

| 第十二批 0fe5d5f | 收起动画改走原厂 `switchStateAll(2, reason)`：多扇统一做 startRect→finishRect 位移 + startScale→finishScale 缩放；生效校验放 700ms 后并按 flag 0 判残留；清 1024/2097152/interruptZoomToMini 残标。真机 3 轮：3 扇统一动画一次到位 872/504/136，无二次原地弹入 | `hook/OutsideTapCloseHookInstaller.kt`；单测 30 例全绿（MiniDock 14 + OutsideTap 16） |

| 第十三批 f40465e | 修「滑过去落定后又整体刷新一次」：`switchStateAll` 生效校验从「flag 0 有无残留」改为「`getAllFlexibleTasksByFlag(1)` 已到位数量 >= expected」，延迟 700→1000ms；不再误判后补一遍逐扇 `changeFullToMiniWindow`（该路径唯一收尾必带 350ms 原地放大）。真机：2 扇 504/872、3 扇 136/504/872 一次到位，日志全程无 `updateFlexibleWindowTask resize` / `startFlexibleChangeAnimation` | `hook/OutsideTapCloseHookInstaller.kt`；单测 30 例全绿；`gate_exit=0`；`freeze_hits=0` |

| 第十四批 130a94d | 单扇收起改走 `switchStateAll`：去掉 `expected>=2` 门槛，消除逐扇路径「flag 19 先 hide 再从 0.3 放大」的「消失后弹出」。真机单扇 startRect 原位→finishRect 872 有位移，两扇 504/872 回归正常，均无 resize 与二次弹入 | `hook/OutsideTapCloseHookInstaller.kt`；单测 30 例全绿；`gate_exit=0`；`freeze_hits=0` |

| 第十五批 68dc04f | 收起幂等门禁：修「双击窗外小窗变小变大来回两三次」。`collapseNow` 加 900ms 时间窗 + `getAllFlexibleTasksByFlag(0)==0` 门禁，重复请求打 `GESTURE_COLLAPSE_SKIP_DUPLICATE` / `SKIP_NO_FULL`。真机双击只出一次 `startFlexibleTaskToMiniAnimations`，(123,334-1363,2538)→(872,140-2112,2344) | `hook/OutsideTapCloseHookInstaller.kt` |

| 第十六批 3f25460 | 窗外手势改「手势位 → 功能」模型：`WindowGestureAction{None/Close/MiniFloat/MiniBubble/Home}`，窗外单击/双击各自一个键；旧双档一次性迁移（`migrateLegacyOutsideTap`）；引擎 `finish` 返回 `TapKind`，双击位有动作时单击挂起 300ms 由 `consumePendingSingle` 取走；界面两条旧下拉换「单击窗外 / 双击窗外」，删「快速上滑切换为迷你窗」死开关。真机：单击 745ms 后收迷你一次到位；双击只出一次 `OUTSIDE_CLOSE_ALL_DONE_n1`，无 `switchStateAll` | `config/WindowGestureAction.kt`、`config/ModulePreferences.kt`、`config/ModuleSettingsSnapshot.kt`、`gesture/OutsideTapGestureEngine.kt`、`hook/OutsideTapCloseHookInstaller.kt`、`framework/WindowGestureSettings.kt`、`ui/SettingsCards.kt`、`ui/ZoomTab.kt`、`ui/ControlScreen.kt`、`ui/FlymeFreeformNavHost.kt`、`MainActivity.kt`；单测 40 例全绿；`gate_exit=0`；`freeze_hits=0` |

| 第十七批 a653b00 | 「关闭小窗」与迷你浮窗解耦：新键 `close_includes_mini_v1`（默认否）＋`closeAll` 按 `getAllFlexibleTasksByFlag(2)`（flag 语义 0=全表 / 1=mini / 2=全屏）取目标＋`dispatch`/`closeIfStillValid` 贯穿开关；界面「同时关闭迷你浮窗」仅在有关闭位时出现。真机：默认只关全屏小窗、mini 原位保留（`PLAN_n1_inc0_st1`）；开关打开两扇一并清空 | `config/ModulePreferences.kt`、`config/ModuleSettingsSnapshot.kt`、`framework/WindowGestureSettings.kt`、`hook/OutsideTapCloseHookInstaller.kt`、`ui/SettingsCards.kt`、`ui/ZoomTab.kt`、`ui/ControlScreen.kt`、`ui/FlymeFreeformNavHost.kt`、`MainActivity.kt`、`res/values*/strings.xml`；单测 40 例全绿；`gate_exit=0` |

| 第十八批 —— | 手势体系一次性收口：动作位三档扩五档（`None/Close/MiniFloat/MiniBubble/Home`，`isReachable` 恒真、下拉五档全暴露）＋B5 回桌面（窗外反射 `mContext` 起 HOME；小白条侧 SystemUI 就地起 HOME，不绕广播）＋B4 迷你气泡（`notifyFlexibleTaskEvent(taskId,2002,null)` → `startMinimize`+`exitFloatWindow(source=2)`，系统自摆位置、不走 `MiniDockAllocator`）＋B6 并发静默（`switchAllToMini` 前置 `isSwitchingToZoom` → `OUTSIDE_MINI_SWITCH_BUSY`）＋B2 小白条（`NavHandleTapHook` 旁听 `OplusNavigationHandle#handleValidTouchEvent`，纯逻辑 `NavHandleGestureEngine`，私有广播过 system_server）＋「同时关闭迷你浮窗」出现条件扩到四位置任一选关闭 | 反编译 `FlexibleTaskController` L8140 `notifyFlexibleTaskEvent` / L8174 `case 2002`；真机 `378f0d32` | C16 真机：回桌面通过、单击小白条收迷你（298×530 @872）通过、双击广播通过、双击收气泡通过（`OUTSIDE_BUBBLE_DONE_n1`）；B6 仅代码+单测级 | `config/WindowGestureAction.kt`、`config/WindowGestureEffective.kt`（新，7 个 internal 扩展属性）、`gesture/NavHandleGestureEngine.kt`（新）、`hook/NavHandleTapHook.kt`（新）、`hook/ColorOsNavHandleTapBridge.kt`（新）、`ui/WindowInteractionCard.kt`（新，从 SettingsCards 拆出）、`hook/OutsideTapCloseHookInstaller.kt`、`hook/SystemUiHookInstaller.kt`、`hook/SystemServerHookInstaller.kt`、`ui/SettingsCards.kt`(804)、`res/values*/strings.xml` | 单测全绿（新增 `NavHandleGestureEngineTest` 9 例）；`gate_exit=0`；`freeze_hits=0`；`SettingsCards.kt` 977→804、`ModuleSettingsSnapshot.kt` 1326→1255 |
| 第十九批 —— | 小窗自己的底部白条（与全局导航条分家）：用户澄清「小白条」是小窗窗口下方那条、不是系统导航条，故新增两个独立手势位 `window_gesture_zoom_handle_single/double_v1`（五档同前，默认无动作）。落点先挂 `FlexibleCaptionView#dispatchTouchEvent` 旁听，真机证伪（点标题条有日志、点白条无），实际只走 `FlexibleTaskController$TouchListener#onPointerEvent`；遂删掉 caption 死通道，改在 `onPointerEvent` 内先判白条带（窗口中心 ±20% 宽、下沿 -6dp~+16dp），命中即用独立 `NavHandleGestureEngine`，不再参与「窗外点击」，两档都无动作时不介入 | 反编译 `FlexibleCaptionView`（`dispatchTouchEvent` L635、`mBottomHandleView`）+ `FlexibleTaskCaptionView`（无覆盖）；真机 `378f0d32` 探针日志 `OUTSIDE_DOWN_r620_2046` 证明白条只走 TouchListener | 装机+zygote 已重启、`HANDLE_TAP_READY` 已打、设置页六行就位；端到端点击未验（测试机无障碍菜单占位，脚本造不出普通小窗） | `config/WindowGestureRead.kt`（新，从快照拆出读取+迁移）、`hook/OutsideTapCloseHookInstaller.kt`(1402)、`config/ModulePreferences.kt`、`config/ModuleSettingsSnapshot.kt`、`config/WindowGestureEffective.kt`、`framework/WindowGestureSettings.kt`、`ui/WindowInteractionCard.kt`、`ui/ZoomTab.kt`、`ui/ControlScreen.kt`、`ui/FlymeFreeformNavHost.kt`、`MainActivity.kt`、`res/values*/strings.xml` | 单测全绿；`gate_exit=0`；`freeze_hits=0` |

| 第十九批收口 —— | 白条带位置纠正 + 菜单「呼不出」结案：①菜单从 swipe 到真正上屏要 2～3 秒（`VRI[FlymeFreeformCornerOverlay] draw finished` / `OplusScrollToTopManager ... change focus to true`），前几轮截图都抢在 addView 之前，菜单本身无回归；②探针日志 `OUTSIDE_DOWN_r620_2049_hY_UP_b123_334_1117_2102_d3.5` 证明白条在窗口**内部**、条心距底边约 15dp，带从 `bottom-6dp~+16dp` 改为 `bottom-26dp~+8dp`；判定函数由布尔改 `handleBandReject` 返回原因串，DOWN 时与 bounds/density 合并成一条日志（规避 `onDiagnostic` 900ms 节流） | 真机 `378f0d32` 日志 `b123_334_1117_2102_d3.5` + `2049` | C16 真机端到端通过：菜单 → 电话小窗（bounds 123,334-1117,2102）→ 点白条 `(620,2049)` → `_hOK` → 收成右上角迷你浮窗 | `hook/OutsideTapCloseHookInstaller.kt`(1413) | 单测全绿；`gate_exit=0`；`freeze_hits=0` |

| 第二十批 —— | 小窗页按「手势作用对象」重新分组：导航条两档 + 自动贴边并与「平行小窗」合成「拓展功能」卡；窗口自身的六项（侧边拖拽全屏、窗外单击/双击、小白条单击/双击、同时关闭迷你浮窗、长按迷你窗）归入「小窗手势」卡；原「窗口交互」卡删除。三处改名：拖小窗左右边缘变全屏→小窗侧边拖拽全屏、单击窗外→窗外单击、双击窗外→窗外双击 | — | 装机逐屏核对：小窗手势七行、拓展功能五行均就位；行为未动 | `ui/ZoomGestureCard.kt`（新，从 SettingsCards 拆出，179 行）、`ui/ExtensionCard.kt`（新）、`ui/WindowInteractionCard.kt`（删）、`ui/SettingsCards.kt`(780)、`ui/ZoomTab.kt`、`res/values*/strings.xml` | 单测全绿；`gate_exit=0`；`freeze_hits=0` |
| 第二十一批 ab3a1a0 | 长按拆两条 + 两处改名「同步」：①新键 `zoom_float_strip_long_press_mute/pause_v1` 只服务贴边应用浮标条，旧 `zoom_mini_long_press_*` 收窄为迷你小窗本体；`MiniWindowMute` 加 `SOURCE_PILL` 分流，`PillTouchMuteHook` / `FloatHandleMuteHook` 的 `isActive` 改读 floatStrip，`releaseAll`/`muteActive` 改两套任一（避免残留静音 uid）；②「同时关闭迷你浮窗」→「同步关闭迷你浮窗」，「小窗侧边拖拽全屏」移到其下方；③长按一行拆成「长按迷你小窗」「长按应用浮标条」两行独立三档 | — | C16 真机：八行顺序与文案就位；浮标条选「静音」时同屏迷你小窗仍为「关闭」，两条互不影响；核对后改回默认 | `config/ModulePreferences.kt`、`config/ModuleSettingsSnapshot.kt`、`config/LongPressActive.kt`（新，4 个 effective + 2 个聚合扩展属性）、`framework/FrameworkConnectionRepository.kt`、`hook/zoom/MiniWindowMute.kt`、`hook/zoom/PillTouchMuteHook.kt`、`hook/zoom/FloatHandleMuteHook.kt`、`platform/coloros/ColorOsFreeformCoordinator.kt`、`ui/ZoomGestureCard.kt`、`ui/ZoomTab.kt`、`ui/ControlScreen.kt`、`ui/FlymeFreeformNavHost.kt`、`MainActivity.kt`、`res/values*/strings.xml` | 单测全绿；`gate_exit=0`（三处越线文件压回基线内）；`freeze_hits=0` |

| 第二十二批 —— | 浮窗手势按「位置 × 手势」重建：①先反编译 `oplus-services.jar` 拿系统真实矩阵（浮窗底部 flag10 只有上滑关闭/下滑全屏/左右甩收浮标/拖动缩放，单击双击长按皆空；外圈 flag11 拖动移窗；四角 flag4/6 上滑收迷你、下滑还原、拖动对角缩放；窗外单击隐藏浮窗；迷你窗单击展开/上滑关闭/拖动移动/拖到边缘变浮标），判定全在 ACTION_UP，MOVE 只做缩放跟随；②`TapKind` 加 `Long`，`NavHandleGestureEngine.finish` 超长按改返回 `Long`，新键 `window_gesture_zoom_handle_long_v1` 串通配置链，`applyHandleTap` 补 `Long` 分支（不消费原厂事件）；③设置页改为一张卡一个交互位置：浮窗底部（单击/双击/长按可配 + 4 条只读）、四角与侧边（4 条只读 + 侧边拖拽全屏开关）、窗口外（窗外单击/双击 + 2 条只读 + 同步关闭迷你浮窗）、迷你窗与浮标（4 条只读 + 两条长按）；④「小窗小白条单击/双击」改名「浮窗底部单击/双击」，说明里点明系统叫「浮窗底部」及与全局导航条的区别 | `FT`(`getGestureMode` L687-710、`startGestureUpOrDown` L722、`startGestureLeftOrRight` L833)、`FPH.onPointerEvent`、`FTSA` L1180-1201、`FCV.getFlexibleTaskActionFlag`；阈值上滑 |yVel|>高×0.6 且 Δy>75dp、下滑 Δy>45dp、左右甩 |xVel|>宽×0.3 且 Δx>32dp、角上滑 Δy>100dp | C16 真机 378f0d32：四张卡逐屏就位（`za4.png` 浮窗底部三行可配+四行只读）；把长按临时设为「关闭小窗」后长按使浮窗消失而非单击位的「收成迷你浮窗」，证明走 `Long` 分支；验证后恢复用户原配置 | `gesture/OutsideTapGestureEngine.kt`、`gesture/NavHandleGestureEngine.kt`、`config/WindowGestureRead.kt`、`config/ModulePreferences.kt`、`config/ModuleSettingsSnapshot.kt`、`config/WindowGestureEffective.kt`、`framework/WindowGestureSettings.kt`、`hook/OutsideTapCloseHookInstaller.kt`、`ui/ZoomGestureCard.kt`、`ui/ZoomTab.kt`、`ui/ControlScreen.kt`、`ui/FlymeFreeformNavHost.kt`、`MainActivity.kt`、`res/values*/strings.xml`、`test/.../NavHandleGestureEngineTest.kt` | 单测 332 条全绿（长按例改名断言 `TapKind.Long` + 新增「长按不挂起单击」）；`gate_exit=0`（快照压注释回 1279 基线）；`freeze_hits=0` |

### 第二十二批补充（2026-12-19）：浮窗底部上滑改可配

| 位置 | 手势 | 之前 | 现在 |
|---|---|---|---|
| 浮窗底部 | 上滑 | 模块强制重映射成「收成迷你窗」（不可选） | 可配两档：关闭小窗（默认，＝系统原生）/ 收成迷你浮窗 |
| 浮窗底部 | 上滑的落地通道 | 只改 `getGestureMode` 返回值 | 关闭档**纯透传**（原生 mode 0 自带关窗，模块不碰触摸事件，`45f0389` 删掉了先前多余的 UP 抢先关）；迷你档仍走原厂重映射成 4 |
| 浮窗底部 | 上滑＝关闭的依据 | 反编译推断 | 系统「操作教程」第 1 页原文「快速上滑关闭 — 从浮窗底部快速上滑，关闭浮窗」（`zs1.png`） |

附带：删除死键 `handle_swipe_up_to_mini_enabled`（其语义即上表这一格，已由新键接管）。
| 第二十三批（2026-12-19） | ①删除「窗口外」两行假的只读标注（C16 反编译的「单击→隐藏浮窗」在 C17 真机上不成立），换成一行准确的「窗外点击→交给下方应用」；②所有手势位默认值统一回系统原生（窗外单击从「关闭小窗」改为「无动作」），下拉里给原生那一档加「（原生）」后缀，模块新增项在摘要里写「模块新增」；③「迷你窗与浮标」前四行改为「对谁做什么」的写法（单击迷你浮窗→放大回浮窗 / 上滑迷你浮窗→关闭浮窗 / 拖动迷你浮窗→移动位置 / 拖迷你浮窗到边缘→收为边缘浮标条） | C17 用户实测：无模块时窗外单击与双击都直接操作下方应用，小窗无变化；本仓 zl4.png/zl6.png 同样反证 | C16 真机装包＋重启 zygote：zs_ui2.png（原生后缀不掉行宽）、zs_ui4.png（窗口外只剩一行真话）、zs_ui5.png（迷你卡新文案）、zs_b.png→zs_c.png（点窗外仍关闭，无回归）；单测 333 全绿，gate_exit=0，6c278b3 |
| 第二十四批（2026-12-20，0.3.3） | ①查清系统「交换应用」的实现：唯一入口 `FlexibleTaskController#handleFlexibleExChange(task, source)`，两个调用点 —— 菜单 `notifyFlexibleTaskEvent(2004)` → `fromMenu`、迷你浮窗双击 → `fromMiniDoubleTap`（即系统原生就把双击迷你浮窗绑成交换）；内部流程 = 取浮窗下方全屏任务 → 逐条判空（桌面/锁屏/画布/同包/已有交换在跑，命中即 toast 返回）→ `setFullTaskChangingToMini(true)` + 5 秒兜底 → 多窗先 `switchStateAll(2,"DelayForExchange")` 再让浮窗变全屏 → `finishTransition` 判 type 6 后 `changeFullToMiniWindow` 播 350ms `FlexibleExChange` 弹簧动画把全屏应用收成迷你浮窗。②新增第六档动作 `Exchange(5)`，执行只投 `notifyFlexibleTaskEvent(taskId, 2004)`，不自己拼动画；落地 `hook/zoom/WindowGestureExchange.kt`（新）+ 两处分派 + 两张卡的选项表 + 中英文案。③判定「呼出最近任务时小窗不动」为系统设计非 bug：`moveTaskToFront` 每次前台变更都调 `setFlexibleTaskAlwaysOnTopIfNeed` → `setAlwaysOnTopOnly(true)`；`prepareSurfaces` 对 recentsTransition 进浮窗显式 `return` 不缩放；模块 recents hook 只隐藏迷你卡片 | `FTC.handleFlexibleExChange` L8114、L8036（`case 2004`）；`FTCV` L317（`fromMiniDoubleTap`）；`FTC.changeFullToMiniWindow` L4131 / `moveTaskToFront` L4193 / `resetFlexibleTaskAfterChangeAnim` L5378（flag 19）；`FTTC.finishTransition` L847；`FWMS.setFlexibleTaskAlwaysOnTopIfNeed` L3478-3509、`prepareSurfaces` L3511-3534（`isRecentAnimToMini` → do not scale）、`handleKeyGestureEvent` L6408-6424（case 209 = 交换/切浮窗） | C16 真机 378f0d32 装 0.3.3(106)+重启 zygote：设置页下拉出现六项含「与下方应用交换」（s7.png）；设为交换后系统设置全屏+小窗浮其上（s10.png），点窗口上方 (620,200) → 模块 `EXCHANGE_DONE` + 系统 `handleFlexibleExChange fullTask=com.android.settings.root` + `startFlexibleTask ExChange Animation` + `onAnimationEnd`，截图 s14.png 为「模了个块全屏 + 设置迷你浮窗」，与菜单交换表现一致；最近任务复验 r3.png 浮窗 bounds 不变；配置已复原为「关闭小窗」（ui6.xml）；单测 333/0/0，gate_exit=0 | `config/WindowGestureAction.kt`、`hook/zoom/WindowGestureExchange.kt`（新，152 行）、`hook/OutsideTapCloseHookInstaller.kt`（1452，抽文件压回 1500 硬上限内）、`ui/ZoomGestureCard.kt`、`ui/ExtensionCard.kt`、`res/values*/strings.xml`、`gradle.properties`（0.3.3 / 106） | 单测 333 全绿；`gate_exit=0`；`freeze_hits=0` |
