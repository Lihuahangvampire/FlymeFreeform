# P3-C6 气泡到点三态 + 内容浮层

在 P3-C5 气泡（一颗圆、可拖、点开就走）之上补齐 Free 的两块：到点**三种**处理，以及气泡旁的内容卡。

## 到点三态

| 值 | 行为 | 适用 |
| --- | --- | --- |
| `DIM`(0) 默认 | 原地变暗到 55% 不透明，仍可点 / 可拖 / 可划 | 别打扰但别丢 |
| `DOCK`(1) | 缩到就近边缘成一条 14dp 半圆 | 不挡内容但还在边上 |
| `DISMISS`(2) | 从队列移除，通知本体留在通知栏 | 看完就走 |

存一个 Int 而不是两个布尔：两态之外扩第三态时，布尔方案要再加「互斥」键，读的地方到处判组合，最容易出现「两个都 true 听谁」的争议。

`BubbleTimeoutAction` 是唯一的解析入口，脏值一律回落 `DIM` —— 不让错误配置把气泡卡在没有出口的状态。

**贴边形态**：窗口宽高收到 `14dp + 留白`，圆画在屏幕外侧（被窗口边界自然裁掉一半），所以看起来是「半圆挂在边上」。贴边后不参与拖动（14dp 没有拖动目标，反而会误触），点一下回到完整气泡并重新给一轮停留时间。

**旧键迁移**：P3-C5 首版的 `bubble_dismiss_on_timeout_v1` 为 true 时等价于 `DISMISS`；新键存在则新键优先。迁移只在读侧做，不写回旧键。

## 内容浮层

开关打开后，气泡内侧（贴右时卡片在左，贴左时在右）展开一块 232dp 圆角卡：

- 第一行：应用名（11sp，55% 白）
- 标题：14.5sp 加粗，最多 2 行
- 正文：13sp，最多 3 行
- 卡片底色与气泡同一套（`0xF21C1C20`），圆角 16dp，内边距 12dp；高度按内容自适应，最小 72dp

用 `StaticLayout` 折行 + `TruncateAt.END` 截断，不自己算字宽。

**坐标语义**：`posX/posY` 记的是「气泡区」左上角，不是窗口坐标。开关卡片时窗口变宽（往左让出卡片宽度），气泡本身不跳 —— 否则每次切开关都像气泡被人推了一下。

**代价**：窗口的透明区域仍然接收触摸，卡片会挡掉它覆盖的那块。所以默认关，且卡片文案里写明这一点。

## 验收清单（待统一测试）

1. 通知页「到点行为」切「贴边收起」，让名单应用来一条通知，等 8 秒 → 气泡缩到边缘成半圆
2. 点半圆 → 回到完整气泡，重新计时
3. 切「直接消失」→ 到点气泡移走，通知栏里那条还在
4. 切回「变暗保留」→ 到点只降透明，点一下仍能打开
5. 开「显示内容」→ 气泡内侧出现内容卡，标题最多两行、正文最多三行，超出截断
6. 气泡拖到左半边 → 卡片出现在气泡右侧；拖到右半边 → 卡片在左侧
7. 贴边状态下开 / 关「显示内容」不应让半圆变形
8. 日志：`BUBBLE_TIMEOUT_dock` / `BUBBLE_TIMEOUT_dismiss` / `BUBBLE_TIMEOUT_dim` / `BUBBLE_UNDOCK_{1|2}` / `BUBBLE_SNAP_{left|right}` / `BUBBLE_LAYOUT_FAIL`

## 单测

- `ModuleSettingsSnapshotTest#bubbleSettingsRoundTripAndClamp`：五个键往返、名单规整、秒数钳制、`bubblePreviewActive`
- `ModuleSettingsSnapshotTest#legacyBubbleDismissFlagMigratesToDismissAction`：旧布尔键迁移（true → DISMISS，false → DIM）
- `ModuleSettingsSnapshotTest#unknownTimeoutActionFallsBackToDim`：脏值回落

155 例全绿（p3.28）。
