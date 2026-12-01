# P3-C1 状态栏滚动通知

> 通知域的第一个功能，也是「重构整合」里 2.4 节的落地实现。
> 移植自 Free 的 `StatusScrollOverlay` / `StatusTickerController` / `BubblePipeline`，
> 按本模块的三级门禁与 COUI 风格重写。版本 `0.3.0-p3.5`（versionCode 52）。

## 1. 做成了什么

来通知时，在状态栏**最左侧**（原本时钟的位置）滚一行文字：

```
Shell·测试 这是一条用于验证状态栏滚动通知的长文本正文内容
```

- 文字比可视区宽才滚，短通知静态显示 2.4 秒后收起；
- 滚动期间时钟与通知图标淡出，结束后淡回；
- 字体、字号、颜色跟状态栏时钟走，深浅色主题不用单独适配；
- 每来一条新通知滚一遍（1~5 轮可调），正在滚的时候来新通知会**排队**，
  当前这条走完一轮再换下一条，不会互相踩；
- 用户点掉/划掉某条通知，对应的滚动立刻停（按 notification key 判定）；
- 息屏、锁屏、模块总闸关闭时不接管 —— 状态栏根本看不见，滚了只是白耗电。

设置项在底栏「通知」页，第一张卡是该大类总闸，下面是本功能的开关 + 轮数 + 速度。

## 2. 五个必须记住的实现细节

### 2.1 不能创建独立浮层，必须插进状态栏自己的容器

自建 overlay 窗口（`TYPE_APPLICATION_OVERLAY`）盖在状态栏上会因为层级、圆角、
流体云胶囊而打架，而且状态栏着色时它不会跟着变色。做法是把视图塞进
`status_bar_contents` 的 `ViewGroupOverlay`：跟着状态栏一起合成，跟着着色联动。

### 2.2 宿主必须校验「是否横跨整行」

`onViewCreated` / `onFinishInflate` / `onAttachedToWindow` 三个钩子会对
导航栏、通知面板、各位移窗口都回调一次。一开始没校验，结果滚动条被挂到了
`status_bar_start_side_content`（只包着时钟，可视宽 **553px**）上，
文本宽度与右界全算错，日志里一眼能看出：

```
STATUS_TICKER_HOST_LinearLayout        ← 修前：没宽度信息，也可能是任何窗口
STATUS_TICKER_HOST_LinearLayout_w1440  ← 修后：只有横跨整行的容器才留
```

现在的规则：`status_bar_contents` 宽度 ≥ 屏幕 80% 才要；否则退回
`status_bar_start_side_content`（同样要求够宽）；都没有就按时钟反查父容器，
连时钟都没有就返回 null 等下一次回调。

### 2.3 自己 `drawText`，不要 `TextView`

`TextView` 在被父级反复改宽度时会把 `Layout` 建在旧宽度上，于是换行、
文字被顶到顶部、只显示一截。自绘基线固定垂直居中，几何完全可控。

### 2.4 不要给文字做 alpha 入场动画

保活循环每 180ms 会把视图从 `ViewGroupOverlay` 上摘下再加回去
（SystemUI 重建通知图标行时会清空 overlay），这会打断
`ViewPropertyAnimator`，把 alpha 停在半途 —— 实测文字长期停在 80% / 64% 不透明度，
看起来是「一条发灰的字」。现在入场直接 `alpha = 1f`。

顺带一个坑：ColorOS 折叠状态下的时钟 `currentTextColor` 是 **`#CCFFFFFF`（80% 透明白）**，
照抄就是发灰。所以取色后统一 `or 0xFF000000` 提成不透明；
并且只在时钟颜色确实接近纯黑/纯白时采信，中间灰一律退回按深色模式判定的前景色
（ColorOS 的时钟是自绘控件，`currentTextColor` 常常只是主题里的 `#A4A7B4`）。

### 2.5 避让挖孔，但只在真挡路时避让

本机挖孔 `Rect(682,0-758,160)`，只有 76px 宽，位置居中。`TickerBounds` 的裁决：

| 情况 | 结果 |
| --- | --- |
| 挖孔整段在系统图标区左边之外（挡得住） | 停在挖孔左沿前 `edgeInset` |
| 挡路但停在挖孔左边后不足 400px | 退到系统图标区左沿，宁可文字从挖孔下方掠过 |
| 没有挖孔 | 直接用系统图标区左沿 |

实测可视区 65..674px（约 609px 宽，13 个汉字），右侧 766..1330 的空档不用 ——
滚动条是一整行文字，跳不过中间 76px 的挖孔，Free 同样选择只用左边这一段。

## 3. 数据流

```
SystemUI 进程内
  NotificationListener.onNotificationPosted
        │  (hook，主线程 post)
        ▼
  StatusTickerController.onPosted
        │  过滤：包名白/黑、CATEGORY_CALL、GROUP_SUMMARY、ONGOING、
        │       过滤名单（包名 或 包名#userId）
        ▼
  NotifyPayloadFactory.build → "应用·标题 正文"
        ▼
  StatusTickerOverlay.show(text, rounds, speed)
        │  attachTo(host) → ViewGroupOverlay.add
        ▼
  Choreographer 逐帧 → TickerView.offsetX（两端 LinearGradient 渐隐）
        ▼
  滚完 rounds 轮 → removeImmediately → 时钟/图标淡回
```

跨进程配置仍然是 App 写盘 + 广播快照；SystemUI 侧靠 `configuration.observe {}`
热生效，改速度/轮数不用重启。

## 4. 参数

| 键 | 默认 | 范围 | 说明 |
| --- | --- | --- | --- |
| `status_scroll_enabled_v1` | false | — | 总开关（默认关：它会临时顶掉时钟） |
| `status_scroll_rounds_v1` | 1 | 1..5 | 一条通知滚几遍 |
| `status_scroll_speed_px_v1` | 150 | 40..300 | 像素/秒 |
| `status_scroll_excluded_v1` | 空 | — | 逗号分隔，主应用 `包名`、分身 `包名#userId` |

## 5. 日志标记

| 标记 | 含义 |
| --- | --- |
| `STATUS_TICKER_INSTALLED_n1` | 管线挂上了 |
| `STATUS_TICKER_LISTENER_<类>_n1` | 命中的监听器类 |
| `STATUS_TICKER_HOST_<类>_w<宽>` | 宿主定位结果（宽度必须接近屏宽） |
| `STATUS_TICKER_COLOR_<色>_clock<色>_fg<色>` | 取色裁决（只在颜色变化时打一条） |
| `STATUS_TICKER_SCROLL_START_w<文本宽>_cw<可视宽>_pxs<速度>_r<轮数>` | 开始滚 |
| `STATUS_TICKER_QUEUED_<前缀>` / `_NEXT_` / `_DONE` | 排队、接棒、整队结束 |
| `STATUS_TICKER_SKIP_EXCLUDED_<key>` | 命中过滤名单 |

## 6. 真机验证

设备 PKJ110 / ColorOS 17 / 1440x3168 / 640dpi。

| 场景 | 结果 |
| --- | --- |
| 短通知「Shell·测试 短通知一句话」 | 静态显示约 2.4s，时钟与通知图标按时淡回 |
| 长通知（50 字） | 匀速左滚，两端渐隐，末尾字「到」完整滑到时钟位置 |
| 一轮结束 | 约 19s 后移除，`02:05` 时钟、消息图标、隐私指示器全部复原 |
| 两条连发（甲 → 乙，间隔 0.5s） | 日志 `QUEUED_Shell·` → `NEXT_Shell·` → `DONE`，乙在甲之后上屏 |
| 锁屏状态下来通知 | 不上屏（`isKeyguardLocked` 直接返回） |

## 7. 回滚

只碰 SystemUI 进程、只新增类，不影响 system_server：

1. 「通知」页把**状态栏滚动通知**关掉即可，无需重启；
2. 要彻底撤钩就把「通知」大类总闸关掉（走撤钩路径）；
3. 代码级回滚只删 `hook/notify/` 目录与 `SystemUiHookInstaller` 里那一行
   `NotifyTickerInstaller(...).install(...)`。
