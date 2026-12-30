# p4.17 小窗联系人条

聊天类应用处于**小窗形态**时，在屏幕下方浮出一排「跨应用聚合的会话气泡」，点一个直接进对应会话。
气泡的会话来源、数量、外观、点击打开方式都可调。只做 ColorOS 17。

## 1. 它长什么样、什么时候出现

- **出现条件**：`RecentContacts.wanted(pkg)` 且任务矩形不是全屏（`isFullscreen`，留 2% 容差）；
  锁屏时不显示（系统自带锁屏概览，条子压上去既没用又难看）。
- **收起条件**：退出小窗形态、任务消失、窗口被缩到**迷你尺寸**（宽 < 屏幕 45% 或高 < 32%，
  `MINI_MAX_WIDTH_RATIO` / `MINI_MAX_HEIGHT_RATIO`），或点掉的会话把列表清空。
  > 系统「••• → 最小化」是一种特殊的迷你窗：`FlexibleController` **一个回调都不发**，任务矩形也不变
  > （真机仍是 `(138,160)-(1578,2720)`），光看尺寸识别不出来。所以另开一条探针
  > `MiniTaskProbe`：反射 `FlexibleWindowManager.getFlexibleMinimizedTaskId()`，条子挂着的 800ms 轮询里
  > 直接问系统「这个任务被最小化了吗」，问到了就收起（日志 `CONTACT_BAR_HIDE_mini`）；
  > 挂载成功会打一行 `CONTACT_BAR_MINI_PROBE_true`。探针反射失败时一律返回「没最小化」，宁可多显示不收错。
- **位置**：横向屏幕居中，纵向离屏幕底 120dp（`BOTTOM_MARGIN_DP`），不贴小窗下沿 ——
  QQ 小窗本身就在底部，贴窗会掉出屏幕。
- **外观**：默认圆形头像、无胶囊底，只有头像 + 右下角应用角标；形状/圆角可配。

## 2. 生命周期：一轮 = 一次小窗

`RecentContactsStore.beginSession()` 在小窗**刚出现**时把 `sessionStartMs = now - 120s`
（把「刚发完消息就开小窗」这种也带上），`endSession()` 在小窗关闭/变全屏时置 0 并 `clearAll()`。

期间：同一个人（同包 + 同 uid + 同会话名）合并成一条保留最新；不同联系人**并存**。
不再用固定时间窗，也不会因为「第二条消息来了」把已有气泡冲掉。

## 3. 数据层

- `RecentContact`：`timeMs / pkg / uid / user / chat / name / text / uri`。
- `key = "pkg#uid|user|chat"`：**uid 用来区分应用分身**（主应用和分身包名相同）。
- `RecentContacts`（纯策略，可单测）：
  - `CHAT_PACKAGES`：内置聊天应用清单（QQ/微信/TIM/企微/钉钉/飞书/陌陌/微博 + Telegram/WhatsApp/LINE/…）；
  - `normalizeChat()`：去掉尾部「(2条新消息)」「（12）」这类未读数后缀；
  - `chatUriOf()`：只放行像会话的 uri，朋友圈/小程序/网页一律当「打不开会话」；
  - `record()` / `signature()` / `avatarName()` / `encode()` / `decode()`。
- 落盘：`filesDir/recent_contacts_v1.txt`，一条一行、`\u0001` 分隔、8 段（第 3 段是 uid）；
  老版本 7 段的文件仍能读（uid 补 0）。头像落 `filesDir/contact_avatars/avatar_<hash>.png`。

## 4. 采集

挂在 SystemUI 通知监听的分发点（`NotifyTickerInstaller` 的 `onNotificationPosted`）：

- 会话名：`conversationTitle` 优先 → 标题（不是应用名时）→ 正文正则（`X发来3条消息` / `X：`）；
- 标题就是应用名（微信聚合通知恒为「微信」）时，用正文解析出来的发送者；
  但**只要同应用已有具体会话，就不再挂「应用图标」兜底气泡**；
- 头像只认 `getLargeIcon()`：没有就不存，UI 走「会话名首字 + 纯色圆底」，
  避免把微信 logo 当成联系人头像；
- 应用范围：`contactBarPackages` 为空时用内置清单，配了就以配置为准（`applyPackages()`）。

## 5. 点击：直达会话（当前为全屏）

`openTarget(contact)` 取那条通知的 `contentIntent`（内存缓存 → 回查活跃通知，按包名 + uid + 会话名匹配）。

**踩过的坑（勿重走）**：

1. `PendingIntent.send()` 会在 **post 后 30 秒**后被 BAL 硬化拦掉，`send()` 不抛异常、logcat 打
   `Background activity launch blocked!` / `Abort background activity starts from <uid>`。
   真机现象就是「刚来的消息能跳、放一会儿的消息点了没反应」。
   **解法**：`send()` 带上 `ActivityOptions.setPendingIntentBackgroundActivityStartMode(ALLOWED)`；
   兜底方案是用 AMS `getIntentForIntentSender` 取出原始 Intent 自己 `startActivity`（当前未触发）。
2. 「先 launch 拉成小窗、再 send 会话 intent」：微信必弹分身选择器，QQ 先停主页，已回退。
3. 通知里的「浮窗回复」action 由 SystemUI 自己消费，外部 `send()` 毫无反应。
4. `ActivityTaskManager.getTasks` 在 C17 恒返回空列表；`ApiManager.getRunningTasks(1)` 在锁屏/下拉时
   拿到的是 SystemUI 自己。

跨应用把会话开成**小窗**目前判定平台不可达，接受「直达会话但全屏」。

## 6. 配置

`/data/user_de/0/com.android.systemui/files/contact_bar_config.txt`，一行一个 `key=value`，
读失败逐键回退默认值，写坏只会退化、不会崩 SystemUI：

| key | 默认 | 说明 |
| --- | --- | --- |
| `shape` | `circle` | `circle` / `rounded` / `original` |
| `corner` | `8` | `rounded` 的圆角 dp |
| `open` | `window` | `window` / `full` |
| `keep` | `1` | 点开后气泡是否保留 |
| `autohide` | `0` | 毫秒，0 = 常驻 |
| `max` | `5` | 每行几个气泡（1..5），超出折第二行，最多两行 |

应用范围走设置页（通知域 →「小窗联系人条 · 识别哪些应用」），落 `contact_bar_packages_v1`，
空 = 内置聊天应用清单；候选列表里内置清单的应用排在前面并带「推荐」。

## 7. 宿主与窗口

- `ContactBarHook`：主线程每秒重试加载 `com.oplus.flexibletask.FlexibleController`（30 次上限），
  挂 `onTaskAppeared / onTaskInfoChanged / onTaskVanished`；
- 窗口类型依次试 `2041`(STATUS_BAR_SUB_PANEL) → `2024` → `2038`，**2041 成功**；
  `TYPE_APPLICATION_OVERLAY` 的 `mBaseLayer=111000` 压不住 ColorOS 柔性窗；
- 点击统一由外层 cell 接收（头像不 clickable），避免角标区域点击落空。

## 8. 日志码（排查用）

`CONTACT_BAR_STORE_INSTALLED_n` / `_ALLOWED_n`、`_SEEN_*`、`_TARGET_ok|none`、`_URI_ok|none`、
`_GENERIC_*`、`_AGG_n_<会话名>`、`_SHOWN_..._cnt<条目>_w<宽>`、`_TOUCH_x_y_w`、
`_CELL_CLICK_<pkg>#<uid>_<会话>`、`_PI_SEND_ok|FAILED`、`_PI_INTENT_none`、`_SELF_START_ok|FAILED`、
`_OPEN_pi|app_*`、`_OPEN_NO_TARGET_*`、`_HIDE_mini|timeout`、`_TYPE_*`、`_ADD_FAILED_t*`。

## 9. 已知限制

- 跨应用点击只能全屏；同一任务内可留在小窗。
- 微信有时发分会话通知、有时发聚合通知，会话名靠正文正则兜底，个别文案可能抽不出来。
- 分身气泡与主应用靠角标上的橙色描边区分。
- 外观与行为设置全部走「设置进程 → 快照 → SystemUI 落盘」，SystemUI 私有目录本身不对外可写（临时 root 也改不动），
  所以改配置只能从设置页改，直接手改 `contact_bar_config.txt` 需要 root 且会被下一次快照覆盖。

## 10. 形态跟随（P4-17 收尾，已真机验收）

### 10.1 刚体锚定模型

气泡条与小窗当作一个刚体：**只采一次基准，之后所有形态由同一个等比因子 s 还原**。

基准 W0 在「正常小窗稳态」采样一次（`trySampleAnchor`），门禁只有两条：

1. 视觉宽高都够大（`MINI_MAX_WIDTH_RATIO = 0.45`、`MINI_MAX_HEIGHT_RATIO = 0.32`），天然排除迷你窗与侧边气泡；
2. 同一矩形连续两拍一致（`ANCHOR_STABLE_HITS = 2`，容差 `ANCHOR_STABLE_PX = 2`），排除入场 / 回弹 / 上滑收起的动画中间帧。

采样时按老版本几何算出条子基准位置，存成像素偏移：

```text
dx0 = 条中心X0 − W0.centerX        barTop0 = 屏高 − 条高 − 120dp
dy0 = barTop0 − W0.bottom
```

运行时：

```text
s           = clamp(min(R.w / W0.w, R.h / W0.h), 0.35, 1.0)
barCenterX  = R.centerX + dx0 · s
barTop      = R.bottom  + dy0 · s
barScale    = s
```

`R = W0` 时公式恒等回退到老版本位置；迷你窗时气泡尺寸与相对小窗的距离按同一个 s 收缩。
真机实测：`W0=[138,366][1302,2435] → dx0=0, dy0=45`，迷你窗 `s` 从 1.0 平滑降到 0.35，
条子 x604→1076、y2480→802，全程贴着小窗右下角走。

### 10.2 两条踩过的死路（勿重复）

- **门禁里带 `scale == 首次观测值`**：首次观测常落在小窗入场动画中，基准 scale 被记成动画帧的值，
  此后永不匹配 → 锚定静默失效，表现为「直接上滑不跟随」「重开小窗后没效果」。已删除该条件。
- **基准分两个可变字段记（矩形 + 条子坐标）**：任一帧抖动会污染其中之一，曾算出 `y=4437`（屏高 3168）把气泡甩到屏外。
  现在只有一个不可变 `AnchorState`。

### 10.3 窗口与同步层

滞后优化的最终形态是**全屏宿主 + 纯 translation**：窗口本身固定不动、全屏、`lp.x/y = 0`，气泡的移动与缩放全程只改 `contentView` 的属性（纯 RenderThread，零 Binder IPC）。

- `rootView`(FrameLayout) 全屏挂窗口，`lp.width/height = MATCH_PARENT`，flags 为 `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`，`fitInsetsTypes = 0`；
- `contentView`(LinearLayout) 用 `translationX/Y` 定位 + `scaleX/Y` 缩放；`pivotX = barW / 2`、`pivotY = 0`，所以布局点即缩放后的视觉顶边中点，不会多掉 `(1−s)/2 × H`；亚像素残差（`subX/subY`）一并给 translation，120Hz 下也不抖；
- 跟随更新**不再调 `wm.updateViewLayout`**：那一次 Binder 进 WMS 的 relayout + 一次 traversal 正是 1~2 帧滞后的主因；
- 触摸区必须收紧，否则全屏窗口会吞掉底层所有点击：反射 `ViewTreeObserver.OnComputeInternalInsetsListener`（@hide 接口，SDK 拿不到）+ 动态代理挂到 `viewTreeObserver`，`setTouchableInsets(TOUCHABLE_INSETS_REGION=3)` 并把 `touchableRegion` 设成气泡的视觉矩形 `[cx − barW·s/2, top, cx + barW·s/2, top + barH·s]`；还没有变换时设**空区**（等于整窗不接触摸），绝不用 FRAME；
- 反射失败（隐藏 API 被拦）就 `fullscreenHost = false`，自动退回老的小窗口模式（`lp.x/y` 定位 + `updateViewLayout`），**绝不留一个全屏且可触摸的窗口**；
- 安全区：X 用 `insets.left/right + halfScaledW`，Y 用 `insets.top / 屏高 − insets.bottom − barH·s`，并对 `lo > hi` 退化做保护；
- 采样：动起来 16ms 一拍（`FOLLOW_MS`，60Hz 一拍）、静止 120ms（`WATCH_MS`）；**迷你态 / 侧边小气泡态恒 16ms**（`awaitingRestore`），因为这两种形态随时会被点开，而恢复是系统动画、只有几百毫秒，等一个低频拍再动就已经晚了。`startWatch` 首拍也走 16ms。
- 一拍只反射取一次状态：`watch` 里取一次 `MiniTaskProbe.clientState()`，`evaluateForm(snapshot)` 与 `applyGeometry(rect)` 都复用这份快照（早期一拍取三次，白白多两次 JNI/反射）。
- 未走 SurfaceControl / WMShell Transaction：气泡是 SystemUI 进程内独立悬浮窗，拿不到小窗的 Transaction；手动接管自己 SurfaceControl 的生命周期泄漏即黑块/SystemUI 崩溃。
- 恢复路径不许重建：迷你 / 侧边态时，`liveAll` 空列表不再 `hide`（会话只是暂时没进这一轮，恢复后要原样回来），`autohide` 到点也顺延，只有侧边气泡`windowShown=false`才拆窗口。拆了就得重新 `addView`，1~2 帧就是这么来的 —— 真机日志里「迷你窗先变、气泡才跟着变」正是这个重建窗口期。

### 10.4 侧边小气泡 / 异常退出

- 小窗收起 / 最小化成侧边小气泡 → **只藏不拆**：`setBarVisible(false)` 把 `contentView.alpha = 0` 并把触摸区置空（`computeTouchRegion` 首行判 `barVisible`），窗口本体留着；恢复时 `setBarVisible(true)`，零 `addView`。真没了（`onTaskGone` / `clientState() == null`）才 `hideNow("gone")` 收尾。
- `barVisible` 只是标志，`alpha` 每次 `setBarVisible` / `render` 都重新落一遍：重建后 `content` 是新的视图对象，只信标志会让条子永久隐形。
- `build()` 成功后按当前 `barVisible` 设一次 `alpha`，迷你 / 侧边态下重建不会闪一下。
- 所有碰视图的入口统一回主线程（`onMain`）：wmshell 线程回调里直接 `removeView` 会抛
  `CalledFromWrongThreadException`，旧版据此清空了引用却留下孤儿视图 → 屏幕上多一个删不掉的气泡。
  现在 `hideNow` 只有 `removeViewImmediate` 真的成功才清引用。

### 10.5 迷你窗直开（小窗一出生就是迷你态）

第一眼看到的就是迷你矩形（宽 < 屏宽 45% 或高 < 屏高 32%）时，**不能拿它当基准 W0**：那样 `s` 恒等于 1，气泡会按正常小窗的尺寸摆在大窗位置。此时改用 `normalWindowRef()` 合成基准 —— 优先用上一次真见过的正常小窗矩形（`lastNormalW`），没有就按屏幕比例反推（宽 0.808、高 0.653、居中），`dx0 = 0`、`dy0 = ANCHOR_DY0_PX`，并打 `CONTACT_BAR_ANCHOR_MINI_*`。

### 10.6 新增日志码

`CONTACT_BAR_ANCHOR_<rect>_dx<..>_dy<..>`（基准采样，一次）、`CONTACT_BAR_ANCHOR_MINI_<rect>_w0<..>_h0<..>`（迷你窗直开时的合成基准）、`CONTACT_BAR_GEO_<rect>_s<scale>_x<x>_y<y>`（几何变化，值变了才打）、`CONTACT_BAR_GEO_HOLD_s<..>`（瞬态空矩形，原地保持上一拍）、`CONTACT_BAR_VIS_<bool>`（显隐切换）、`CONTACT_BAR_FULLSCREEN_HOST`（全屏宿主模式生效）、`CONTACT_BAR_TOUCH_REGION_FAILED`（带栈；触摸区装不上，已退回小窗口模式）。

`CONTACT_BAR_WATCH_tick<n>_sh<shown>_sc<scale>_ty<windowType>_sd<side>_r<rect|none>`：每 4 拍一条，`shfalse` 只代表「这一帧没展现」（迷你 / 侧边 / 形态切换瞬态都可能），不代表小窗没了。

`CONTACT_BAR_HIDE_<reason>`：只在 `removeViewImmediate` 真的成功后打，`reason` 说明是谁拆的窗口 —— `gone`（客户端状态彻底为空，真关了）、`mini`（客户端不可用时的兜底迷你判定）、`empty`（聚合结果为空）、`rebuild`（`render` 重建前清场）、`timeout`（`autohide`）、`keyguard`（锁屏）、`caller`（外部显式 `hide()`）。排查「气泡少半拍」时先看这条：迷你态出现 `HIDE_*` 就说明恢复注定要重建。

### 10.7 迷你窗 → 小窗：抬手信号 + 本地补间

**问题**：缩小方向逐帧跟手（`zoomRect` 每 16ms 都在变），放大方向却「等小窗完全变完才突然跳大」。实测（`18:26` 段）抬手瞬间到终态矩形 **862ms**，中间连续 20+ 条 `WATCH_tick` 的 `zoomRect` 一动不动 —— ColorOS 的恢复动画根本不写这个字段，等数据就等于等动画结束。

**做法**：不等数据，用**抬手那一刻**的信号当起点。

- system_server 侧 `MiniWindowMute` 在 `onEvent` 首行、与静音开关无关地跟踪点击：DOWN 记点与时间（`MINI_TAP_ARMED_r<rect>`），MOVE 超 `SLOP_PX` 置拖动，UP 且未拖动、按住 ≤ `TAP_MAX_MS(400ms)` 才回调（避免把长按迷你窗菜单误判成点开）；回调经 `broadcastMiniRestore()` 显式 `setPackage("com.android.systemui")` 发出（`ACTION_MINI_RESTORE` + `EXTRA_MINI_RECT`）。
- SystemUI 侧 `ContactBarHook` 注册 `RECEIVER_EXPORTED` 接收器，收到打 `CONTACT_BAR_TWEEN_SIGNAL` 并转 `ContactBarController.onMiniRestoreTap()`。
- 控制器只在这种情况启动：视图在、没在补间、有锚定、任务一致、当前 `scale ≤ 0.5`、量过尺寸；目标用 `normalWindowRef()` + `computeBubbleTransform()` 算，缩放差 < 0.15 就跳过。补间 `820ms`、`PathInterpolator(0.15, 0, 0.5, 1)`（见下方调参记录），每帧只 `applyTransform()`（纯 RenderThread，零 IPC）。
- **目标矩形必须是「窗口缩下去之前的真实矩形」**：`lastNormalW` 原先只在锚定那一刻采一次，用户拖过/缩过窗口后它过期，补间会把气泡先送到旧位置再跳一次。现在正常小窗态（`w ≥ 0.45W` 且 `h ≥ 0.32H`，即非迷你）每一拍都刷新 `lastNormalW`，迷你窗恢复时目标就是它。
- **保持态看门狗**：补间跑完而真值仍没到时不允许无限挂住 —— 实测见过首点之后 9 秒才出现终态矩形（`19:47:54` 起补间、`19:48:03` 才 `TWEEN_RELEASE`），气泡僵在放大态。现在 `tweenHoldRect` 立起来后 `HOLD_WATCHDOG_MS(400ms)` 内真值不来就 `cancelRestoreTween("hold_timeout")`，直接跟回真实几何。
- **仲裁**（关键）：补间期间 `applyGeometry` 遇到「真实矩形还等于起手时的迷你矩形」就 `return false` 让补间独占变换；矩形一变立刻 `cancelRestoreTween("real")` 落到真值。补间自然跑完而真值仍没到，就把迷你矩形转成 `tweenHoldRect` **原地保持**等真值（`TWEEN_HOLD` / `TWEEN_RELEASE`）—— 否则下一拍采样会把气泡拍回迷你尺寸，比原来的「跳大」更难看。`hideNow` / `!shown` / 拆窗都会 `cancelRestoreTween`，主动 `cancel()` 用 `tweenCancelled` 标志区分（`cancel` 同样回调 `onAnimationEnd`）。

**调参记录（三次，靠真机日志 + 用户观感收敛）**

| 版本 | 时长 | 插值器 | 实测 | 用户反馈 |
| --- | --- | --- | --- | --- |
| 初版 | 300ms | `(0.4, 0, 0.2, 1)` | 补间远早于终态矩形 | 「太快了，比窗口快太多了」 |
| 第二版 | 700ms | `(0.15, 0, 0.5, 1)` | 补间 713ms 收尾 → `HOLD` 74ms → `RELEASE`，全长 851ms | 中段仍略抢 |
| 定稿 | 820ms | `(0.15, 0, 0.5, 1)` | `TWEEN_START`→`TWEEN_END_real` 794~802ms，与窗口同刻 | 「一弹一弹的效果还可以」 |

插值器不是拍的：`oplus-framework-res.apk` 里 `res/anim/oplus_task_open_zoom_interpolator.xml` 就是 `pathInterpolator(0.15, 0, 0.5, 1)`，ColorOS 自己恢复小窗用的就是这条曲线；旧曲线起步陡，观感是「一下冲到底」。时长依据是抬手到终态矩形的可观测全长（`19:44` 段 851ms、`19:50` 段 794~802ms）。

**为什么不是「顺着点击回调接 `onAnimationUpdate`」**：ColorOS 恢复动画不经过任何能挂的入口（`ZoomStateManager` 双类加载器、`WindowManagerGlobal`、`IOplusActivityTaskManager`、`FlexibleController` 全程静默，已多轮验证）。

**已验证**：跨进程链路 `MINI_TAP_ARMED` → `MINI_RESTORE_TAP_SENT` → `CONTACT_BAR_TWEEN_SIGNAL` 真机打通；补间本身需「窗口打开前 120 秒内有一条聊天消息」（聚合按会话时间过滤），消息静默期无法构造，留待真实消息流复验。

**新增日志码**：`MINI_TAP_ARMED_r<rect>`、`MINI_RESTORE_TAP_SENT_r<rect>`、`MINI_TAP_DISPATCH_FAILED`、`MINI_RESTORE_TAP_FAILED`、`CONTACT_BAR_TWEEN_SIGNAL`、`CONTACT_BAR_TWEEN_START_s<..>_to<..>_d<ms>`、`CONTACT_BAR_TWEEN_HOLD_s<..>`、`CONTACT_BAR_TWEEN_RELEASE_r<..>`、`CONTACT_BAR_TWEEN_END_<real|hide|hidden|hold_timeout>_s<..>`、`CONTACT_BAR_TWEEN_SKIP_<noview|running|noanchor|task|notmini|nosize|delta>_*`、`CONTACT_BAR_TWEEN_LISTEN_FAILED`。

### 10.8 外观与行为设置页（原来只能手写配置文件）

**问题**：`contact_bar_config.txt` 在 SystemUI 的私有目录（`/data/user_de/0/com.android.systemui/files/`），
设置 App 跑在自己的进程与 UID 里，**根本写不进去**；之前只有「识别哪些应用」一项走了快照下发，
形状 / 圆角 / 打开方式 / 点后保留 / 自动收起这五项一直是死配置。

**做法**：值仍然存在模块自己的偏好里，经快照下发，落盘动作搬到 SystemUI 侧。

- `ModuleSettingsSnapshot` 新增 `contactBarShape`（circle / rounded / original）、`contactBarCornerDp`（0..28）、
  `contactBarOpenInWindow`、`contactBarKeepAfterOpen`、`contactBarAutoHideMs`（0..120000），键名各自带 `_v1` 后缀；
- 设置页「通知域 → 小窗联系人条」直接给出六个条目（应用范围二级页 + 打开方式 + 点后保留 + 头像形状 + 圆角 + 自动收起），
  改完立刻下发，不需要重启；
- SystemUI 侧 `ContactBarController.applyBarConfig()` 收到值后**先比对当前值**（其它设置变动也会触发快照回调，
  值没变就直接返回，绝不因此重建条子），确有变化才写回 `contact_bar_config.txt` 并 `hideNow("rebuild")` + 重新聚合，
  形状类改动下一帧就生效；
- 圆角项仅在「圆角」形状下可点，避免选了没效果。

**验证**：设置页改形状 → `CONTACT_BAR_CONFIG_APPLIED_circle_c8_wtrue_ktrue_a0` 出现，条子在下一帧按新形状重建。

### 10.9 C17 小窗时 SystemUI 偶发崩溃（2026-12-31 定位）

**现象**：C17（PKJ110，ColorOS 17，安装模块 0.3.8）开小窗时偶发界面重启（SystemUI 重启，不是整机重启），横屏/小窗放大时更明显；3 天内多次。

**证据**：`/data/system/dropbox` 有 8 条 `system_app_crash`（12-28 17:56/18:00/18:03、12-29 22:12/22:14/22:15），全部是 `com.android.systemui` 的 `java.lang.StackOverflowError`，235 帧里 225 帧是同一个 `e00.m`，顶部调用来自 `wz.run`。该堆栈的 `r8-map-id-f6fb3b05…` 与 C17 上安装的 FlymeFreeform 0.3.8 APK 的 `classes.dex` 完全一致，`e00` 即 `ContactBarController`。

**根因**：`900c84dc` 按行数门禁把首字头像绘制拆到 `ContactBarSurface.kt` 的顶层 `initialBitmap(name, size)` 后，`ContactBarController` 里误留了一个同签名的私有转发桩：

```kotlin
private fun initialBitmap(name: String, size: Int): android.graphics.Bitmap = initialBitmap(name, size)
```

成员函数遮蔽了同包顶层函数，调用变成自递归；小窗联系人条渲染到「没有缓存头像」的联系人时走到兜底首字头像，立即在 SystemUI 主线程 `StackOverflowError` → SystemUI 重启（界面重启）。小窗放大/横竖屏切换会触发联系人条重新渲染，所以看起来与横屏小窗有关。

**修复**：删除 `ContactBarController` 中的私有自递归桩，调用点直接解析到 `ContactBarSurface.kt` 的顶层 `initialBitmap`。当前分支（0.4.5）与 0.3.8 补丁包同改这一处。

**验证**：补丁 0.3.8 重新打包并安装到 C17（versionCode 111 / 0.3.8，签名一致），重启 SystemUI 解锁后桌面正常；反编译补丁 APK 确认 `ContactBarController` 里已不存在返回 `Bitmap` 的自递归静态方法 `e00.m()`。受锁屏/自动化限制，未能在真机上自动复现「开小窗」路径，待实际使用确认。
