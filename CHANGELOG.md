# 变更记录

本文件按「一次重构阶段一次记录」整理，详细实现与验收清单见 `docs/` 下对应文档。

## 0.3.0 增量整合（merge-0.3.0）

上游 Free / Oupao / Flyna 增量并入。**只写本次差量**，扇形菜单域零改动。

- **修复：更多面板「最近文件」工具点了没反应**。该工具在原厂 `RecentFilesTool` 上没有 `handle()` 实现，
  旧路径 `PageRoutUtils.startSysTool` 落到空转。改为调用原厂 `UserPanelView.userPanelRecentFiles(false)`：
  面板未展开时先 `toShowUserPanel(PANEL_SHOW_STATE)`，等展开动画结束（`isUserPanelExcessAnimRunning()=false`）
  再挂子面板，并按 `MainPanelSizeHelper` 撑到侧边栏正常宽度（否则缩略图被裁一半）。
  拿不到面板实例时**回退原路径**，最坏等于改动前。来源：Free `afd8b1f`。
- **修复：锁屏滑动输入 5 条缺陷**。滑出键盘外不取消选中、滑回同一数字不能连续输入、滑过删除键后仍会补输入、
  解锁后键盘上移淡出期间误触连震。补齐 `aborted` 作废态、`inKeypadArea()` 键区并集判定、
  `keyguardDismissing()` 退场判定（含 120ms `isKeyguardLocked` 缓存）。来源：Oupao `4712`~`4716`。
- 交付审计：`PLAN_0_3_1.json` / `.md` / `PLAN_0_3_1_TABLES.md`（149 节点逐项证据）、
  `INTEGRATION_0.3.0_REPORT.md`（四张表 + 冻结区零改动证明 + 回滚命令）。
- 第三方声明补 `Mangi-11/Flyna`（GPL-3.0）署名行。

## 0.3.2

（versionCode 105）改完设置立刻生效 + 设置页说明收进「?」。

- **修复：改完设置必须重启才生效**（本次反馈的「屏蔽悬浮通知改回关闭，横幅照旧被压」就是它）。
  `pushConfigToHooks()` 一直在发 `ACTION_CONFIG_CHANGED` 广播，但全仓库没有一个接收端，
  而 Hook 进程的 `RemotePreferences` 只是 `start()` 时的进程内缓存、监听器不跨进程回调，
  于是 `applyExternal()` 从没被调用。新增 `hook/ConfigPushReceiver.kt`（解码 → `applyExternal`），
  SystemUI 与 system_server 各注册一份；system_server 极早期 AMS 还没接上会抛 NPE，
  所以按 1s × 30 次退避重试。真机日志 `CONFIG_PUSH_RECEIVER_INSTALLED` + `CONFIG_PUSH_APPLIED`，
  开关改完当场生效，不用重启。详见 `docs/p4k-config-push-receiver.md`。
- **设置页说明改成行尾「?」点开看**：标题下的长说明原来把值挤走（下拉行的值被压成三行），
  现在统一收进行尾「?」，点开是 COUI 卡片弹层；状态类文案（模块状态、版本号、检查更新、
  框架服务、权限、备份结果、通知正文、扇形应用数）仍留在标题下。
  下拉行从 `OverlaySpinnerPreference` 改成「值 + ? + 箭头」的 `ArrowPreference`，
  点开是自绘选项卡（限高滚动 + 打勾 + 取消）。详见 `docs/p4l-help-marks.md`。

## 0.3.1

（versionCode 104）窗口形态智能分流 + 联系人名修复。

- **全屏应用原地变小窗**：应用已经全屏停在前台时，从扇形再点它，现在走 ColorOS 自己的
  `FlexibleWindowManagerService#switchFocusedTaskToZoom(Task)` —— 同一个窗口和 Surface 直接变形，
  不重启 Activity、不建新任务、没有 OPEN 转场，点下去立刻就能看到。此前这条需求试过三条路
  都不通（柔性分屏接口把 task 挪到屏幕外、`startZoomWindow` 返回 -1、`MULTIPLE_TASK` 会把应用关掉），
  记录在 `docs/p4j-foreground-convert.md`。
- **形态按状态分流**（同一套判断，与 `Free` 4.1.8 同源）：全屏 → 小窗（`switchFocusedTaskToZoom`）；
  可见小窗 → 迷你窗（`switchState(task, 2, ...)`，在 `mAtms` 全局锁内调）；
  迷你窗 / 贴边悬挂 → 恢复小窗（`switchState(task, 1, "onSingleTapConfirmed")`）。
  真机三步逐条点通（`ZOOM_SWITCH_STARTED` / `_MINI` / `_RESTORED`），无新建任务、无 Activity 重启。
- **修复：小窗联系人条抽不出对方名字**。原来只看通知正文的正则，漏了 `MessagingStyle`
  里结构化的发送者，于是微信聚合通知常显示成统称；现在先读
  `extras["android.messages"]` 的最后一条 `senderPerson.name`，读不到才退回正文正则
  （正则挪到 `RecentContacts.senderFromText`）。认不出时打
  `CONTACT_BAR_GENERIC_SAMPLE_<pkg>_keys=..._txt=...` 采样，便于下次按真机样本补规则。
  单测新增 8 条（4 正例 / 4 反例），合计 286 例。

## 0.3.0

首个 0.3.0 正式包（versionCode 103）。相对 `0.3.0-p4.17` 的收尾改动：

- **大类总闸关闭时子卡整块不摆出来**（菜单 / 小窗 / 通知 / 系统四页）：原来只是把子卡置灰，
  看起来像「开了但点不动」；现在关掉总闸后整页只留总闸 + 一张「本大类已关闭」说明卡。
  钩子本来就已经撤掉，界面这次跟上了实际行为。
- **修复：停掉角落 gesture monitor 时没释放系统侧通道**，通道仍登记在 input dispatcher 里却没人读，
  下一次触摸会等满 5 秒被判 not responsive，整机弹「进程 "system" 没有响应」。真机 3 次复现
  （`/data/anr/anr_28808_*` 里 system_server main 线程是 idle，正是没人读通道而非主线程阻塞）；
  现在 `stop()` 除 dispose `InputEventReceiver` 外，还会 `InputMonitor.dispose()`（无该方法时取
  `mInputChannel` 直接 dispose），并打 `MONITOR_RELEASED_<dispose|channel>`。复测 3 轮未再复现。
- **修复：通知收纳箱把不属于横幅的通知也收了，还会一条记两遍**。真机验证时发现三点：
  一条横幅会连续经过三个裁决入口（`makeUnlogged` → `makeAndLog` → `makeUnlogged`），三个都调收录，
  于是「一条通知两行」，其中第二行常常只剩包名；而系统原判就是 `shouldInterrupt=false` 的通知
  （shell 命令、提示音之类）根本没横幅被按掉，却照样进箱。现在：只在**系统原判为弹**时收录；
  同一条通知按 `sbn.key` 在 10 秒窗口内只收一次；去重键补上正文（同名不同内容的消息各留一条）。
  真机回归：QQ 两条 + 微信支付三条各占一行，shell 通知条数不变（`docs/p5-acceptance-checklist.md` 二.2）。
- **修复：扇形点图标偶发「什么都不发生」**。真机实测 GitHub 第一次从扇形选中时只留下
  `FREEFORM_LAUNCH_TARGET_UNAVAILABLE`（且不带包名），松手后没有窗口也没有提示 ——
  `ColorOsFreeformLauncher` 拿桌面图标清单递来的组件名去 `getActivityInfo` 校验，解析不出来
  （别名 / 应用升级后组件变化 / 非导出 Activity）就直接判「不可启动」并吞掉点击。
  现在解析失败时退一步问系统要该包的启动 Intent（`getLaunchIntentForPackage`），只要包能起就照常开小窗；
  仍拿不到才判不可用，且日志带上组件名。`launch` / `launchParallel` / `launchFullscreen` 共用同一套解析。
- **修复：聚合支付二级页图标空白 / 分不清格位**。图标原来只在 `panelApps` 里按包名找，而面板列表会排除
  已固定在扇形里的应用（微信就在扇形里），于是微信两格画成占位圆；现在按包名在 扇形 + 面板 + 最近使用
  三处找，仍没有才用 `PackageManager.getApplicationIcon(pkg)` 现画。另外给每格补了右下角**动作角标**
  （收付款＝码、扫一扫＝扫描框），同一个应用的两个动作不再长得一模一样。

## 0.3.0-p4.17

**小窗联系人条：聊天应用开小窗时浮出一排跨应用会话气泡，点一个直达那个会话**（`docs/p4-17-contact-bar.md`）

- 数据层 `hook/notify/contacts/`：`RecentContact`（`pkg#uid|user|chat`，uid 区分应用分身）、
  `RecentContacts` 纯策略（内置聊天应用清单、未读后缀归一化、会话 uri 判定、编码解码）、
  `RecentContactsStore`（挂 SystemUI 通知监听、落盘 `recent_contacts_v1.txt` + 头像目录）。
- 宿主 `ContactBarHook` 挂 `com.oplus.flexibletask.FlexibleController` 的任务回调；窗口用
  `STATUS_BAR_SUB_PANEL(2041)` 才能压住 ColorOS 柔性窗。
- 生命周期随小窗「一轮」：小窗出现即开轮（带打开前 120 秒的消息），关闭/全屏/变迷你窗即清空；
  同一个人合并、不同联系人并存。
- 点击直达会话：修掉 Android 17 BAL 硬化导致的「旧通知点了没反应」
  （`send()` 带 `setPendingIntentBackgroundActivityStartMode(ALLOWED)`，兜底走 AMS 取原始 Intent）。
- 外观：圆/圆角/原图三种形状、圆角可配、无胶囊底、右下角应用角标、分身角标加橙色描边；
  数量可配（`max`，默认 5，超出折第二行，最多两行）。
- 应用范围可在设置页（通知域 →「小窗联系人条 · 识别哪些应用」）自定义，内置聊天应用置顶并带「推荐」，
  留空 = 用内置清单。
- **外观与行为全部搬进设置页**（原来只有 `contact_bar_config.txt` 死配置，设置进程写不进 SystemUI 私有目录）：
  打开方式（小窗 / 全屏）、点完是否保留、头像形状（圆 / 圆角 / 原图）、圆角大小、自动收起（常驻 / 5~30 秒），
  改完经快照下发、SystemUI 侧落盘并重建条子，立即生效；值没变时不触发任何重建。
- 单测 283 例 0 失败；行数门禁 169 文件、gate=0。

### 跟随滞后优化（四轮真机迭代）

- 方案 2：全屏宿主 + 纯 `translation` + 反射收紧 `touchableRegion`，跟随路径零 `updateViewLayout`。
- 迷你 / 侧边态恒 16ms 采样、一拍只反射取一次状态、恢复路径不重建（`a2f3a7e`）。
- 瞬态空矩形原地保持（`CONTACT_BAR_GEO_HOLD`）+ 侧边 220ms 宽限，修掉「移动/缩放结束时跳回初始位置」（`8a1a694`，已验收）。
- **显隐分离**：`windowShown=false` 只切 `alpha` + 空触摸区，不拆窗口；真关闭才 `hideNow("gone")`。
  `alpha` 每次显隐/渲染都重落，`build()` 按当前显隐初始化，避免重建后条子隐形或闪一下。
- **迷你窗直开**：第一眼就是迷你矩形时用 `normalWindowRef()`（上次见到的正常小窗，否则按屏幕比例
  0.808×0.653 反推）合成基准，不再拿迷你矩形当 W0 导致「按正常小窗尺寸摆在大窗位置」。
- `WATCH_tick` 日志扩为 `_sh.._sc.._ty.._sd.._r<rect|none>`，供判定 `shown` / `side` / `windowType` 语义。
- **迷你窗 → 小窗不再跳变**：实测抬手到终态矩形 850~860ms 而 `zoomRect` 全程不动（ColorOS 恢复动画不写该字段），
  改为用 system_server 手势 monitor 的**抬手信号**（`MINI_RESTORE` 广播）起一条本地 **820ms** 补间（曲线直接用
  ColorOS 自己的 `pathInterpolator(0.15, 0, 0.5, 1)`，从 `oplus-framework-res.apk` 的
  `res/anim/oplus_task_open_zoom_interpolator.xml` 挖出），和窗口自己的放大动画同速走；真实矩形一变就撤补间落真值，
  补间跑完真值仍没到则**原地保持**（`TWEEN_HOLD`）等真值，绝不每拍拍回迷你尺寸。
  补间目标用**实时刷新的 `lastNormalW`**（窗口缩下去之前的真实矩形），修掉「拖过/缩过窗口后气泡先飞旧位置再跳」；
  保持态 400ms 看门狗（`TWEEN_END_hold_timeout`），修掉「这一拍没恢复窗口、气泡僵在放大态 9 秒」。
- 真机（PKJ110 / C17）：四个气泡点击全部 `PI_SEND_ok` 并跳到对应会话；`pkg#uid` 日志可区分分身。
- 形态跟随（刚体锚定）：气泡与小窗锚成整体，正常小窗落在老几何（屏宽居中、距底 120dp），
  拖成迷你窗时按同一个等比因子 `s` 一起平移+缩小（实测 `s` 1.0→0.35、`x` 604→1076、`y` 2480→802）；
  最小化成侧边小气泡时收起但不清数据，恢复原样回来。
  期间修掉三个真 bug：锚定门禁误用「首次观测 scale」（小窗入场动画期采样导致锚定永久失效）、
  基准拆成两个可变字段互相污染（曾把气泡算到屏外 `y=4437`）、
  wmshell 线程跨线程 `removeView` 抛异常留下删不掉的孤儿气泡。
- 跟随滞后优化（方案 2）：窗口改成全屏宿主，气泡移动/缩放只走 `translation` + `scale`，
  跟随路径零 `updateViewLayout`（省掉每帧一次 WMS relayout + traversal）；
  触摸区用反射挂 `ViewTreeObserver.OnComputeInternalInsetsListener` 收紧到气泡视觉矩形
  （`TOUCHABLE_INSETS_REGION`，无变换时为空区），装不上则自动退回小窗口模式；
  采样 40ms→16ms、静止 500ms→120ms，首拍即高频。
- 恢复路径收尾：迷你态 / 侧边小气泡态恒 16ms 采样（这两种形态随时会被点开，恢复是系统动画，
  等低频拍再动就已经晚了），一拍只反射取一次 zoom 状态；迷你态不再因「聚合为空」或 `autohide` 到点
  拆窗口（一拆，点回小窗就得重新 `addView`，正是「迷你窗先变、气泡慢半拍」的来源）；
  `hideNow(reason)` 记录 `CONTACT_BAR_HIDE_<side|mini|empty|rebuild|timeout|keyguard|caller>`
  只在实际移除成功后打，拆窗人可溯。
## 0.3.0-p4.16

**锁屏数字键盘滑动输入：按住不松，滑过别的数字继续输入**（`docs/p4h-keyguard-slide.md`）

移植 oupao `KeyguardSlide.kt` 的思路，只做 ColorOS 17。参考实现挂的
`COUINumericKeyboard#onTouchEvent` 在 C17 上**一次都收不到触摸**；真机解包 SystemUI 后确认
入口是 `com.coui.appcompat.passworddial.key.PasswordDialKeyView#dispatchTouchEvent`，
每格键自己挂着 ROM 的 `OnClickListener`，`performClick()` 即输入，光效/震动也在这层。

- 新增 `hook/keyguard/DialHitTest.kt`：判断落点是否在「键中心直径 2/3 的圆」内、抖动阈值、
  几何合法性检查，全是纯函数（6 个单测）。
- 新增 `hook/keyguard/KeyguardSlideHook.kt`：DOWN 落在数字键就接管并补一次点击，MOVE 只有滑进
  **别的**数字键中心圈才再输入一次，UP/CANCEL 收光效；`ThreadLocal` 防合成事件递归；
  非数字键、触摸探索期、开关关闭时完全不接管。
- 新增 `config/SystemSwitches.kt`，把 `navHandleImmersive` / `recentsClearOnBoot` / `keyguardSlide`
  三项同构读法收在一处，好让 `ModuleSettingsSnapshot` 继续守住只许变小的基线。
- `KEY_KEYGUARD_SLIDE = keyguard_slide_v1`，**默认关**（锁屏是高风险区域，点名才开）；
  设置页「系统」新增「锁屏键盘滑动输入」卡片，接 `setKeyguardSlide` 全链路。
- 单测 269 例 0 失败；行数门禁 163 文件 34739 行、无告警。
- 真机（1440×3168）：`4 → 6` 一次滑动圆点从 0 变多，日志连续 `KEYGUARD_SLIDE_INPUT_*_oktrue`；
  随后用普通点击输入正确 PIN 一次解锁成功，`deviceLocked=0`，证明接管没有破坏原厂点击。

## 0.3.0-p4.15

**叠放错开：锚点改到邻居 top，四扇终于落在 366/550/734/918**（`docs/p4e-zoom-cascade.md` 追加「锚点」修订）

p4.13 装机后用户开四扇，顶边 369/476/583/681（≈原厂 96px 间距），功能等于没生效。日志揭示两层原因：

- **`others` 里永远只有一扇窗**（`_o1`，`_ot` 只有一个值）：它是系统这次要避让的那个邻居，
  不是全部小窗；而系统给的 `top` 恰好等于「邻居 top + 96」，原厂自己的级联间距。
- 于是「从 `top` 再补一整档」每扇都多偏 96：462→646→923（被 topMax 夹住）→1019 越界，
  最后一扇往回找空位落到 651，直接叠回第二扇身上。

修法：

- `CascadePlacement`：锚点改成 `others.maxOf { it.top }`，候选从 `anchor + step` 起算；
  容差保留一整档（`max(1, abs(step))`），间距不足一档继续补齐。
- `FloatCascadeHook`：首窗基准兜底改按 `windowBounds.height() × WINDOW_TOP_RATIO`（≈366px），
  不再拿当前 top 当基准；日志尾部加 `_n<数量>` 与 `_ot<邻居 top>`，用于确认钩子读到的上限和邻居。
- 单测 263 例 0 失败；新增「锚在邻居上而不是系统给的 top 上」，并把「间距不足一整档」的期望改成
  锚点 + 一整档。
- 真机（1440×3168、step 184px）：四扇顶边实测 **366 / 550 / 734 / 918**，末扇下沿 2987 未碰底栏。

## 0.3.0-p4.13

**叠放错开幅度可调：按屏幕与数量分档、无级滑条带推荐点**（`docs/p4e-zoom-cascade.md` 追加「可调幅度」一节）

p4.12 的错开量是硬的「可见高 12%」，两扇好看、六扇以上就不够用。现在改成
「余量 ÷ (数量-1)」的量程，滑块在量程内无级调节，并给一个推荐点。

- 新增 `config/CascadeStepRange.kt`：`of()` 用钩子侧真实几何、`estimate()` 给设置页用比例估算；
  `MIN_STEP_DP=24`、`RECOMMEND_RATIO=12%`、`MAX_RATIO=25%`；`resolve()` 把 0 解释成推荐值、
  越界夹取、距推荐 ≤ 量程 3% 吸附；`recommendedCount()` 给出「推荐同时开几个」。
- 本机（792dp 屏、可见 517dp、余量 140dp）：2 扇 62dp/248px、3 扇 62dp、4 扇 46dp/184px、
  5 扇 35dp、6 扇 28dp、更多贴 24dp 下限；推荐数量 3。
- `ModulePreferences.KEY_CASCADE_STEP_DP`（默认 0 = 跟随推荐，上限 300dp）、`ZoomSwitches`、
  `ModuleSettingsSnapshot`、`FrameworkConnectionRepository.setCascadeStepDp` 全链路打通。
- UI：`CouiSlider` 支持 `keyPoints` 透传（COUI 原生圆点 + 磁吸，不再画步进珠子）；
  「小窗」页数量 spinner 下方新增「叠放错开幅度」，数量 < 2 或跟随系统时置灰；
  「同时最多小窗数」的说明里直接写推荐数量（本机推荐 3 个），不另起一行提示。
- `FloatCascadeHook`：首窗记基准顶边，按真实几何算量程、`resolve` 后乘 density 回 px 传给
  `CascadedTop(stepPx)`；日志尾部加 `_st<步长px>`。
- 设置页单独拆到 `ui/ZoomLimitCard.kt`（`SettingsCards.kt` 890 行，比基线 938 更瘦）。
- 单测 262 例 0 失败（新增 `CascadeStepRangeTest` 10 例）。
## 0.3.0-p4.12

**叠放错开：换成真落点 `avoidOverlappingAreas`，scale 与坐标系都校准了**（`docs/p4e-zoom-cascade.md` 全文重写）

p4.10 虽然把窗口挪动了，但输入是错的：`calcLaunchBounds` 的第二个参数不是「已有小窗」，
而是屏幕账 `displayBoundsList`；scale 也去 `args[3]` 取 Float，实际它是个 `FlexibleTaskInfo`。

- 反编译 `oplus-services.jar` 逐方法核对后改钩 `avoidOverlappingAreas(Rect, ArrayList<Rect>, int, float, int)`：
  第 2 个参数才是已有小窗矩形（实测第 1 窗 size=0、第 2 窗 size=1），第 4 个是 scale（0.80833334）；
- 坐标系用截图逐行量过：可见上沿 = `rect.top`，可见高 = 高 × scale（第二窗 702 + 2560×0.8083 = 2771 对得上），
  所以错开只改 `top`，宽高不动；
- `topMax` 从被低估的 432 回到 923，只在真的没余量时才放弃；
- 真机：`ZOOM_CASCADE_applied_from462_next702_o1_s0.80833334_h2069_max923_b2992`，
  两窗可见上沿 366 / 702（原厂只差 96），下沿 2771 未碰底栏。

> p4.10、p4.11 是纯诊断版本，未单独发布，这里合并记录。

## 0.3.0-p4.9

**叠放错开：按实际余量走，下面放不下就往上错**（`docs/p4e-zoom-cascade.md`）

真机数据（17.0.1 / 1440×3168）：小窗本体 1440×2560，屏幕纵向只剩 ~600 px 余量，
系统自己先按 96 px 斜向错开过一次，于是原来那套「步长固定 240、越界就放弃」几乎必然放弃：

- `ZOOM_CASCADE_SKIP_RANGE_t462_o1` —— 想往下挪 240，可 `topMax ≈ 608`，一挪就出屏；
- 步长改成**按该方向的实际余量收缩**（余量不足一个步长就按余量走，低于 60 px 才不走）；
- 容差跟着实际步长走（余量 100 时，错开 100 就算分开了，不再拿 240 的一半去判它没分开）；
- 往下没位置时改试**往上**同样规则，上下都没余量才保持原样；
- 单测 12 例（新增「往下放不下就往上错开」「余量不足按余量走」「上下都没空间保持原样」）。

> 待真机确认：连续开 3 个小窗看顶边是否两两分开 ≥ 60 px。

## 0.3.0-p4.8

**修复：叠放错开挂错了方法（真机没生效）**（`docs/p4e-zoom-cascade.md` 已重写对应段落）

- 原钩子 `avoidOverlappingAreas(Rect, List, int, float, int)` 在 17.0.1 上**一次都没被调用**：
  钩子装上了、没有任何入口日志；实际落点走
  `calcLaunchBounds(Rect, ArrayList<FlexibleTaskInfo>, Boolean, FlexibleTaskInfo, Integer)`；
- 改挂 `calcLaunchBounds` / `layoutLaunchBounds` / `layoutLaunchBoundsWhenDisplayChanged`
  （与横屏落点同一批，`ZOOM_CASCADE_INSTALLED_n3` 确认三个都挂上）；
- 已有小窗列表改成从 `FlexibleTaskInfo` 反射取矩形（`getBounds`/`getLastBounds`/`mBounds` 依次试），
  取不到就跳过该项，不猜；
- 每个早退分支都补了只报一次的探针日志（`ZOOM_CASCADE_GATE_inactive` /
  `_NO_RECT_` / `_NO_OTHERS_` / `_NO_SPANS_` / `_NO_CONFLICT_` / `_SKIP_RANGE_`），
  真机上不会再出现「装了但看不出发生了什么」；横屏落点也补了 `ZOOM_SIDE_ARGS_` 参数留痕。

> 真机：`ZOOM_CASCADE_INSTALLED_n3`、落点参数
> `pc5_Rect-ArrayList-Boolean-FlexibleTaskInfo-Integer` 均确认；**错开本身还没走通完整验证** ——
> `adb shell input` 注入的滑动在 `pilfer()` 接管指针后会被截断（扇形刚呼出就收），
> 需要手指真实划一次才能开两个小窗看效果。

## 0.3.0-p4.7

**修复：三处只有真机才暴露的钩子链路问题**（`docs/p4g-hook-chain-fixes.md`）

- system_server 没注入：覆盖安装后 LSPosed 顶着旧的 `apk_path` 解析失败，直接跳过模块；
  让 lspd 重扫 + `setprop ctl.restart zygote` 后 `(system)` 侧安装码全部出现
  （角区手势在 ColorOS 17 走 system_server 的 gesture monitor，缺它整条链就断）；
- 数量上限 getter 每帧 NPE：重入保护的 `ThreadLocal<Boolean>` 未初始化，首次取到 null；
- launcher 触摸服务类名在 17 上退回 `com.android.quickstep.TouchInteractionService`，
  改为按候选列表加载，恢复 `LAUNCHER_CORNER_INPUT_HOOK_INSTALLED`。

> 真机验证：`(system)` 侧 `ZOOM_CASCADE_INSTALLED` / `ZOOM_LIMIT_FIRST_2_TO_2` 均出现，
> `Exception in hooker` 归零，桌面左下角扇形呼出正常。全套 250 例 0 失败。

## 0.3.0-p4.6

**小窗域：平行小窗（默认关）**（`docs/p4f-parallel-zoom.md`）

- 应用停在全屏「二级页」（朋友圈、聊天详情等）时，再以小窗打开它：另开一个显示主界面的小窗，
  全屏那页原地留着、700ms 后顶回前台；应用本来就在主界面时仍是原来的原地缩成小窗；
- 判定只认「全屏 task 的栈顶是不是启动 Activity」，读不到事实一律退回普通开窗；
- 启动带 `MULTIPLE_TASK`，singleTask 应用才会新建 task 而不是复用现有那份；
- 小窗页独立开关（`parallel_zoom_v1`，默认关），受小窗大类总闸约束；
- 刻意不做返回兜底：二级页按返回仍可能回桌面，限制写在文档里；
- 顺带把 `ControlScreen` 的小窗页抽成 `ui/ZoomTab.kt`（802 → 773 行），
  大类总闸推导抽成 `config/CategoryGates.kt`（并补 5 例单测），
  小窗四项读取抽成 `config/ZoomSwitches.kt`，浮层窗口参数抽成 `window/CornerOverlayParams.kt`；
- 19 例单测（判定 9 + 大类推导 5 + 既有快照往返覆盖新字段），全套 250 例 0 失败；行数门禁 exit=0。

> 真机验证：设备 root 未恢复，本轮只到构建 + 单测，未上真机。
## 0.3.0-p4.5

**小窗域：叠放自动错开**（`docs/p4e-zoom-cascade.md`）

- 上限 ≥ 2 时，新小窗若与已有小窗「横向重叠且顶边齐平」，自动往下挪一个步长（可见高度 12%，夹 60–240 px）；
- 挂 `OplusFlexibleTaskLayoutPolicy#avoidOverlappingAreas`，系统算完之后只改 Rect 的 y，宽高与缩放不动；
- 可用范围从策略对象自己的窗口区/状态栏/导航栏读，越界就整体放弃；
- 没有单独开关：上限 1 或「跟随系统」时它本来就不该介入，想关就调回 1；
- 10 例单测（步长、横向过滤、逐级下挪、越界放弃、生效条件）。

> 真机验证：设备 root 未恢复，本轮只到构建 + 单测（236 例 0 失败），未上真机。
## 0.3.0-p4.4

**通知域：通知收纳箱**（`docs/p4d-notif-box.md`）

- 被「屏蔽悬浮通知」按掉的横幅自动进箱：最新在前、同包同标题只留一条、最多 20 条、保留 3 天；
- 箱子落在 `Settings.Global`（`flymefreeform_notification_box_v1`），SystemUI 写、模块 App 读；
- 清空由 App 发广播、SystemUI 代写 —— App 没有 `WRITE_SECURE_SETTINGS`；
- 只记我们亲手按掉的那几条，不掺系统免打扰，也不镜像通知栏；
- 顺带把通知域卡片从 `ControlScreen` 抽到 `ui/NotifyTab.kt`（该文件 832 → 802 行，回到基线以内）。

> 真机验证：本轮装机后设备失去 root（KernelSU 显示「未安装」、无 `su`、`lspd` 未运行），
> 收纳箱与「SystemUI 侧钩子是否真的装进去」都还没在真机上走通，恢复 root 后补验。
## 0.3.0-p4.3

**系统域：软重启**（`docs/p4c-soft-reboot.md`）

- 只重启 zygote / system_server，不动内核与数据；改完模块想立刻生效时用；
- 入口在设置页而不是电源菜单：真机 `services.jar` 里没有 `GlobalActions`，ColorOS 17 的电源菜单是自绘的，
  先把动作打通、入口放能看见的地方；
- 触发走配置里的请求号（只认严格变大），不开广播 —— 广播等于给任何应用一个软重启按钮；
- 两次点击确认（5 秒窗口），关总闸时请求会被吃掉、不执行；
- 真机实测：点完 zygote64 由 PID 27715（06:25 启动）变为 21834（06:28 启动），约 60 秒回到锁屏。
## 0.3.0-p4.2

**系统域：游戏模式里连系统 Aicy 建议也安静**（`docs/p4b-aicy-game-silence.md`）

- 「游戏模式下少打扰」多出第三行：进游戏时把系统自带的「语音助手游戏免打扰」打开；
- 原值先备份到我们自己的 `Settings.Secure` 键，退出游戏 / 关掉开关 / 模块停用都还回去；
- 不反解 Aicy 的窗口：它所在的 `com.coloros.floatassistant` 全混淆且不在 hook 作用域，
  改为跟随系统开关，可逆、可读回；
- 机型没有这个键时什么都不写，只记 `AICY_KEY_MISSING`（最坏是没效果，不会乱改设置）；
- 决策是纯函数 `AicyGameSilence.decide`，幂等 + 宁可多还原，5 例单测覆盖。

## 0.3.0-p4.1

**系统域：聚合支付二级页**（`docs/p4a-pay-page.md`）

- 「更多」面板顶栏多一个支付入口，点开是同一块面板里的 2×2 支付页，返回回到应用列表；
- 四格固定顺序：微信收付款 / 微信扫一扫 / 支付宝付款码 / 支付宝扫一扫，每格可单独关；
- 窗口形态跟随小窗大类总闸：开着落成小窗，关着普通全屏 —— 点了必须有反应；
- 启动走显式 Activity 与 `alipays://` 深链，失败按 `PAY_LAUNCH_*` 打点；
- 一口都不开时面板里连入口都不出现，不做「点进去是空的」；
- 分身（`pkg#uid`）这一批不做：目录里还没有分身条目，做了就是点开进主账号的假功能。
## 0.3.0-p3.38

**系统域：游戏模式下额外静默**（`docs/p3f7-game-mode-silence.md`）

- 检测到游戏模式时，模块的气泡通知与即时建议一律不出；进游戏那一刻正显示的气泡会收掉，退出立即恢复；
- 与「游戏模式暂停角区呼出」各管一头：那条管呼出，这条管别弹东西，可以只开一个；
- 判定收在 `GameModeSilence` 一处（配置 × 游戏模式），读不到游戏模式按「不在游戏」处理；
- 气泡的三条入口（新通知 / 连接补扫 / 建议）在控制器内统一先判，避免漏掉一条；
- 系统 Aicy 气泡不在范围：需反解 ROM 且无真机验证条件，不盲写。
## 0.3.0-p3.37

**通用页：日志中心**（`docs/p3f6-log-center.md`）

- 记录模块自己（App 进程）的连接探测、配置落盘与下发、连接隔离，滚动写盘、两段各 4MiB（合计 ≤ 8MB）；
- 通用页新增入口行（行尾显示占用 KB），二级页可看最近 200 行、刷新、清空、导出成文本；
- 导出文件带摘要头（版本 / 机型 / 系统 / 框架状态 / 大类总闸），不含应用清单与配置全文；
- 不抓 logcat：普通应用读不到 system uid 的日志，页面明确指向 LSPosed 面板看系统进程细节。
## 0.3.0-p3.36

**系统域：侧滑扩展**（`docs/p3f5-side-swipe.md`）

- 边缘内滑开始返回手势后**不松手**：接着上滑 / 下拉越过距离阈值就执行动作，同时取消这次返回；
- 两种模式可对调：切窗口形态（全屏 ↔ 普通小窗，就地切换、不重建任务）或打开「更多」面板；
- 判据是方向 + 距离，不是停留时长 —— 中途滑回原位或直接松手，照常返回；
- 上滑按 0.4 折算（补偿返回手势前段收不到行程）；下拉要过整段 20° / 最近一段 15° 两道角度闸，防斜划误触；
- 手势在 SystemUI 识别、经校验 uid 的广播交给 system_server 执行；三级门禁之外，开面板还要求菜单大类总闸开启；默认关。
## 0.3.0-p3.35

**系统域：多任务里隐藏迷你窗卡片**（`docs/p3f4-recents-hide-mini.md`）

- 多任务只藏「迷你窗」（状态 2/5/8），正常小窗的卡片保留 —— 关掉小窗后还能从多任务回到那个应用；
- 钩子装在桌面进程的过滤器上，按方法签名定位，不看混淆后的类名 / 方法名；
- 分屏组（含第二个任务）一律跳过，交原厂逻辑处理；
- 三级门禁：模块总闸 × 系统大类总闸 × 本功能开关；默认关。
## 0.3.0-p3.34

**通用页：检查更新**（`docs/p3f3-update-check.md`）

- 通用页新增「当前版本 / 检查更新」卡，一次请求读 GitHub 最新 Release，与本地版本按数字段比对；
- 四态一行到底：未检查 / 检查中 / 已是最新 / 有新版本（此时点击直接打开发布页）；
- 版本比较不用字符串：`p3.34 > p3.9`，避免「版本号越大反而提示无更新」；
- 模块此前不联网，本次补 `INTERNET` 权限；除这一次 GET 外不上报任何数据。
## 0.3.0-p3.33

**系统域：内容拖拽白名单**（`docs/p3f2-drag-unlock.md`）

- 长按文字/图片可拖出（内容传送门），按应用放开：只给名单里的应用补拖拽配置；
- 双钩子分工：配置对象负责匹配、原始 XML 只负责让应用侧 init 跑起来（不写控件表，避免被重解析覆盖）；
- 排除桌面 / 系统界面 / 设置，游戏模式一律不接管；
- 三级门禁：模块总闸 × 系统大类总闸 × 本功能开关 × 名单非空。

## 0.3.0-p3.32

**通用页：配置备份与恢复**（`docs/p3f1-settings-backup.md`）

- 可把全部设置导出成一个纯文本文件（一行一个键），也可从备份整份恢复；
- 格式复用内部快照的 `writeTo` / `readFrom`，越界值恢复时会被钳制，不会写坏配置；
- 恢复走仓库唯一落盘通路，改完自动下发给 Hook 进程，不需要重启；
- 用系统文件选择器，不申请存储权限。
- 顺带修掉行数门禁脚本在「基线文件变胖」分支上的语法 bug（原先会崩溃而不是失败）。

## 0.3.0-p3.31

**系统域开篇**

- 新增「重启后清空最近任务」（`docs/p3e1-recents-clear-boot.md`）。
  开机解锁后由 system_server 自己清一次多任务列表：只从列表移除、不杀进程，
  正在前台或小窗里的应用不受影响。默认关。

## 0.3.0-p3.30

**剪贴板建议**（`docs/p3c7-suggestions.md`）

- system_server 侧挂 `ClipboardService` 写入方法，分类后把一小段文本广播给 SystemUI；
- 7 类识别：电话 / 链接 / 购物 / 应用链接 / 快递 / 地址 / 坐标，各自带一个点击动作；
- 一张地图分享卡片可以同时给出地址、电话和链接，各自成一颗气泡。

## 0.3.0-p3.29

**即时建议**（`docs/p3c7-suggestions.md`）

- 手电筒还开着、插上耳机、刚装好应用三类建议，借气泡的位置显示；
- 总闸 + 四类子项，三级门禁与其它功能一致。

## 0.3.0-p3.28

**气泡到点三态 + 内容浮层**（`docs/p3c6-bubble-preview.md`）

- 到点行为由「变暗 / 消失」两态扩为「变暗 / 贴边 / 消失」，旧键自动迁移；
- 可选「显示内容」：气泡旁展开一小块内容卡（应用名、标题、正文，`StaticLayout` 折行）。

## 0.3.0-p3.27

**气泡通知**（`docs/p3c5-bubble.md`）

- 通知以小圆球形式浮在屏幕边缘，可拖动；到点行为三档；
- 四级门槛：模块总闸 → 通知大类 → 气泡开关 → 白名单非空。

## 0.3.0-p3.26

**名单页三处修复**

- 工具项伪包名相同导致的「勾一个全选」；
- 已选应用排到前面，返回时保留进入前的底栏分类。

## 0.3.0-p3.24 / p3.23

- 指定应用屏蔽悬浮通知（`docs/p3c3-heads-up-scope.md`）；
- 小窗自动贴边：前台是桌面时把浮动小窗贴到最近的一侧（`docs/p3d2-auto-dock.md`）。

## 0.3.0-p3.22 ~ p3.15

**小窗长按三态**（`docs/p3d1-mini-long-press-mute.md`）

- 长按迷你窗/浮标：关闭声音 / 静音 / 暂停播放，按住即生效、松手回弹。

## 0.3.0-p3.14 ~ p3.11

**通知域前两项**

- 状态栏滚动通知（`docs/p3c1-status-ticker.md`）；
- 屏蔽悬浮通知（`docs/p3c2-heads-up-silence.md`），来电豁免。

## 0.3.0-p3.10

**小窗落点与数量**

- 横屏小窗贴哪一侧（`docs/p3b-window-placement.md`）；
- 小窗数量上限与超出裁决（`docs/p3a1-zoom-limit.md`）。

## 0.3.0-p3.5

**窗口手势**

- 拖小窗左右边缘变全屏（触发区 18dp → 28dp）；
- 拖小窗底部横条上滑变迷你窗；
- 导航条沉浸、轻量打开（`docs/p3a3-lightweight-launch.md`）。

## 0.3.0-p3.0

**P0–P2 重构**

- P0：角区呼出时不再连带拉起系统最近任务；
- P1：三级门禁（模块总闸 → 五大类总闸 → 子功能），大类关闭撤钩而非判定 false；
  三个超大文件拆分，新增 `tools/check-kotlin-file-size.ps1`；
- P2：全量迁到 coloros-ui（COUI 2.1.0），五大类底栏（菜单 / 小窗 / 通知 / 系统 / 通用），
  每类第一张卡是该类总闸；自写 `PageStackHost` 替换 navigation3（APK −295KB，
  返回后不再吞掉首次点击）。

## 更早

上游 `Mangi-11/FlymeFreeform` 的历史见其仓库；本衍生版在 `dbbf0d5` 基础上
完成 ColorOS 17 适配、扇形图标裁白与「全部」面板关闭按钮修复，详见 README。


