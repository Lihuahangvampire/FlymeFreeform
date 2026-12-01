# P3-C2 屏蔽悬浮通知（通知域）

ColorOS 17 上「通知从顶部弹出来」这件事只有一道闸门可关：SystemUI 的悬浮裁决。
这一版把闸门换成总是 `shouldInterrupt=false`，播音、震动、通知栏条目全部照旧，
只少那一块盖住屏幕的横幅。

## 1. ColorOS 17 的裁决点

Android 17（本机 `PKJ110_17.0.1.201`，SDK 37）已经把 AOSP 13 时代的
`NotificationInterruptStateProviderImpl#shouldHeadsUp` 整条链路拆掉，改成：

```
com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProviderImpl
  makeAndLogHeadsUpDecision(NotificationEntry): Decision     // 会记账的路径
  makeUnloggedHeadsUpDecision(NotificationEntry): Decision   // 只算不记账（协同判断/缓存）
  DecisionImpl(boolean shouldInterrupt, String logReason)     // Decision 的唯一实现
```

两个入口都要挂。只挂 `makeAndLogHeadsUpDecision` 时，走「只算不记」的分支会漏过去，
表现就是"有时静音、有时又弹"。`Decision` 本身只有两个不可变属性，所以不需要改字段，
直接反射构造一个 `DecisionImpl(false, "flymefreeform_silenced")` 顶替返回值即可。

反解方法（可复用）：`pm path com.android.systemui` → 拉 `SystemUI.apk` →
`ZipFile` 解 `classes*.dex` → `D:\AndroidSdk\build-tools\37.0.0\dexdump.exe -a` →
在 `dump\classes*.txt` 里按 `Class descriptor` 查签名。

## 2. 实现

`hook/notify/HeadsUpSilenceHook.kt`：

1. 两个入口各自 `chain.proceed()` 拿到系统原判，再决定是否替换（PROTECTIVE 兜底）。
2. 开关走三级门禁：模块总闸 → 通知大类总闸 → `headsUpSilenced`，派生字段
   `headsUpSilencedActive`，和其它功能同一套语义（大类关闸 = 撤钩）。
3. `Notification.CATEGORY_CALL` 豁免：全部静音之后来电只剩铃声和全屏来电界面，
   戴着耳机或开了免打扰时用户很容易漏接，这条豁免是刻意留的。
4. 配置链路照旧四处齐改：`ModulePreferences`（键 + 默认值）→
   `ModuleSettingsSnapshot`（字段 + 派生 + `writeTo` + `readFrom`）→
   `FrameworkConnectionRepository.setHeadsUpSilenced` → UI 回调透传。

UI：通知页 `StatusTickerCard` 之后新增 `HeadsUpSilenceCard`，一个开关，说明里写明
"照常进通知栏、照常响铃震动、来电横幅保留"。

## 3. 怎么验证的（以及为什么不能用 `cmd notification post`）

第一版验证走过两条死路，记下来省下一次：

- `adb shell cmd notification post` 用的是 `com.android.shell` 的 `shell_cmd` 通道，
  重要级别固定 3（DEFAULT），这种通知本来就不会弹横幅，测出来是假阳性。
- 换成自建 `IMPORTANCE_HIGH` 通道后，记录里仍然是 `mImportance=DEFAULT`、
  `mImportanceExplanation=app` —— ColorOS 有"应用级通知重要程度"，默认档会把
  通道的高级别压回去。真机上要先把该应用的「横幅」勾上、铃声/振动打开才可能弹。
  （本次测试期间临时改过这些系统开关，测完已全部恢复原状。）

本机常态下探针的裁决一直是 `origfalse`，也就是说"没弹"并不能证明我们拦住了。
所以加了一个只在 Debug 版可用的自测口：

```
adb shell su -c "setprop debug.flymefreeform.headsup force"     # 强制把裁决改成"要弹"
adb shell su -c "setprop ctl.restart zygote"
```

没有这行属性时行为完全不变；Release 版整段不生效（靠 `FLAG_DEBUGGABLE` 判定，
`BuildConfig` 在本模块没有生成）。

对着同一条通知做 A/B：

| 条件 | 结果 | 日志 |
| --- | --- | --- |
| 开关关 + 强制 | 横幅出现（`p3.6-headsup-forced-banner.png`） | `HEADS_UP_FORCED_PROBE` |
| 开关开 + 强制 | 横幅不出现（`p3.6-headsup-silenced.png`） | `HEADS_UP_SILENCED_n1..3_origfalse` |

第二行同时说明两件事：这条裁决确实是横幅的闸门（第一行），我们的顶替也确实生效
（第二行横幅消失、日志出现 SILENCED）。测完把属性设成 `none` 并重启 zygote，
开关默认回到关闭。

## 4. 诊断日志

- `HEADS_UP_SILENCE_INSTALLED_n<数量>`：安装数量应为 2（两个入口都挂上）。
- `HEADS_UP_DECISION_n<序号>_<方法>_orig<系统原判>_active<总闸>_<包名>`：
  前 6 条 + 每 50 条一次；本模块包名的通知永远打，便于逐条对照。
- `HEADS_UP_SILENCED_n<序号>_<方法>_orig<系统原判>_<包名>`：真的把"要弹"改成"不弹"。
- `HEADS_UP_PROVIDER_MISSING`：这个 ROM 上没有该裁决类（换机型时先看这行）。

## 5. 本轮没做

- 「只屏蔽指定应用」：需要通用 `AppPickerScreen`，和「场景排除 / 禁用浮窗名单」
  一起做（P2 余项里也有把 `PinnedAppsScreen` 抽通用选择器）。
- 横幅的替代展示（顶部小条 / 通知收纳箱）属于后面通知域的批次，本版只留开关。
