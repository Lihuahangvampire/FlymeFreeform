# P3-C5 气泡通知

通知域第三块：白名单应用来通知时，屏幕边上浮出一颗可拖动的应用图标气泡，点它等于点那条通知。

## 为什么要它

ColorOS 的横幅会盖住正在看的内容，而通知栏又需要下拉一次。气泡是第三种形态：**一个小圆，不打断操作，但一眼看得见是谁的消息**。Free 的实现有一整套 1751 行的绘制动效与 47KB 的协调器，那是「气泡可以堆一叠、带模糊背景、有弹性回弹」的形态；我们这一版只做**一颗、可拖、点开就走**。

## 生效边界（三级门禁）

| 层 | 条件 |
| --- | --- |
| 模块总闸 | `module_enabled` |
| 通知大类总闸 | `category_notify_enabled` |
| 气泡开关 | `bubble_enabled_v1` |
| 应用名单 | `bubble_packages_v1` 非空 |

四者同时成立才冒气泡（`ModuleSettingsSnapshot#bubbleActive`）。**名单为空视为整个功能关闭** —— 与自动贴边同一条取舍：否则一开开关，所有应用都开始冒圆。

通关后每条通知再判一次 `acceptsBubble(packageName)`：包名读不出时不冒（漏一条好过误冒一屏）。

## 事件来源

复用滚动通知那条 hook（`NotifyTickerInstaller`），不新挂监听：同一个 `onNotificationPosted` 被 hook 两次会让异常模式互相覆盖，也没有必要。

- `onNotificationPosted` → `BubbleController.onPosted`
- `onNotificationRemoved` → `onRemoved(key, reason)`，reason 取参数列表里最后一个 `Int`
- `onListenerConnected` → `onConnected(active)` 补扫已挂着的通知

## 移除原因码

只有「用户主动清除」才收气泡（`BubbleRemovalPolicy`）：

- 收起：1 点击、2 划掉、3 全部清除、6/7 监听侧取消、10 组摘要被清、11 用户停止、12 应用被禁、15 频道被禁、16 稍后提醒、18 超时、19 清数据、20 应用变更、21 应用挂起、以及负数（老机型不带 reason）
- 保留：0、4、5（应用自己更新/取消一条临时通知）、8、9、13、14、17、22 等

应用自己 cancel 掉进度类通知不代表用户看过，气泡留着。

## 交互

| 手势 | 行为 |
| --- | --- |
| 轻点（<420ms 且未进入拖动） | `contentIntent.send()` 打开，气泡立刻收；系统随后会发 REASON_CLICK |
| 按住拖动 | 窗口跟随手指，松手吸附到就近左右边缘 |
| 横向甩出（位移 > 1.6 倍气泡直径且以横向为主） | 从队列移除气泡，**通知本体保留在通知栏** |
| 到点（默认 8 秒） | 变暗保留（默认）或直接收起，由「到点行为」决定 |
| 同应用再来一条 | 直接换成最新那条，右上角显示同应用条数（>1 才画） |

## 窗口

`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE | NOT_TOUCH_MODAL | LAYOUT_IN_SCREEN | LAYOUT_NO_LIMITS | HARDWARE_ACCELERATED`，`LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`。

为什么不挂到 SystemUI 现有 ViewGroup（滚动通知那条路线）：挂进去只能在自己的窗口内移动，而且 SystemUI 的容器会被布局重排把 View 顶走。气泡要能拖到屏幕任意位置，必须独立窗口。

所有窗口操作 `runCatching`：拿不到 `WindowManager`、`addView` 被拒时只打日志并退化为不显示。SystemUI 崩了整个手机会黑屏重启，这里不能往外抛。

## 拖动为什么用增量

View 的 `left/top` 是**窗口内**坐标（恒为 0），不是屏幕坐标。以它做基准会把每次 `ACTION_MOVE` 都算成「从 0 出发」，手指拖到一半气泡就丢了前面那段位移。所以 View 只上报增量 `(rawX - lastRawX, rawY - lastRawY)`，坐标状态由 Controller 的 `posX/posY` 持有。

## 配置键

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `bubble_enabled_v1` | false | 总开关 |
| `bubble_packages_v1` | 空 | 白名单包名，`SEPARATOR` 拼接 |
| `bubble_timeout_seconds_v1` | 8 | 0–30，0 = 不自动处理 |
| `bubble_dismiss_on_timeout_v1` | false | false 变暗 / true 收起 |

UI：通知页「气泡通知」卡（开关 → 应用名单行 → 停留时长 → 到点行为），名单页 `BubbleAppsScreen` 复用 `AppPickerScreen`。

## 单测

- `BubbleQueueTest`：新条目进队首、同 key 更新替换不叠加、容量上限丢最旧、按 key 移除、按白名单剪枝
- `BubbleRemovalPolicyTest`：收起/保留两组原因码真值表 + 缺省 reason 按用户清除
- `ModuleSettingsSnapshotTest#bubbleSettingsRoundTripAndClamp`：四个键往返、名单去空格去重、秒数钳制
- `ModuleSettingsSnapshotTest#bubbleRequiresCategorySwitchAndNonEmptyList`：四级门槛与 `acceptsBubble` 边界

## 验收清单（待统一测试）

本轮按「先把通知域做完、再一并上机」推进，本项只做到代码与单测完成，真机验收留到通知域收口时统一做。

1. 通知页开「气泡通知」→ 名单加一个常来通知的应用（微信 / 小红书）
2. 让该应用发一条通知 → 应在右侧中部浮出一颗圆形气泡，图标为该应用图标
3. 轻点 → 应打开对应页面，气泡消失
4. 按住拖动 → 跟随手指；松手 → 吸附到就近边缘
5. 到 8 秒 → 变暗（默认）而不消失；再点仍可打开
6. 「到点行为」切「直接收起」→ 到点消失
7. 通知栏手动划掉该通知 → 气泡应收起
8. 日志关键字：`BUBBLE_SHOW_` / `BUBBLE_POST_` / `BUBBLE_OPEN_` / `BUBBLE_TIMEOUT_dim` / `BUBBLE_TIMEOUT_dismiss` / `BUBBLE_REMOVED_` / `BUBBLE_OFF_clear_` / `BUBBLE_ADD_FAIL`

## 已知未覆盖（Free 有、我们这版没有）

- 分身维度（`包名#userId` 已在 `identityKey` 里算好，但 UI 名单只按包名勾选）
- 堆叠多颗（Free 可以同时挂几颗，我们只显示队首 + 角标）
- 气泡上的通知预览（Free 会展开一段文字；我们只显示图标与角标）
- 点气泡直接进小窗（需要接 P3-A3 的 `ZoomWindowStarter`）
