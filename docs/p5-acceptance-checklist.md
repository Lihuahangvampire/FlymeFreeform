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

### 1. SystemUI 侧钩子是否装上（最先验，它决定通知域全部功能）

```
su -c "ps -A | grep com.android.systemui"        # 拿 pid
adb logcat -d -s FlymeFreeform | findstr SYSTEMUI
```

- 期望：`SYSTEMUI_CORNER_SPY_HOOK_INSTALLED`、`STATUS_TICKER_INSTALLED_n<数字>`、
  `HEADS_UP_SILENCE_INSTALLED_n<数字>`、`NOTIF_BOX_INSTALLED`
- 若只有 system_server 的日志、SystemUI 一条没有：先确认上面「前置」两条进程在；
  仍在的话说明 adb 覆盖安装后 lspd 没重扫模块列表 → 完整重启一次再看。

### 2. 通知收纳箱（p4.4）

1. 通知页 → 屏蔽悬浮通知（全部或指定应用）→ 选一个会弹横幅的应用（如微信/短信）；
2. 让那个应用发一条通知（另一台手机发短信最省事）；
3. 通知页 → 通知收纳箱。

- 期望：横幅不弹；收纳箱里出现一条，时间/应用/标题/正文齐；点「清空」后列表空且不再回来；
- 日志：`NOTIF_BOX_RECORDED_n<条数>`（首次）、`NOTIF_BOX_INSTALLED`；
- 边界：收纳箱上限 20 条、只留 3 天、同包同标题去重（最新在前）。

### 3. 小窗叠放自动错开（p4.5）

1. 小窗页 → 同时最多小窗数 = 4；
2. 连开 4 个不同应用的小窗（角区或面板都行）。

- 期望：相邻两个小窗顶边至少错开 `可见高度 × 12%`（本机约 240px 上限，通常 200px 左右），不是四条顶边齐平；
- 日志：`ZOOM_CASCADE_INSTALLED`、`ZOOM_CASCADE_applied_n<n>_<top>`（同一种结果只报一次）；
- 反向验证：上限改回「跟随系统」→ 再开 4 个 → 回到「叠在一处」的原厂样子。

### 4. 平行小窗（p4.6，默认关）

1. 小窗页 → 打开「平行小窗」；
2. 微信（或 QQ）全屏停在朋友圈 / 聊天详情页；
3. 角区呼出扇形 → 选同一个应用。

- 期望：小窗里是**主界面**（聊天列表），全屏那页仍在，小窗浮在它上面；
- 日志：`PARALLEL_ZOOM_STARTED <组件> keep_task=<id>`；
- 反向验证：关掉开关 → 同一操作变成「朋友圈被原地缩成小窗」；
- 已知限制：二级页按返回仍可能直接回桌面（本项刻意没做返回兜底，见 `docs/p4f-parallel-zoom.md`）；
- 失败码：`PARALLEL_ZOOM_NOT_STARTED`、`PARALLEL_LAUNCH_SECURITY_REJECTED`、`PARALLEL_LAUNCH_START_FAILED`。

### 5. 聚合支付面板（p4.1）

1. 「更多」面板顶栏 → 支付入口 → 2×2 二级页 → 点一格。

- 期望：微信付款码 / 扫一扫、支付宝付款码 / 扫一扫各自在小窗里打开；
- 日志：`PAY_LAUNCH_STARTED <action> freeform=true`；找不到目标时 `PAY_LAUNCH_TARGET_UNAVAILABLE`。

## 三、环境踩坑记录（别再走回头路）

- **reboot 会让本机的 root 掉线**：KernelSU 不是持久安装，`adb reboot` 之后 `su` 直接不可用，
  LSPosed 也随之全部离线。要重启 zygote 请用 `su -c "setprop ctl.restart zygote"`（不重启内核）；
  **不要**为了验证功能随手 `adb reboot`。
- 设备无 `sqlite3`：要看 LSPosed 配置库就把 `/data/adb/lspd/config/modules_config.db` 拉出来在 PC 上读。
- 锁屏 PIN `800000`：`input text` 无效，必须点九宫格坐标（首个数字 `720,2256`，其余 `720,2616` 连点）。
- 「USB 用于」弹窗的取消按钮在 `(720, 2760)`。
- 软重启的两次点击必须写在**一条** `adb shell` 命令里（`input tap 720 1830; sleep 1; input tap 720 1830`），
  中间夹一次 `uiautomator dump` 就会超时，确认窗口过期退回未布防状态。
