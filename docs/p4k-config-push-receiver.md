# p4k：配置推送补上接收端（改完设置立刻生效）

## 现象

设置页把「屏蔽悬浮通知」从开改回关，横幅照旧被压；重启之后才恢复。类似反馈此前也出现过
（气泡停留时长、侧滑触发距离改完没反应）。

## 根因

配置是 `RemotePreferences` + 进程内快照：

- App 侧 `FrameworkConnectionRepository#updateSettings` 落盘后调 `pushConfigToHooks()`，
  只做 `sendBroadcast(ACTION_CONFIG_CHANGED, EXTRA_CONFIG = encode(snapshot))`，打 `CONFIG_PUSH_SENT`。
- 但全仓库**没有任何 `registerReceiver`**（`EXTRA_CONFIG` 只有常量定义与发送两处）。
- Hook 进程读 `RemotePreferences` 是 `start()` 时的进程内缓存，`OnSharedPreferenceChangeListener`
  不跨进程回调（`ProcessConfiguration#refreshNow` 注释已写明），所以 `applyExternal()` 从未被调用。

结论：广播一直在发，没人接；所有「改完要重启」都是同一处洞。

## 改法

新增 `hook/ConfigPushReceiver.kt`：

- `install(context, configuration, log): Boolean` —— 注册 `ACTION_CONFIG_CHANGED` 的
  `RECEIVER_EXPORTED` 接收器，`onReceive` 里 `ConfigSnapshotCodec.decode` →
  `configuration.applyExternal(next)`，按结果打
  `CONFIG_PUSH_APPLIED` / `CONFIG_PUSH_UNCHANGED` / `CONFIG_PUSH_PAYLOAD_REJECTED`。
- 注册成功才置 `installed = true`，返回布尔值，让调用方可以重试。
- `systemProcessContext()` —— 反射 `ActivityThread.currentActivityThread().getSystemContext()`，
  给 system_server 侧取 Context。

两处接线：

- `SystemUiHookInstaller#install`：`bound.compareAndSet` 块首行注册（SystemUI 早就有 Context）。
- `SystemServerHookInstaller#install`：`installConfigPushReceiver(attempt)` 退避重试
  （`MAX_CONTEXT_ATTEMPTS = 30`、`CONTEXT_RETRY_DELAY_MS = 1_000L`）。system_server 极早期
  `ContextImpl.registerReceiver` 会走 `IActivityManager` 空引用（真机首版即
  `NullPointerException ... registerReceiverWithFeature`），所以失败也要继续试，
  用尽打 `CONFIG_PUSH_CONTEXT_MISSING`。

## 验收（真机 PKJ110 / ColorOS 17）

- 冷启动日志：`(com.android.systemui) CONFIG_PUSH_RECEIVER_INSTALLED`、`(system) CONFIG_PUSH_RECEIVER_INSTALLED`。
- 设置页改任一项，两个进程各打一行 `MODULE_STATE_RELOADED_EXTERNAL` + `CONFIG_PUSH_APPLIED`，
  不重启即生效。
- 具体到「屏蔽悬浮通知」：改回关后，`HeadsUpSilenceHook` 下一次裁决读到的就是新快照。
