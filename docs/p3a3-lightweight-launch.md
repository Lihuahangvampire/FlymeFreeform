# P3-A3 轻量打开（通知 / 控制中心 / 应用间跳转）

## 目标

用户点通知、点控制中心磁贴、或从别的应用跳到目标应用时，目标直接开成 ColorOS 小窗，
而不是先全屏再手动缩。三个入口各一个开关，都在「小窗」页里，大类总闸关闭时整块不摆出来（0.3.0 起）。

## 第一版为什么不行（踩过的两个坑）

### 坑一：只往 ActivityOptions 里塞小窗参数

`extra_window_mode=100` / `android.activity.windowingMode=100` /
`android:activity.mZoomLaunchFlags=5` / `androidx.activity.LaunchScenario=1` 这套键，
在 ColorOS 17 上只把 task 的 windowingMode 改成 100，**不走 ROM 的 zoom 初始化**
（`OplusZoomStateManager.enterZoom` / `initZoomTaskState` 要求已有 top 活动）。
表现就是：全屏，或者「按柔性窗口算出来的大半屏」，尺寸不对。

sh/decompile 侧的 `oupao-window`（4.5.3x，4040 之后）也把这条路整段删了，
改成直接调 ROM 的启动通道。

### 坑二：system_server 侧认不出「这是通知点击」

Android 17 上通知点进来时，`ActivityStarter` 里能读到的只有：

```
ZOOM_LAUNCH_ENTRY_cp=android_pi=false_uid=0_ac=android.intent.action.MAIN_tg=<目标>
```

也就是 `callingPackage` 被改写成 `android`、`originatingPendingIntent` 为空、
`caller` 与 `DEFAULT_INTENT_CREATOR_UID` 也都没有（实测 `_cl=null_cu=-1`）。
最早那版还会打印一次 request 字段名，确认过这几个字段确实都在、值就是空的。

## 现在的做法：两条腿

### 1. 启动交给 ROM 自己的小窗通道（`ZoomWindowStarter`）

```kotlin
OplusZoomWindowManagerService#startZoomWindow(intent, bundle, userId, callPkg, grants)
```

内部会新开一个 `ActivityStarter`，并把**原启动的 URI 授权**（intentGrants）一起带过去 ——
所以既是一次到位的小窗，`content://` 也不会读不到。

参数照抄 ROM 自己的 `FlexibleWindowManagerService.startZoomFromFlexibleWindow()`：

| 键 | 值 | 含义 |
| --- | --- | --- |
| `extra_window_mode` | 100 | ColorOS 私有：这是小窗 |
| `androidx.activity.LaunchScenario` | 0 | 不是「柔性任务」的柔性启动 |
| `androidx.activity.LaunchEmbedded` | false | 不嵌入父窗口 |
| `androidx.activity.HasCaption` | false | 不要 ROM 那套大号标题栏 |

提交成功后**必须掐掉原启动**（`result = 0` + 直接返回），否则会出现小窗与全屏两份。
窗口服务内部还会再走一次 `ActivityStarter`，那次带 `flymefreeform_zoom_started` 标记，
钩子里见到标记原样放行，避免递归。

拿不到窗口服务（其它 ROM / 老版本）时退回「只改 options」，效果至少不比不做好。

### 2. 通知点击靠 SystemUI 打时间戳（`SystemUiNotificationZoomHook`）

system_server 分不出通知点击，但 SystemUI 分得出 —— 它手里有 `NotificationEntry`。
所以在**派发之前**的几个方法上挂钩子，把 `SystemClock.elapsedRealtime()` 写进
`Settings.Global.flymefreeform_notice_click`，system_server 侧在
`callingPackage == "android"` 的启动上读一次并立刻清空（一次性握手）。

挂的五个派发点（都在把通知交给 PendingIntent 之前）：

- `sendAndReturnResult(NotificationEntry, PendingIntent, Intent, Bundle)`
- `startNotificationIntent(Intent, Iterator, boolean, String, boolean)`
- `notificationStartWithTransitionAnim(ActivityOptions, Bundle)`
- `handleUbiquitousClickAfterPanelCollapsed(...)`
- `onNotiifcationClickEvent(...)`（方法名原文就是这个拼写）

只挂一个不够：第一次点击走 `sendAndReturnResult`，应用已在后台时改走转场那条。

**为什么不用 ActivityOptions 传标记**：实测写进去的键到 `ActivityStarter` 已经不见了
（日志里 `_mk=null`），SystemUI 组装完还会重打包。跨进程只剩系统设置这条两侧都能读写的通道。

**为什么 TTL 是 5 秒**：冷启动点通知时，从写时间戳到 `ActivityStarter` 真正收到启动实测隔
2.7 秒（面板收起 + 转场 + 目标进程冷启），2 秒会直接过期，同一次点击就退化成全屏。
5 秒余量配合「只在 `callingPackage == android` 时消费」，误判面可控。

## 真机验证

- `NOTIF_ZOOM_HOOKED_OplusStatusBarNotificationActivityStarterExImpl`：五个派发点挂上
- `ZOOM_LAUNCH_INSTALLED_n2`：`ActivityStarter.execute` / `executeRequest` 两条都挂上
- 点「LSPosed 已加载」通知（`org.lsposed.manager`，冷启动）：
  - SystemUI 侧 `NOTIF_ZOOM_FIRST_pkg=null`
  - system_server 侧 `ZOOM_LAUNCH_TAKEOVER_notification_tgorg.lsposed.manager_uid0`
  - 视觉结果见 `docs/evidence/p3.3-notice-zoom.png`：LSPosed 以悬浮小窗停在桌面上，
    圆角、遮罩、顶部三点柄都在，尺寸是 ROM 自己的小窗尺寸（不是柔性窗口的大半屏）
- 锁屏状态点击：`ZOOM_LAUNCH_SKIP_KEYGUARD`，保持全屏（否则小窗会浮在锁屏之上）

### ColorOS 16（Android 16 / PHK110）补测（2026-12-20）

在真机逐项验证时发现两条 ColorOS 17 写法在 16 上失效，已补齐：

1. **通知点击**：ColorOS 16 由 SystemUI 直接发出通知应用的 `contentIntent`（PendingIntent），
   `ActivityStarter` 里 `callingPackage` 是通知所属应用（不是 `android`），
   `originatingPendingIntent` 的创建方也是目标应用。现在除 `android` 握手外，
   还按「PendingIntent 创建方 == 目标应用」识别，并允许 `callingPackage == target` 消费时间戳握手。
2. **控制中心磁贴**：ColorOS 16 磁贴由 SystemUI 直接发起、不带 PendingIntent，
   action 也不含 `quicksettings`（计算器是 `oplus.intent.action.CALCULATOR`）。
   现在补了 `fromSystemUi` 判定（包名 / uid 双保险），SystemUI 发起的非 PendingIntent 启动按磁贴处理。

真机结果（三个开关均开启，`FlymeFreeform-0.3.3-Debug.apk`）：

| 场景 | 操作 | 日志 | 结果 |
| --- | --- | --- | --- |
| 通知点击 | 点 MacroDroid 常驻通知 | `ZOOM_LAUNCH_TAKEOVER_notification_tgcom.arlosoft.macrodroid_uid10456` | 小窗（`_tmp_view/final_notif_macro.png`） |
| 控制中心磁贴 | 控制中心第二页点「计算器」 | `ZOOM_LAUNCH_TAKEOVER_control_center_tgcom.coloros.calculator_uid0` | 小窗，面板正常收起（`_tmp_view/final_qs.png`） |
| 应用间跳转 | Via 页面点击 `bilibili://home` | `ZOOM_LAUNCH_TAKEOVER_link_jump_tgtv.danmaku.bili_uid0` | 小窗（`_tmp_view/final_inter.png`） |

开关关闭回落验证（逐项关闭对应开关，其余保持原状）：

| 关闭的开关 | 操作 | 结果 |
| --- | --- | --- |
| 点通知开小窗 | 点 MacroDroid「模式: 工作」通知 | MacroDroid 全屏（`_tmp_view/off_notice.png`） |
| 控制中心磁贴开小窗 | 控制中心第二页点「计算器」 | 计算器全屏（`_tmp_view/off_cc.png`） |
| 应用间跳转开小窗 | Via 页面点击 `bilibili://home` | 先弹 ColorOS「Via 想要打开哔哩哔哩」确认框（`_tmp_view/off_inter.png`），仅本次允许后哔哩哔哩全屏（`_tmp_view/off_inter_2.png`） |

验证完成后三个开关已恢复为开启状态。

（截图位于本地 `_tmp_view/`，未入库。）

## 已知边界

- 应用已在后台且走「无缝转场」那条时，时间戳仍然只由 SystemUI 打，转场耗时更长，
  超过 5 秒就会退回全屏 —— 退化成全屏是可接受的下限，不会出现「点了没反应」。
- 场景排除 / 禁用浮窗名单（Free 有）本轮没做，等三个开关在真机跑一段再补。
- SystemUI 侧 `SystemUiNotificationZoomHook` 在 ColorOS 16 上实际命中的派发点参数是
  `(String, Boolean, String)`，拿不到 `NotificationEntry` 包名（日志 `NOTIF_ZOOM_FIRST_pkg=null_args=String,Boolean,String`）；
  通知过滤改由 system_server 侧的目标包黑名单兜底。
- 桌面插件（`appWidgetId`）与锁屏相机（`STILL_IMAGE_CAMERA`）保持全屏，避免被跨版本泛化判定误伤。
