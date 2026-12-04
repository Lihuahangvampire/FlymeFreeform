# 真机验收清单（0.3.0 收口前）

设备：OPPO PKJ110（Find X8 Ultra），Android 17 / SDK 37，1440×3168，density 640（1dp = 2.5px）。
adb：`D:\AndroidSdk\platform-tools\adb.exe`，序列号 `6fb60354`。

## 前置：LSPosed 必须真的在跑

```
su -c "ps -A | grep -Ei 'zygiskd|lspd'"
```

两条都没有时，`SystemUI` / `launcher` / `sidebar` / `system_server` 里一条模块日志都不会出现 ——
这时候看到的「功能没反应」全是环境问题，不是模块问题。**先确认这两条进程存在，再往下验。**

日志统一用 `adb logcat -s FlymeFreeform` 看；每条功能的通过判据都是「期望代码出现 + 行为符合」。

## 一、已验收（历史轮次，回归时抽验）

| 项 | 触发 | 通过判据 |
|---|---|---|
| 角区呼出扇形 | 距左/右下角 125px 内斜向内上滑 | 扇形出现，**不出现**最近任务；热区外上滑照常回桌面 |
| 软重启（p4.3） | 系统页 → 立即软重启 → **1 秒内再点一次** | `zygote64` PID 变化、`sys.boot_completed` 60s 内回 1、adbd 不断 |
| Aicy 游戏静默（p4.2） | 进游戏 → 开小窗 | `settings get secure speech_assist_game_do_not_disturb` 保持用户设定 |

## 二、待验收（p4.4 / p4.5 / p4.6，均在 root 恢复后跑）

### 1. SystemUI 侧钩子是否装上 —— ✅ 已验收（0.3.0，2026-12-04 20:50）

```
su -c "ps -A | grep com.android.systemui"        # 拿 pid
adb logcat -d -s FlymeFreeform | findstr SYSTEMUI
```

- 实测（SystemUI pid 23103，zygote 重启后一轮）：`SYSTEMUI_CORNER_SPY_HOOK_INSTALLED`（20:50:00.465）、
  `STATUS_TICKER_INSTALLED_n1`（20:50:04.810）、`HEADS_UP_SILENCE_INSTALLED_n2`（20:50:04.812）、
  `NOTIF_BOX_INSTALLED`（20:50:04.813）；system_server 侧 `ZOOM_CASCADE_INSTALLED_n1`（20:49:50.614）。
- 若只有 system_server 的日志、SystemUI 一条没有：先确认上面「前置」两条进程在；
  仍在的话说明 adb 覆盖安装后 lspd 没重扫模块列表 → 完整重启一次再看。

### 2. 通知收纳箱（p4.4）—— ✅ 已验收（0.3.0，2026-12-04 21:18）

1. 通知页 → 屏蔽悬浮通知（全部或指定应用）→ 选一个会弹横幅的应用（如微信/QQ）；
2. 让那个应用发一条通知（另一台设备发消息最省事）；
3. 通知页 → 通知收纳箱。

- 期望：横幅不弹；收纳箱里出现一条，时间/应用/标题/正文齐；点「清空」+「刷新」后列表空且不再回来。
- 实测（SystemUI pid 22007，屏蔽范围=全部应用）：QQ 两条（`vampire` / `vampire(2条新消息)`，21:15）、
  微信支付三条（21:12–21:14）各占一行，无重复行；收纳箱计数与 Settings 里的行数一致（12 条 / 12 行）；
  点「清空」后 `flymefreeform_notification_box_v1` 变空串、日志 `NOTIF_BOX_CLEARED`（21:18:21），
  点「刷新」后显示「0 条 / 还没有收进来的通知」。
- 日志：`NOTIF_BOX_COLLECTED_n<n>_<包名>`（前 3 条与每 20 条各留一行）、`NOTIF_BOX_INSTALLED`、`NOTIF_BOX_CLEARED`。
- 边界：收纳箱上限 20 条、只留 3 天、同包 + 同标题 + 同正文才算重复（同名不同内容的消息各留一条）。
- **实测踩出来的两条口径**（0.3.0 已修）：
  1. 一条横幅会被三个裁决入口各问一遍（`makeUnlogged` → `makeAndLog` → `makeUnlogged`），
     不去重就会「一条通知两行」，且第二行常常只剩包名 —— 按 `sbn.key` 10 秒窗口去重；
  2. 只在**系统原判为弹**（`shouldInterrupt=true`）时才收录。shell 通知、系统提示音这类原判就是 false 的，
     根本没有横幅被按掉，收进去等于凭空多出一条用户没见过的记录。
- 负向判据：`adb shell cmd notification post -t 负向测试 ff_neg …` 之后收纳箱条数不变、日志无 `NOTIF_BOX_COLLECTED`
  （实测 12 条 → 12 条）。
- 已知交互：清空是 SystemUI 代写 Settings，页面不会自动重读 → 点「刷新」；通知页上的「N 条」也只在进入页面时读一次。


### 3. 小窗叠放自动错开（p4.5）—— ✅ 已验收（0.3.0，2026-12-04 21:31）

1. 小窗页 → 同时最多小窗数 = 4；
2. 连开 4 个不同应用的小窗（角区或面板都行）。

- 期望：相邻两个小窗顶边至少错开 `可见高度 × 12%`（本机约 240px 上限，通常 200px 左右），不是四条顶边齐平；
- 实测（手指扇形连开 4 扇：KernelSU / Gmail / QQ 音乐 / 哔哩哔哩）：
  `dumpsys activity activities` 里四个 task 的 `mBounds` 顶边 **366 / 550 / 734 / 918**，相邻正好 184px = 46dp；
  最后一扇可见下沿 918 + 2069 = **2987 < 2992**（底栏），没有被导航栏压住；
- 日志：`ZOOM_CASCADE_INSTALLED_n1`（每进程一条）；`ZOOM_CASCADE_applied_from646_next734_o1_s0.80833334_h2069_max923_b2992_st184_n4_ot550`、
  `..._from830_next918_..._ot734`（`_st184` = 步长、`_n4` = 数量、`_ot` = 锚点邻居 top，取链尾）；
- 反向验证（开关整体让位）：上限切「跟随系统」后再开，日志出现 `ZOOM_CASCADE_GATE_inactive`（22:18:41），
  三个小窗顶边变成 **366 / 462 / 654**（96px 的原厂级联、第二扇跳 192px 让位），错开 184 完全消失；
  另外「跟随系统」下系统只保留自己的上限，多开的会被收成侧边气泡 —— 这是原厂行为，
  所以「四个都叠在一处」这个反例在本机无法成形，用 96px 级联 + `GATE_inactive` 代替。
- 注意：调用「最近任务 → ••• → 浮窗」不算这条路径（那是任务形态转换，不进 `avoidOverlappingAreas`，
  日志只有 `ZOOM_CASCADE_INSTALLED`，开出来也不是小窗）；必须真手指呼出扇形开窗。


### 4. 平行小窗（p4.6，默认关）—— ✅ 已验收（0.3.0，2026-12-04 22:34）

1. 小窗页 → 打开「平行小窗」；
2. 微信（或 QQ）全屏停在朋友圈 / 聊天详情页；
3. 角区呼出扇形 → 选同一个应用。

- 期望：小窗里是**主界面**（聊天列表），全屏那页仍在，小窗浮在它上面；
- 实测（微信全屏停在公众号图文页 → 扇形选微信）：`PARALLEL_ZOOM_STARTED com.tencent.mm.ui.LauncherUI keep_task=256`；
  任务列表里同时有 `#257`（新小窗，顶边 366）与 `#256`（被保留的全屏页，`sz=2`）；
  截图里小窗是微信聊天列表（底部「微信/通讯录/发现/我」齐全），背后全屏仍是那篇图文；
- 反向验证：关掉开关 → 同一操作变成「二级页被原地缩成小窗」；
- 已知限制：二级页按返回仍可能直接回桌面（本项刻意没做返回兜底，见 `docs/p4f-parallel-zoom.md`）；
- 失败码：`PARALLEL_ZOOM_NOT_STARTED`、`PARALLEL_LAUNCH_SECURITY_REJECTED`、`PARALLEL_LAUNCH_START_FAILED`。


### 5. 聚合支付面板（p4.1）—— ✅ 已验收（0.3.0，2026-12-04 22:41 / 23:0x）

1. 系统页 → 打开「聚合支付」总闸（四个动作默认全开）；
2. 「更多」面板顶栏 → 支付入口 → 2×2 二级页 → 点一格。

- 期望：微信付款码 / 扫一扫、支付宝付款码 / 扫一扫各自在小窗里打开；
- 实测（点左上「微信收付款」）：`PAY_LAUNCH_STARTED wechat_paycode freeform=true`，
  微信「收付款 / 付款码」以小窗打开（顶边 366，barcode + 二维码 + 零钱通都在），
  与格子标签一致 —— 左上格确实直达付款码页，不是错格；
- **顺带修掉两个界面缺陷**（同一提交）：
  1. 图标空白：原来只在 `catalog.panelApps` 里按包名找图标，而 `panelItems` 会排除**已固定在扇形里**的应用
     （微信就在扇形里）→ 微信两格画成占位圆。改为按包名在 扇形 + 面板 + 最近使用 三处找，
     再退回 `PackageManager.getApplicationIcon(pkg)` 现画；
  2. 分不清格位：同一应用的两个动作图标相同，补了右下角 **动作角标**（收付款＝码、扫一扫＝扫描框），
     应用身份仍由图标承担；
- 失败码：`PAY_LAUNCH_TARGET_UNAVAILABLE`（没装 / 深链没人接）、`PAY_LAUNCH_SECURITY_REJECTED`、
  `PAY_LAUNCH_ENV_BLOCKED`、`PAY_LAUNCH_UNKNOWN_ACTION`。


## 三、0.3.0 收尾验证（2026-12-04，PKJ110 / C17）

### 1. 大类总闸关闭 → 子卡整块不摆出来

四页逐页关掉总闸，`uiautomator dump` 只剩总闸 + 说明卡（「本大类已关闭 / 打开上面的总闸后，
这里才会出现具体设置项；关闭状态下模块不会挂任何钩子。」）；重新打开总闸，子卡立即回来。

| 页 | 关总闸后的文本节点 | 打开后 |
|---|---|---|
| 菜单 | `呼出菜单` + `角落热区…` + `本大类已关闭` + 说明 | 左下角手势 / 右下角手势 / 触发热区形状 / 角落触发范围 … 全回来 |
| 小窗 | 同上（`小窗` + 说明卡） | 同时最多小窗数 / 叠放错开幅度 / 解除应用准入限制 … 全回来 |
| 系统 | 同上（`系统增强` + 说明卡） | 横条沉浸 / 内容拖拽 / 重启后清空最近任务 … 全回来 |
| 通用 | 无大类总闸，不受影响 | — |

### 2. 顺带修掉的整机 ANR（真问题，已复测）

- 现象：关掉「菜单」大类总闸后再触摸，整机弹「进程 "system" 没有响应」，`am_anr` 记录为
  `[Gesture Monitor] FlymeFreeform-corner is not responding. Waited 5000ms for MotionEvent … action=DOWN`。
- 取证：`/data/anr/anr_28808_2026-12-04-20-39-23-297` 里 system_server 的 `"main"` 停在
  `MessageQueue.nativePollOnce`（**空闲**）——不是主线程被阻塞，而是我们的 gesture monitor 通道没人读。
- 修法：`SystemServerGestureMonitor.stop()` 原来只 dispose `InputEventReceiver`、没注销系统侧通道；
  现在先 `InputMonitor.dispose()`，无该方法时取 `mInputChannel` 直接 dispose，并打
  `MONITOR_RELEASED_<dispose|channel>`。
- 复测：同一路径（关菜单总闸 → 连续点击 → 切页 → 再关系统总闸）3 轮，`am_anr` 计数 0。

## 四、环境踩坑记录（别再走回头路）

- **reboot 会让本机的 root 掉线**：KernelSU 不是持久安装，`adb reboot` 之后 `su` 直接不可用，
  LSPosed 也随之全部离线。要重启 zygote 请用 `su -c "setprop ctl.restart zygote"`（不重启内核）；
  **不要**为了验证功能随手 `adb reboot`。
- 设备无 `sqlite3`：要看 LSPosed 配置库就把 `/data/adb/lspd/config/modules_config.db` 拉出来在 PC 上读。
- 锁屏 PIN `800000`：`input text` 无效，必须点九宫格坐标（首个数字 `720,2256`，其余 `720,2616` 连点）。
- 「USB 用于」弹窗的取消按钮在 `(720, 2760)`。
- 软重启的两次点击必须写在**一条** `adb shell` 命令里（`input tap 720 1830; sleep 1; input tap 720 1830`），
  中间夹一次 `uiautomator dump` 就会超时，确认窗口过期退回未布防状态。
- **桌面上飘着一个「带秒的大时钟」不是本模块**（2026-12-04 23:0x 排查结论）：`dumpsys window` 里没有对应窗口、
  `uiautomator dump` 也读不到它，锁屏时同一位置是无秒的 `23:02` —— 判定为 SystemUI 的锁屏/息屏大时钟在解锁后
  残留在应用之上，秒数来自已装的「时间显秒」（`io.github.kelebao.colorosclockseconds`）。
  重锁再解锁、按电源键灭屏再亮屏都不一定清掉；要清就杀 SystemUI 或重启 zygote。
  排查时**不要**顺手用 `appops set <pkg> SYSTEM_ALERT_WINDOW ignore` 去试（试过 `com.coloros.alarmclock`、
  `com.mobiletools.systemhelper`，都不影响它，已复原为 `allow`）。
