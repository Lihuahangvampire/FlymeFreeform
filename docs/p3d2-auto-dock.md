# P3-D2 上滑回桌面自动收成贴边浮标

> 目标：名单里的应用在全屏状态下「上滑回桌面」，自动收成贴边浮标继续跑，而不是被打断。
> 状态：**已在真机（PKJ110 / ColorOS 17 / Android 17）验收通过**。

## 1. 为什么走这条路

Free 4.1.5 的 `AutoDockHook` 把入口定在
`ActivityTaskManagerService#setLastResumedActivityUncheckLocked(ActivityRecord, String)`：
手势上滑回桌面最后一定落成一次「桌面成为前台」，此刻应用任务还在任务树里、bounds 仍是全屏，
既拿到要收的目标，也拿到收窗动画的起点。

更早的入口（`startHomeActivity`、`ActivityStarter` 里的 HOME intent）是死路：那一刻焦点任务表
已经是 `?|f0v0z0`，找不到要收的任务。不要再加回来。

## 2. 分层

| 层 | 文件 | 职责 |
| --- | --- | --- |
| 判定 | `hook/zoom/AutoDockPolicy.kt` | 桌面包名集合；「新前台是桌面 + 上一个前台在名单里」才收 |
| 调度 | `hook/zoom/AutoDockHook.kt` | 挂前台观察钩子、按 `ConfigSnapshot` 判定、把任务交给执行器；Debug 通道 |
| 执行 | `platform/coloros/ColorOsAutoDock.kt` | 找任务 → 建浮标 → 迁移任务状态，失败回退两步链路 |

只在「回到桌面」这一种切换上接管：切到别的应用、锁屏、应用互跳都不触发。
手势场景下桌面在前台切换时只是刚露头（用户可能还要停在右上角热区变迷你、或停在最近任务总览），
所以前台钩子只记下待收任务，等 `Transition#finishTransition(ActionChain)` 转场结束
（只认 `mType=OPEN/TO_FRONT`）且前台仍是桌面时才真正收窗。

## 3. 主路径与兜底

主路径（`directToFloat`）：

1. `FloatHandleController#createFloatHandleInfo(..., task)` 造 `FloatHandleInfo`；
   `FlexibleTaskInfo` 的 `launchBounds` **故意留空**，让点浮标时系统按屏幕比例重算普通小窗尺寸
   （填 `calcFlexibleInfo` 的结果会得到迷你窗尺寸，就是「点开极小窗」的根因）。
2. `addFloatHandle(info, 1, true)` —— 第三参 `needGrowthAnim` **必须 true**，
   传 false 时窗口建出来停在不可见状态。
3. `exitFlexibleTask(task, true, 16, 1)` —— `16` 是 ToFloat 的 `flexibleCustomTransition`，
   系统据此把任务迁进浮标态、隐藏窗口、移回后台。

4. 浮标视图挂载后把浮标切到展开态：`addFloatHandleView` 初始是 `alpha=0`、`skipClickFlag=1`，
   原生路径靠收窗动画结束时的 `switchToFullMode` 显示；自动贴边没有这段动画，需注册
   `FloatHandleController$IHandleViewStateChangeListener`，在 `onFloatHandleViewAdded` 里经
   `mAtms.mUiHandler` 调 `switchToFullMode(taskId, true, Transaction, null)`（失败回退
   `mFloatManager.resetToFullMode(true)`），之后由系统自己按 800ms 节奏收成贴边半隐藏态。

顺序不能倒：`exitFlexibleTask` 里有一句「不在浮标列表就 `resetFlexibleTaskToFullScreen`」，
先入列才能跳过它。只调 `addFloatHandle` 不改任务状态，会得到「窗口全屏 + 多一个图标」的异常态。

兜底（`convert`）：直建失败时走 `全屏 → 小窗 → 浮标`，每 40ms 轮一次，转换入口按
`[0, 300, 700, 1100]ms` 重试 4 次（回桌面转场期间系统会拒掉或吞掉这次转换）。上限 1800ms。

迁移失败分两种处理：
- 任务仍可见 → 撤掉浮标、回退两步链路，避免「窗也在、浮标也在」；
- 任务已不可见 → 保留浮标并算成功，因为浮标是用户回到该应用的唯一入口。

## 4. 本次踩到并修掉的真 bug

**任务枚举恒为空（`AUTO_DOCK_NO_TASK_*`）。** 首版移植后日志一直是
`AUTO_DOCK_NO_TASK_com.ss.android.ugc.aweme.yyds_`（清单尾部为空），即遍历一个任务都没收到。

根因不在 ColorOS，而在我们自己的反射封装：`WindowContainer#getChildCount` / `getChildAt`
是 **protected** 且只声明在父类上，`OemReflect.method()` 原本只查 `declaredMethods`（本类）
再退到 `Class.methods`（仅 public），两处都摸不到，`asTask()` 拿到的又是 null，
于是每个节点都被判成「不是任务、不是容器」直接返回，`collected` 永远是空表。

修复：`OemReflect.find()` 沿父类链逐层查 `declaredMethods`。修复后同一场景
`AUTO_DOCK_T_collect=3`，链路立刻通。

顺带修的两处：
- `AutoDockAppsScreen` 键盘弹出时列表被挤／遮挡 → 列表改用 `weight(1f)` + 根布局 `imePadding()`；
- 名单页 `LazyColumn` 原固定 560dp（`Column` 里必须给有界高度），改成按剩余空间伸缩。

## 5. 观测

启动自检：

- `AUTO_DOCK_API_READY_h{0|1}_add{0|1}_exit{0|1}_builder{0|1}_info{0|1}`
  —— 浮标控制器、`addFloatHandle`、`exitFlexibleTask`、`FlexibleTaskInfo.Builder`、
  `FloatHandleInfo` 五项是否都反射得到；本机实测 `h1_add1_exit1_builder1_info1`。
- `AUTO_DOCK_FOREGROUND_INSTALLED` / `AUTO_DOCK_METHOD_MISSING` / `AUTO_DOCK_HOOK_FAILED`
- `AUTO_DOCK_TRANSITION_INSTALLED` / `AUTO_DOCK_TRANSITION_MISSING` / `AUTO_DOCK_TRANSITION_METHOD_MISSING`
- `AUTO_DOCK_WAIT_TRANSITION_<pkg>` —— 看到桌面成前台、等转场结束复核；正常回桌面后接 `AUTO_DOCK_DOCKING_<pkg>`
- `AUTO_DOCK_HANDLE_SHOWN_task<id>` / `AUTO_DOCK_HANDLE_SHOW_FAILED_task<id>` —— 浮标切展开态
- `AUTO_DOCK_DEBUG_PROBE_ctx{0|1}_dbg{0|1}` —— 调试通道是否就绪。

链路：

- `AUTO_DOCK_DOCKING_<pkg>` → `AUTO_DOCK_DIRECT_ADDED_task<id>_<pkg>_side<..>_state<..>`
  → `AUTO_DOCK_DIRECT_EXIT_OK_task<id>` → `AUTO_DOCKED_<pkg>`
- 兜底：`AUTO_DOCK_DIRECT_FAILED_<pkg>` → `AUTO_DOCK_CONVERT_{switch|task}_{0|1}_<pkg>_z<state>_w<ms>`
  → `AUTO_DOCK_ZOOMED_<pkg>_w<ms>` / `AUTO_DOCK_ZOOM_TIMEOUT_<pkg>_z<state>_i<n>`
- 跳过：`AUTO_DOCK_SKIP_WINDOW_<pkg>`（已经是小窗/迷你/贴边）、
  `AUTO_DOCK_ALREADY_<state>_<pkg>`、`AUTO_DOCK_PENDING_<pkg>`

一次性调试通道（Debug 构建）：写入任意非空值即触发一次任务树 + 浮标清单诊断，读后自动清空。

```
adb shell settings put global flymefreeform_debug_autodock dump
```

输出 `AUTO_DOCK_T_root=... display=...`、逐层 `AUTO_DOCK_T_    DisplayArea c<n>`、
`AUTO_DOCK_T_      Task... ->task#<id>_<pkg>`、`AUTO_DOCK_T_collect=<n>`，
以及浮标清单 `AUTO_DOCK_T_handles=<n>` / `AUTO_DOCK_T_h<i> pkg=.. mode=.. vis=.. anchor=.. task=..`。

## 6. 真机验收

- 名单：`com.xingin.xhs`（小红书，另含 `com.ss.android.ugc.aweme.yyds`）
- 操作：全屏打开小红书 → 按 Home 回桌面
- 日志（2026-12-02 06:04:33）：

```
AUTO_DOCK_DOCKING_com.xingin.xhs
AUTO_DOCK_DIRECT_ADDED_task110_com.xingin.xhs_side1_state1
AUTO_DOCK_DIRECT_EXIT_OK_task110
AUTO_DOCKED_com.xingin.xhs
```

- 系统侧：`dumpsys window windows` 出现 `OplusOSZoomFloatHandleView#110`，`isVisible=true`
- 用户手测：屏幕右边缘中部出现贴边浮标，点击可展开回小红书 —— **通过**

## 7. 遗留

- 浮标信息里 `isFloatVisible=false` / `mCurrentMode=0` 是贴边收起态的取值，实测不影响点击展开；
  若后续要「浮标呼吸提示」之类效果，需要再摸 `FloatHandleView` 的 `MODE_HALF/MODE_FULL` 切换时机。
- 与「贴边后挂机不暂停」的联动未做（当前暂停只挂在长按三态上）。
- 自动贴边只在「桌面成为前台」触发，从最近任务清掉应用、锁屏都不触发，属设计如此。
- 从全屏应用慢滑**停在最近任务总览**而不回桌面时，转场结束同样满足「桌面在前台」，
  仍会触发收窗（与改动前行为一致，非本次回归）；转场结束瞬间任务可见性已被置 false，
  无法用 `isVisible` 区分总览与桌面，暂时按既有行为保留。

## 8. 2026-12-20 修复：热区手势与最近任务缩迷你（ColorOS 16 / Android 16）

真机 PHK110 / ColorOS 16 V16.0.0 / Android 16，名单 `com.coloros.note`。

1. **手势中途收窗打断系统小窗**：便签全屏「底部上滑不松手 → 拖到右上角热区松手」，
   手指未抬 launcher 就成前台，旧逻辑立刻 `directToFloat`，与系统 `recentAnimationFinished`
   的 `enterZoom` 抢任务，出现「迷你小窗 → 窗口消失 → 贴边浮标 → 变回普通浮窗」。
   修复：前台钩子只记 `pendingDockPackage`，等转场结束（`Transition.finishTransition` 后
   `mType=OPEN/TO_FRONT`）再收；热区松手时任务已进入迷你/小窗形态，`dockOnReturnHome`
   按 `isTaskInFlexibleScenario` 跳过，系统原生迷你动画完整走完。
2. **浮标不可见不可点**：直建浮标后没有收窗动画，浮标停在 `alpha=0`；补上浮标挂载监听 +
   `switchToFullMode`（见 §3 第 4 步），实测右侧出现半隐藏贴边浮标可点开便签浮窗。
3. **短滑呼出最近任务时浮窗不缩迷你**：之前浮标经悬停路径 `toggleToFlexibleTask` 打开时
   任务直接进 mini 态（`CaptionView 1→2`），`onRecentClicked` 的 `switchStateAll` 找不到
   普通浮窗可缩；浮标展开链路修好后，点浮标打开的是普通浮窗（`CaptionView 4→1`，有顶部三点），
   此时短滑呼出最近任务或按最近任务键都会走
   `startFlexibleTaskToMiniAnimations`（`onRecentClicked` / `hideZoomWindow`）缩到右上角迷你。

真机回归（2026-12-20）：
- 热区手势：`AUTO_DOCK_WAIT_TRANSITION_com.coloros.note` → `recentAnimationFinished and enterZoom`
  → 右上角原生迷你，无 `AUTO_DOCK_DOCKING`；
- 迷你态短滑 → 最近任务总览：`AUTO_DOCK_SKIP_WINDOW_com.coloros.note`，总览保留迷你；
- 回桌面 / Home 键：`AUTO_DOCK_WAIT_TRANSITION` → 转场结束 → `AUTO_DOCK_DOCKING` →
  `AUTO_DOCK_HANDLE_SHOWN_task<id>`；点浮标打开便签普通浮窗，随后短滑/最近任务键缩迷你正确。
