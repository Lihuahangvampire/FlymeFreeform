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