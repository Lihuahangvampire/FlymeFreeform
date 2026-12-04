# P4-J 前台全屏 → 小窗（就地切换）

**状态：已实现并真机验收（0.3.1）。**

## 需求

应用已经全屏停在前台时，从扇形再点它，期望**原地**变成小窗：

- 不重新启动 Activity、不重建任务，避免「回到主界面 / 丢滚动位置」；
- 不产生第二条任务（最近任务里不该出现同一应用两份）；
- 已经在小窗的应用再点它，应当收成迷你窗；迷你窗再点，恢复成小窗。

## 结论：走 `FlexibleWindowManagerService#switchFocusedTaskToZoom(Task)`

ColorOS 把「浮动窗口的形态机」放在 `FlexibleWindowManagerService`，由 `ActivityTaskManagerService`
持有（字段 `mFlexibleWindowManagerService`）。它上面这组方法就是系统自己 UI 用的同一条路：

| 方法 | 作用 | 系统里谁在用 |
| --- | --- | --- |
| `switchFocusedTaskToZoom(Task)` | 把**焦点**全屏任务改成普通小窗，同一窗口/Surface 变形 | 小窗形态入口 |
| `switchState(Task, state, reason)` | 形态机总开关：`1` 普通小窗、`2` 迷你窗 | 小窗标题栏点击、横条上滑 |
| `moveFocusedTaskToFullscreen(Task)` | 小窗恢复全屏 | 小窗内返回 |
| `isAnimatingSwitchToZoom()` | 正在播「切到小窗」动画 | 入口互斥 |

真机验收（PKJ110 / ColorOS 17，日志 `ZOOM_SWITCH_*`）：
`ZOOM_SWITCH_STARTED`（全屏→小窗）→ `ZOOM_SWITCH_MINI`（小窗→迷你）→ `ZOOM_SWITCH_RESTORED`（迷你→小窗），
三条分支逐条点通，全程无新建任务、无 Activity 重启。

## 分流规则（`ColorOsZoomSwitcher#cycleWindowForm`）

被扇形点中的包，按它此刻的窗口形态决定动作，顺序固定：

1. **焦点全屏** → `switchFocusedTaskToZoom`；
2. **迷你窗 / 贴边悬挂**（`getFlexibleZoomState()` = 2 / 8）→ `switchState(task, 1, "onSingleTapConfirmed")`；
3. **可见普通小窗**（= 1 且可见）→ `switchState(task, 2, ...)`；
4. 都不命中 → 返回 false，交回原来的启动链路（平行小窗 / 普通开窗）。

每一步都要求「该包自己的任务」，且只在「焦点 + 可见」时动手 —— 这些方法的语义是切*聚焦*任务，
对着后台任务或别人的窗口调会撞窗口状态机。

两个必须的细节：

- **持锁**：`switchState` 必须在 `mAtms.getGlobalLock()` 里调。系统自己是从标题栏点击回调里持锁调的，
  不持锁会表现为「切换被丢弃 / 状态错乱」。
- **迷你窗也算可见**：所以必须先判 2/8，再判「可见小窗」，顺序反了会把迷你窗当前置处理，什么都不发生。

## 试错记录（三条都实测不通，勿重复）

| 路线 | 结果 |
| --- | --- |
| `IOplusActivityTaskManager.startFlexibleWindowForRecentTasks(taskId)` | 返回 `true`，但产出的是「分屏式」半成品：task 的 bounds 被挪到屏幕左侧之外（`Rect(-3168,0,-1728,3168)`），前台焦点掉到桌面 |
| `startZoomWindow(Intent, Bundle, int, String)` | 模块进程内（system_server，uid 1000）返回 `-1`；从 root `app_process` 调同样 `-1`。ROM 不接受外部传进来的 Intent |
| `MULTIPLE_TASK` 另开小窗 + 收掉原 task | 应用已在前台时系统直接复用原 task（`MULTIPLE_TASK` 不生效），收掉它＝把应用关掉，后台也没了 |

顺带确认的两个「看着像能行」的坑：

- `IOplusActivityTaskManager$Stub.asInterface(activity / activity_task)`：transaction code 与
  `IActivityTaskManager` 撞号，服务端 `enforceInterface` 直接抛 `RemoteException`；
- 在 system_server 里读 `OplusZoomWindowManager.getCurrentZoomWindowState()` 拿不到真值（返回默认），
  形态判断只能用 `Task.getWrapper().getExtImpl().getFlexibleZoomState()` 与
  `ATMS.isTaskInFlexibleScenario`，见 `p4i-zoom-state-semantics.md`。

## 代码位置

- `platform/coloros/ColorOsZoomSwitcher.kt`：服务反射、任务树遍历（`mAtms.mRootWindowContainer`
  → `getTopFocusedDisplayContent` → 递归 `asTask`）、形态判定、三条切换分支。
- `platform/coloros/ColorOsFreeformCoordinator.kt#launchCommittedApp`：平行小窗之后、普通启动之前
  插入 `zoomSwitcher.cycleWindowForm(pkg)`。

## 日志码

| 码 | 含义 |
| --- | --- |
| `ZOOM_SWITCH_STARTED <pkg>` | 焦点全屏已交给系统变小窗 |
| `ZOOM_SWITCH_MINI <pkg>` | 可见小窗已切成迷你窗 |
| `ZOOM_SWITCH_RESTORED <pkg>` | 迷你窗/贴边已恢复成小窗 |
| `ZOOM_SWITCH_NO_TASK <pkg>` | 没有「焦点 + 可见 + 铺满整屏」的任务，走原链路 |
| `ZOOM_SWITCH_SERVICE_MISSING <pkg>` | 取不到 `mFlexibleWindowManagerService` |
| `ZOOM_SWITCH_ANIMATING <pkg>` | 系统正在播切换动画，这次不插队 |
| `ZOOM_SWITCH_STATE_UNAVAILABLE` | `switchState(task, state, reason)` 不可用（ROM 差异） |
| `ZOOM_SWITCH_FAILED <pkg>` / `ZOOM_SWITCH_STATE_FAILED` | 反射调用抛异常，附栈 |

## 已知限制

- **贴边浮标**（收成气泡挂在边上的任务）不在本文件处理：它的展开要复刻
  `FloatHandleController.startActivityByFloatInfo(info, "onSingleTapUp")`，属于单独一条链路，
  0.3.1 未接。
- 只在「本包任务就是焦点任务」时切换；分屏里的非焦点任务点了不动作（交回原链路）。
- 切换动作本身完全交给系统动画，模块不等待结果、不做二次校验。
