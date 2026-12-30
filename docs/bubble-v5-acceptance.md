# 气泡通知 v5 落地验收记录（0.4.5 / versionCode 118）

验证机：C16（OnePlus PHK110，ColorOS 16，持久 root，序列号 378f0d32，屏幕 1240×2772，560dpi）。
构建：`assembleRelease` 通过，安装包 `app/build/outputs/apk/release/FlymeFreeform-0.4.5-Release.apk` 已覆盖安装到 C16。

## 方案落点

- 单一容器模型替代旧 v4.1 四态：底部上滑消息提示长条 → 到时/向内滑动收成同高贴边把手（默认锚点 78%，只露首个图标约 1/3，多来源在底部加叠影）→ 点击把手向右展开图标组（右缘固定、下边界向下生长、首个来源固定底部、其余来源依次向上排列）→ 点击提示或图标用 ColorOS 系统小窗打开对应应用并移除该来源全部气泡状态，不撤销系统通知。
- 展开态点空白收起：`FLAG_WATCH_OUTSIDE_TOUCH` + `ACTION_OUTSIDE`，展开窗口阴影留白内的按下也视为点空白。
- 拖动记忆锚点；把手显隐开关；锚点键升级为 `bubble_v4_dock_anchor_percent_v2`（旧 v1 键与越界值回落默认 78%）。
- 已删除旧 v4.1 死代码：`BubbleStageView`、`BubbleDockView`、`BubblePainter`、`BubbleStackView`、`BubbleReplyWindow`、`BubbleV41Math` 及对应旧单测。

## 拖动位置持久化：根因与修复

- 根因（logcat 实测）：拖动后 SystemUI 发出的 `SHARED_STATE` 广播被 ColorOS `OplusAppStartupManager` 拦下：
  `prevent start io.github.mangi.flymefreeform, Intent { act=...SHARED_STATE } by broadcast com.android.systemui`。
  因此 App 未运行时位置不会落盘，模块设置页仍显示 78%。
- 修复：
  1. `SharedSettings` 新增 `flymefreeform_bubble_position_v1`（`dockSide,stackYPercent,dockAnchorPercent`）作为跨进程真源，SystemUI 拖动松手时直接写 `Settings.Global`（`NotifyTickerInstaller`），广播仅保留为前台即时提醒。
  2. App 侧 `FrameworkConnectionRepository` 注册该键的 `ContentObserver`，运行中即时写入配置并刷新设置页；连接建立时读取 Global 合并进快照并补写回 `RemotePreferences`，使 SystemUI 重启后仍可从偏好恢复。
  3. Hook 侧 `NotifyTickerInstaller` 在应用快照前合并 Global 位置，SystemUI 重启且 App 未启动时也能回到拖到的位置。
  4. `ConfigPushReceiver` 在应用配置前先把位置镜像回 Global（覆盖「恢复默认位置」场景）；`ProcessConfiguration.applyExternal` 即使快照未变也通知监听者，避免 Hook 启动时合并过 Global 而把后续恢复默认的推送短路。

## 真机验证

| 项目 | 结果 | 证据（`docs/evidence/`） |
| --- | --- | --- |
| 底部消息提示长条 | 通过 | `bubble-v5-0.4.5-hint-c16.png`、`bubble-v5-0.4.5-hint-v2-c16.png` |
| 贴边把手只露首个图标约 1/3、多来源底部叠影 | 通过 | `bubble-v5-0.4.5-edge-c16.png`、`bubble-v5-0.4.5-multi-edge-c16.png` |
| 单应用展开 / 多应用展开（向上排列） | 通过 | `bubble-v5-0.4.5-expanded-c16.png`、`bubble-v5-0.4.5-multi-expanded-c16.png`、`bubble-v5-0.4.5-expanded-v2-c16.png` |
| 点提示/图标打开 ColorOS 系统小窗，移除对应来源 | 通过 | `bubble-v5-0.4.5-open-a-c16.png`、`bubble-v5-0.4.5-open-b-c16.png`、`bubble-v5-0.4.5-multi-after-a-c16.png` |
| 默认锚点 78% | 通过 | `bubble-v5-0.4.5-edge78-v2-c16.png`、`bubble-v5-0.4.5-settings-78-v3-c16.png` |
| 展开态点空白收起 | 通过（log `COLLAPSE_n3` → `EDGE_READY_n3`） | `bubble-v5-0.4.5-blank-tap-collapse-c16.png` |
| 把手显隐开关 | 通过 | `bubble-v5-0.4.5-handle-off-c16.png`、`bubble-v5-0.4.5-handle-restored-c16.png` |
| 拖动 78%→62% 持久化（App 被 force-stop） | 通过 | 见下方步骤 |
| 恢复默认位置回到 78% | 通过 | `bubble-v5-0.4.5-settings-78-v3-c16.png`、见下方步骤 |

### 拖动持久化回归（最终包）

1. `am force-stop io.github.mangi.flymefreeform` 后拖动把手 78%→62%：
   logcat `BUBBLE_V5_POSITION_SAVE_right_62`、`BUBBLE_V5_EDGE_DRAG_END_62`；
   `settings get global flymefreeform_bubble_position_v1` 返回 `right,36,62`。
2. 不启动模块 App，直接 `killall com.android.systemui` 重启 SystemUI 并解锁回桌面：
   `dumpsys window windows` 中气泡窗口 `mAttrs={(1097,1560)(143x345)}`、`frame=[1097,1560][1240,1905]`（中心 y=1730，约 62%），截图 `bubble-v5-0.4.5-restart-62-v3-c16.png`。
3. 启动模块 App → 通知页显示「默认锚点位置 62%」「右侧 · 36% / 62%」。
4. 再次 force-stop App，执行 `settings delete global flymefreeform_bubble_position_v1`，重启 SystemUI：
   把手仍恢复到 62%（证明 App 连接时已把 Global 位置补写进 `RemotePreferences`）。
5. 在通知页点「恢复默认位置」：
   Global 变为 `right,36,78`，窗口 frame 回到 `[1097,2003][1240,2349]`（中心 y=2176，约 78%），页面显示 78%。

## 自动化测试

最小干净 PATH 下执行 4 个 bubble 单测类，共 40 用例全部通过（0 failure / 0 error）：

- `BubbleV4SettingsTest`：13（新增 `sharedBubblePositionCodecRoundTripsAndRejectsCorruptValues`，并覆盖旧锚点键回落默认 78）
- `BubbleOverlayMathTest`：12
- `BubbleModelTest`：7
- `BubbleQueueTest`：8

## 同来源通知回归修复（自动贴边后不再二次弹出）

问题：消息提示 4 秒自动收为贴边把手后，同一来源（如 QQ 同一会话）再次回调 `onNotificationPosted` 时，`BubbleController.onPosted` 无条件走 `afterIncoming()` → `showHintFor()`，导致提示条重新从底部弹出并再收一次。

修复（`BubbleController.kt`）：

1. `onPosted` 入队前记录 `sourceAlreadyTracked`（该来源是否已在队列/把手/提示里）；`queue.add(item)` 后若为已跟踪来源，交给 `updateTrackedSourceInPlace` 原地消化。
2. `Mode.HINT` 且当前提示来源相同时：`setSourcesOnly` 刷新内容 + `restartHintProgress()` 重算停留时间，不重播入场动画。
3. `Mode.EDGE`：`showEdgeFor(sources, pulse = false)` 原位刷新图标与底部叠影，几何不变、不脉冲、不重新弹提示。
4. `Mode.EXPANDED`：原位刷新展开图标组，不收起也不重弹；`DOCKING / COLLAPSING / EXPANDING` 过渡态不打断动画。
5. `showDockHandle=false`（把手隐藏）时不拦截，仍按新消息正常弹提示。

真机回归（C16，07:12–07:13）：

| 场景 | logcat 关键序列 | 结果 |
| --- | --- | --- |
| 提示态同来源 550ms 内连发两条（id 6031） | `POST_1` → `HINT_OPEN` → `POST_1` → `HINT_UPDATE_n1` → 3.9s 后 `DOCK_START_n1` → `EDGE_READY_n1` | 通过：只入场一次，计时从第二条重算，只收一次 |
| 已在贴边把手态再收同来源新消息（id 6032） | `POST_2` → `EDGE_UPDATE_n1`（无 `HINT_OPEN` / `DOCK_START`） | 通过：把手保持原位，见 `bubble-v5-0.4.5-edge-update-c16.png` |
| 提示态点开旧来源清理（点图标打开小窗） | `OPEN_FREEFORM` → `HANDLE_ICON_TAP_remaining_0` → `ALL_HANDLED` → `OVERLAY_HIDDEN` | 通过：原有主链路无回归 |

## 尚未覆盖 / 已知限制

- 仅在 C16 验证，未在 C17（OPPO PKJ110，ColorOS 17）回归。
- 展开态点空白使用 `FLAG_WATCH_OUTSIDE_TOUCH` 非阻塞监听：点壁纸真空白可收起且不触发其他应用；若点到的「空白」实际落在桌面可点击组件/图标上，该点击仍会穿透生效。
- 本轮未重新验证：贴边方向切换左侧及左边界拖动、设置页图标大小/间距滑块热更新当前形态、系统通知被移除（onRemoved）时各形态更新、`contentIntent.send(...)` 全屏兜底路径、提示竖向拖动取消路径、脉冲动画观感。
- 仅跑了 4 个 bubble 单测类，未跑全量 `testDebugUnitTest`；未运行 `tools/check-kotlin-file-size.ps1`（历史已有超限文件）。
- 旧 v4.1 样式/位置字段与旧字符串资源仍保留在配置与文案中，未做清理。

## C17 0.4.6 修复：状态切换闪跳（换窗不改尺寸）

问题（C17 实测）：消息提示到点自动收为贴边把手后仍会“再弹一下”；展开态点外部收起时把手“整体外移一下再回去”。

根因：`BubbleController` 在提示紧包围盒、贴边把手、展开态之间切换时，对正在显示的 overlay 窗口调用 `updateViewLayout` 修改宽高（如 `1368x449 → 180x442`、`346x442 ↔ 180x442`），SurfaceFlinger 用上一帧旧 buffer 按新窗口尺寸缩放一帧，形成瞬态弹跳/位移。

修复（0.4.6 / versionCode 119）：

1. `BubbleController` 新增 `swapOverlayWindow`：按目标包围盒直接 `addView` 新 `BubbleOverlayView`（viewport 设到新窗口原点），切换 `overlayView/overlayParams` 后再配置内容；旧窗口取消动画、仅加 `FLAG_NOT_TOUCHABLE`，新窗口首帧后保留 24ms 再移除（180ms 兜底），整个过程不修改可见窗口的宽高。
2. 提示入场→长条紧包围盒、提示/展开→贴边、贴边→展开都改走换窗；`showHintBar` 继承当前剩余倒计时进度；`ensureOverlay(bounds)` 直接按目标尺寸创建窗口。
3. 展开态来源减少时不再缩窗口，容器的上边界收敛仍落在原窗口内。
4. `applyWindowBounds` 对实际宽高变化保留 `BUBBLE_V5_WINDOW_RESIZE_<old>_to_<new>` 排查日志；正常主链路应只出现 `WINDOW_SWAP_*`。

C17 真机复测（干净重启后单次计时器通知，SystemUI pid 27321）：

| 时间 | 日志 | 说明 |
| --- | --- | --- |
| 06:15:44.807 | `BUBBLE_V5_POST_1_com.coloros.alarmclock_计时` | 计时通知进入气泡 |
| 06:15:44.850 | `BUBBLE_V5_HINT_OPEN_com.coloros.alarmclock_1` | 提示长条按新窗口打开 |
| 06:15:45.368 | `BUBBLE_V5_WINDOW_SWAP_1368x601_to_1368x449` | 入场结束换紧包围盒窗口 |
| 06:15:49.116 | `BUBBLE_V5_DOCK_START_n1` | 4s 到点自动收贴边开始 |
| 06:15:49.604 | `BUBBLE_V5_WINDOW_SWAP_1368x449_to_180x442` + `EDGE_READY_n1` | 换贴边窗口，未缩旧窗口 |
| 06:16:35.909 | `BUBBLE_V5_WINDOW_SWAP_180x442_to_346x442` + `EXPAND_n1_spacing50` | 点把手展开换窗，从贴边帧起跑 |
| 06:16:36.422 | `BUBBLE_V5_EXPANDED` | 展开完成 |
| 06:16:41.400 | `BUBBLE_V5_COLLAPSE_n1` | 点外部空白收起 |
| 06:16:41.935 | `BUBBLE_V5_WINDOW_SWAP_346x442_to_180x442` + `EDGE_READY_n1` | 换贴边窗口，无外移弹跳帧 |

- 全过程 `BUBBLE_V5_WINDOW_RESIZE_*` 为 0 条；展开/收回后 `dumpsys window` 仅保留一个 FlymeFreeform 气泡窗（贴边 `(1260,2266)(180x442)`）。
- 证据截图：`bubble-v5-0.4.6-c17-hint.png`（提示长条，约 06:15:45 抓帧）、`bubble-v5-0.4.6-c17-edge.png`（贴边把手，切割裁剪图同名 `.jpg`）。
- 已测：上述 hint→edge、edge→expand→expanded、expanded→collapse→edge 三组切换及窗口唯一性。
- 未测/待用户体感确认：动画瞬态无逐帧录屏；多来源叠影/多应用展开、同来源二次消息、拖动持久化、把手显隐开关等在 C17 0.4.6 未回归；提示条完整入场画面已由 `bubble-v5-0.4.6-c17-hint.png` 覆盖。

### 用户复测反馈（2026-12-31，0.4.6）

老大在 C17 上实测后反馈两个问题仍然存在，**0.4.6 体感验收未通过，问题重新打开**：

1. 消息提示到点自动收为贴边把手后，仍会再弹一下；
2. 点击把手展开后点外部空白收回，把手仍会整体往外移一下再回去。

说明：`BUBBLE_V5_WINDOW_RESIZE_*` 为 0 只证明不再通过 `updateViewLayout` 改可见窗口尺寸，但不能排除其他瞬态来源（新旧窗口交接时序、旧窗口移除/新窗口首帧、`FLAG_NOT_TOUCHABLE` 更新、首帧内容等）；继续定位后回归本页四段链路。完整进度与未测项见 `docs/c17-0.4.6-test-progress.md`。