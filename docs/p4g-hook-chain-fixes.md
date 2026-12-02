# p4.7 钩子链路修复（真机排查记录）

这一版不改功能，只修「钩子根本没挂上 / 挂上了每帧抛异常」的三处问题。三处都是上真机才暴露的，
单测与构建都发现不了。

## 1. system_server 根本没被注入

**现象**：`adb logcat` 里 SystemUI、launcher、侧边栏三个进程都有本模块日志，
唯独 `(system)` 一条没有；`adb logcat -b all | grep FlymeFreeform` 全空。

**排查**：LSPosed 自己的日志（`/data/adb/lspd/log/verbose_*.log`）里有

```
Failure to parse package archive /data/app/~~HM7mBAwspE0vciIjfC87Iw==/io.github.mangi.flymefreeform-.../base.apk
java.io.IOException: Failed to load asset path ...
```

这条路径是**上一次安装**的目录，`adb install -r` 之后 APK 已经换到新的 `~~xxxx==` 目录里。
modules 表里存的是 `apk_path`，lspd 用旧路径解析失败就直接跳过该模块，于是 system_server
启动时拿不到本模块（SystemUI / launcher 起得晚，此时 lspd 已经刷新过路径，所以它们正常）。

**结论 / 操作**：

- 覆盖安装后**必须**让 lspd 重新扫一遍，再重启 zygote 才会带着新路径注入 system_server；
- 重启 zygote 用 `su -c "setprop ctl.restart zygote"`，**不要 `adb reboot`**——
  本机是临时 root，重启即掉；
- 刷新后 `(system)` 侧立刻能看到 `MODULE_STATE_ENABLED`、`ZOOM_CASCADE_INSTALLED`、
  `SYSTEM_GESTURE_MONITOR_REGISTERED` 等安装码，扇形/角区手势随之恢复。

> 顺带解释了此前「角区手势没反应」：ColorOS 17 的角区链路走 system_server 的
> gesture monitor，SystemUI 的 SPY 兜底是刻意关掉的（`ENABLE_SPY_FALLBACK=false`），
> 所以 system_server 一旦没注入，手势就整条链断掉。

## 2. 数量上限 getter 每帧抛 NPE

**现象**：`Exception in hooker ... NullPointerException: boolean Boolean.booleanValue() on null`，
调用栈固定落在 `FlexibleWindowLimitHook` 的 getter 钩子里，每次焦点变化都刷一条。

**原因**：重入保护用的是 `ThreadLocal<Boolean>()`，Kotlin 侧 `get()` 是平台类型，
未 `set` 过的线程第一次取到 `null`，`if (insideLimitGetter.get())` 直接 NPE。
钩子是 PROTECTIVE 模式，异常被吞掉后返回默认值，上限覆盖等于没生效。

**修法**：`ThreadLocal.withInitial { false }`，并把判定写成 `get() == true`。

## 3. launcher 触摸服务类名在 17 上变了

**现象**：`LAUNCHER_CORNER_INPUT_TARGET_UNAVAILABLE` +
`ClassNotFoundException: com.android.quickstep.OplusBaseTouchInteractionService`。

**核查**：拉 `/system_ext/priv-app/OplusLauncher/OplusLauncher.apk` 扫 dex 字符串，
17.0.1 里没有 `Lcom/android/quickstep/OplusBaseTouchInteractionService;` 这个类型，
触摸服务回到 `com.android.quickstep.TouchInteractionService`（`onInputEventInternal`
也不再存在，但「单参 InputEvent 的实例方法」这条兜底定位仍然有效）。

**修法**：类名改成候选列表，按顺序取第一个能加载的：

```
com.android.quickstep.OplusBaseTouchInteractionService   // ColorOS 16
com.android.quickstep.TouchInteractionService            // ColorOS 17
```

修复后 launcher 侧打印 `LAUNCHER_CORNER_INPUT_HOOK_INSTALLED`。

## 验收状态

| 项 | 证据 |
| --- | --- |
| system_server 注入 | `(system)` 侧出现 `ZOOM_CASCADE_INSTALLED` / `ZOOM_LIMIT_INSTALLED_v2_allow=true_limit=true_sdk=37` / `SYSTEM_GESTURE_MONITOR_REGISTERED` |
| 上限 getter | 修复后 `Exception in hooker` 计数归零，出现 `ZOOM_LIMIT_FIRST_2_TO_2` |
| launcher 钩子 | `LAUNCHER_CORNER_INPUT_HOOK_INSTALLED` |
| 角区扇形 | 桌面左下角斜推呼出扇形并松手开窗（截图留档） |
