# P3-D1 长按迷你窗静音（小窗域）

按住一个**迷你**小窗约半秒，把这个应用的声音关掉，再长按一次恢复。
这一批只做静音本身，不含「自动贴边 / 挂机不暂停」（那两个需要应用名单选择器，另批）。

## 1. 行为边界

- 只认迷你窗。长按**普通**小窗是系统自己的「缩成迷你窗」手势，如果同一段长按顺手静音，
  用户每次想把窗口缩小都会把应用弄成静音——所以形态必须在按下那一刻就锁定。
- 迷你窗、由它点开成的普通小窗、由它收成的贴边浮标，继续静音：静音跟着**窗口**走。
- 窗口真的没了（退到后台、划掉任务、被杀）→ 自动恢复，不需要用户记得再长按一次。
- 开关默认关。它改的是整应用的播放增益，属于「用户不主动开就不该发生」的那一类。
- 受小窗大类总闸约束；关掉开关 / 关掉小窗大类 / 停用模块时，把还静着的应用全部放回去。

## 2. 实现要点

判定（`hook/zoom/MiniWindowMute.kt`）：

1. `FlexibleTaskController#getTopZoomTask()` 拿当前浮动窗口；
2. 触摸点必须落在 `getFlexibleTaskVisibleBounds(task)` 里——迷你窗是缩放后的窗口，
   task 的 bounds 仍是整块显示区域，按它判会让「在迷你窗外面长按」也算命中；
3. 形态按三级判据：`isTaskInFlexibleState(task, MINI=2)` → `Task.mFlexibleTaskZoomState == 2`
   →（两条判据都读不到时）按可见宽高均小于屏幕 55% 兜底；
4. 持续超过系统长按阈值、位移不超过 40px。

执行：`AudioService.mPlaybackMonitor.mPamExt.setVolumeForUid(volume, uid, packageName, true)`，
依次在 `mPamExt` 与 monitor 上找同名 4 参方法。静音写 0f，恢复写 1f，按 uid 生效，
只影响这一个应用，不动系统音量、不动铃声。

回收（`hook/zoom/WindowMuteHookInstaller.kt` + `WindowMuteEvents`）：

- `Task#removeImmediately`（0 参 / 1 参）与 `Task#removeIfPossible`：任务移除，立即恢复；
- `FlexibleTaskController#exitFlexibleTaskWindowInnerLocked(strategy)`：所有浮动退场都走这里。
  退场当时分不出「关掉」还是「收成浮标」，所以只投「退场了」，900ms 后问系统
  `FloatHandleController.getInstance().isInFloatingList(taskId)`：还在浮标列表就继续静音，
  不在就恢复。**不能靠策略类名判方向**：ColorOS 17 收贴边时交来的类不是浮动策略类。

触点来源复用了角区手势那条指针流（`ColorOsFreeformCoordinator#handlePointerEvent` 最前面），
所以菜单大类关闸时监听器必须留着——为此把 `registerPointerListener()` 的条件改成
「呼出菜单可用 **或** 长按静音可用」，角区链路自己在后面按 `categoryRadialEnabled` 再判一次。

## 4. 第二轮反馈：按在迷你窗上，但我们只看了「最上层那一个」（p3.9）

第二轮日志只有一条 `MINI_LONG_PRESS_NOT_MINI_apifalse_zoom1_vb1164x2069_tb1440x2560_task88_com.ss.android.yumme.video`，
按下点 (1069,1150)。也就是说：`getTopZoomTask()` 给的是那个**大窗口**（1164×2069，普通小窗态），
迷你窗根本没被检查到——两轮日志里同一个应用还同时出现过 task87 / task88，说明缩成迷你窗之后
浮动任务不止一个，最上层那个不一定是视觉上那个小的。

修法：不再只问 `getTopZoomTask()`，改为把所有浮动任务都过一遍（已知方法名 + 扫控制器上装着
`Task` 的集合字段，字段名只扫一次记住），取「可见矩形包含按下点」的那个再判形态。
另外补了坐标日志：命中打 `MINI_LONG_PRESS_ARMED_x.._y.._vb<l,t,r,b>`，一个都没命中打
`MINI_TOUCH_MISS_x.._y..|t<id>_vb.._api.._z.._HIT|miss`，把每个候选任务的矩形都列出来，
对一次坐标就能定位差在哪。

## 5. 首轮修正回顾（p3.8）

用户实测：抖音精选开视频 → 右滑变迷你窗 → 长按，声音照旧。日志给出现场：

```
03:18:19.712 MONITOR_DOWN
03:18:19.713 MINI_LONG_PRESS_ARMED_apitrue_zoom2_vb348x619_tb1440x2560
03:18:19.806 MONITOR_UP          ← 按住只有 94ms
```

定位到两个真问题：

1. **抢不过系统的长按**。迷你窗自己也吃长按（弹菜单），按系统长按阈值（约 400ms）等，
   手势已经被它收走，我们只能收到 94ms 就结束的一段。改为 **280ms** 判定，
   并在 `ACTION_UP / ACTION_CANCEL` 时按实际按住时长兜底补判（系统先收手势也认）。
2. **按 uid 静音这条路径拿不到对象**。`AudioService` 本来就跑在 system_server 里，
   `ServiceManager.getService("audio")` 在本进程内返回的是它自己那个 Binder 对象而不是代理，
   这才是主路径；上一版只找静态实例字段（本 ROM 没有这个字段）所以直接 `NO_SERVICE`。
   现在按「静态字段 → ServiceManager」两级取，并在开机时就把整条链走一遍打一行
   `MINI_MUTE_AUDIO_PROBE_ok_..._sig(...)`。

## 5.1 第三轮：链路的每一层都已按行验证（p3.10）

用户第三轮日志：

```
MINI_LONG_PRESS_ARMED_x1206_y490_apitrue_zoom2_vb1012,192,1360,811   ← 迷你窗命中（遍历候选生效）
MINI_LONG_PRESS_FIRED_after291                                      ← 280ms 判定生效
MINI_MUTE_AUDIO_NO_SERVICE                                          ← 只剩音频对象这一层
```

改完之后开机日志（无需长按即可看到）：

```
MINI_MUTE_AUDIO_SRC_AudioService
MINI_MUTE_AUDIO_PROBE_ok_monitorPlaybackActivityMonitor_extPlaybackActivityMonitorExtImpl_method1_sig(float,int,String,boolean)
```

`setVolumeForUid` 实际签名是 `(float volume, int uid, String packageName, boolean)`，
和我们传的完全一致；调用处改成按参数类型拼实参（各版本 float/int 先后顺序不同），
并打 `MINI_MUTE_AUDIO_CALL_on<类名>_ok<0/1>`。

## 5.2 静音这一层已被单独证明有效（p3.11）

不再靠「用户听一下」来试：Debug 构建里加了一条自检通道，一条 adb 命令就能只测音频这一层。

```
settings put global flymefreeform_debug_vol 0.0
settings put global flymefreeform_debug_uid 10388     # 抖音精选
```

system_server 侧轮询这个一次性指令（1.5 s），执行完自动把 uid 清零，日志给结果：

```
MINI_MUTE_DEBUG_call_uid10388_vol0.0_pkgcom.ss.android.yumme.video
MINI_MUTE_AUDIO_CALL_onPlaybackActivityMonitorExtImpl_ok1
```

同时看系统自己的应用音量表（`dumpsys audio` → `appVolume Map`）与混音器的实时增益
（`dumpsys media.audio_flinger` 里这个 uid 的 track 行），一条**正在播放**的视频做 A/B：

```
0.76  → G -40   L/R -5.4 dB
0.00  → G -inf  L/R -inf      ← 真·静音，而且是热生效，不用重启播放
0.76  → G -37   L/R -2.4 dB   ← 原样恢复
```

结论：`setVolumeForUid` 不是一个只记状态的摆设接口，它立刻改到混音器上；恢复同样即时。
所以「长按没反应」不可能再是音频层的问题，只剩下**窗口识别**这一处。

## 5.3 窗口识别改从整棵任务树里找（p3.11）

第四轮日志失手在识别上，而不是音频：

```
MINI_TOUCH_MISS_x1433_y2479|t92_vb138,366,1302,2435_apifalse_z1_miss
```

候选里只有 `t92` 一个「大窗口」，按下点在它可见矩形外面；迷你窗**根本不在候选里**。
原因：候选只来自 `OplusZoomWindowManagerService` 上的集合与 `getTopZoomTask()`，
而缩成迷你窗之后那个窗口未必还挂在「小窗」集合上。

改法：从 `ActivityTaskManagerService.mRootWindowContainer` 往下走几层，把元素是 `Task`
的 List/Map 全收下（只扫一次缓存），每次按下把「小窗集合 + 整棵任务树」并起来判命中；
顺带两点修正：

- 命中但判定「不是迷你窗」时不再立刻收手，继续在候选里找真正的迷你窗；
- 全屏窗口（可见矩形≈整屏）不进日志，避免噪声把有效行挤掉。

## 5.4 下一次按下就能定案（p3.12）

树里只要存在迷你窗，按任意位置都会记一行（每秒最多一次）：

```
MINI_SEEN|t93_vb1012,192,1360,811_HIT|t92_vb138,366,1302,2435_miss
```

这样即使这一次命中判定又失手，日志也能直接给出「迷你窗是哪个任务、可见矩形在哪」，
不用再让用户凭感觉复述。

## 6. 真机验证（PKJ110 / ColorOS 17）

已确认：

- 钩子安装：`WINDOW_MUTE_HOOKS_INSTALLED_rm3_exit1`（三个移除入口 + 退场入口全部挂上）。
- 触点送达 + 形态判定 + 包名/任务号解析：
  `MINI_LONG_PRESS_NOT_MINI_apifalse_zoom1_vb1164x2069_tb1440x2560_task85_com.google.android.gm`
  ——普通小窗上长按被正确拒绝（`zoom1` = ORDINARY），`vb` 是可见矩形、`tb` 是 task 矩形，
  两者不等，说明可见矩形这一层确实生效；`apifalse` 说明 `isTaskInFlexibleState` 读得到。
- 迷你窗命中：`MINI_LONG_PRESS_ARMED_apitrue_zoom2_vb348x619_tb1440x2560`
  ——`apitrue` + `zoom2` 双判据一致，可见矩形 348×619，形态判定正确。

待确认（p3.8 之后需要一次人工实测）：真实按住 300ms 以上时，日志应依次出现
`MINI_LONG_PRESS_FIRED_after*` → `MINI_MUTE_AUDIO_SRC_*` → `MINI_LONG_PRESS_MUTE_<包名>`；
再长按出现 `UNMUTE`；把窗口划掉出现 `AUTO_UNMUTE`。

证据图：`docs/evidence/p3.7-mute-card.png`（设置卡，默认关）、
`docs/evidence/p3.7-mute-zoom-window.png`（测试用的普通小窗）。

## 4. 诊断日志

| 日志 | 含义 |
| --- | --- |
| `WINDOW_MUTE_HOOKS_INSTALLED_rm<n>_exit<0/1>` | 移除入口挂上几个、退场入口是否挂上 |
| `MINI_LONG_PRESS_ARMED_api.._zoom2_vb.._tb..` | 按下即锁定为迷你窗，等长按阈值 |
| `MINI_LONG_PRESS_NOT_MINI_..`（每个窗口一次） | 按在普通小窗上，按设计不响应 |
| `MINI_LONG_PRESS_MUTE_<包名>` / `UNMUTE_<包名>` | 静音 / 手动恢复成功 |
| `MINI_LONG_PRESS_AUTO_UNMUTE_<包名>` | 窗口关闭后自动恢复 |
| `MINI_LONG_PRESS_NO_TASK_ID_<包名>` | 拿不到任务号，放弃静音（宁可不动，也不留永久静音） |
| `MINI_LONG_PRESS_MUTE_UNAVAILABLE_<包名>` | 反射没找到 `setVolumeForUid` |

## 5. 踩坑

- 拿不到任务号时**不静音**：静音靠「窗口没了」的事件回收，没有任务号就没法回收，
  留一个永久静音比不生效糟糕得多。
- 退场事件必须延迟复核浮标列表，否则「收成贴边」会被当成「关掉」而提前恢复音量。
- 恢复失败要把台账留着，等关功能 / 停模块时的 `releaseAll()` 再试，不能一删了之。

## 6. 附：贴边浮标（侧边小条）这一条链路

第 5 轮反馈暴露了一个对象错位：从 p3.7 到 p3.12 改的都是**迷你窗**（还显示画面、约 1/4 屏），
而用户实际点的是**贴边浮标**（只露一条边的收起形态）。两者不在同一条触摸链路上——
浮标的触摸在 SystemUI 的 `com.oplus.zoom.ui.floathandle.FloatHandleTouchHandler`，
根本不会经过 system_server 侧那个窗口指针监听器。所以「怎么按都没反应」与操作无关。

现在两条链路并行保留，互不干扰：

| | 迷你窗 | 贴边浮标 |
| --- | --- | --- |
| 触摸入口 | `system_server` 窗口指针（`registerPointerEventListener` 同类） | SystemUI `FloatHandleTouchHandler#processTouchEvent` |
| 应用识别 | 遍历任务树，按可见矩形命中 | `mStatus.mFloatHandleInfo.{packageName,taskId}` |
| 传递方式 | 进程内直接调 `applyToggle` | `Settings.Global["flymefreeform_mute_request"]`（`包名\|任务号\|序号`） |
| 落账 | `MiniWindowMute.applyToggle` | 同左，ContentObserver 收单 |

拆成「SystemUI 只发请求、system_server 才动音频」的原因：音频服务在 system_server 进程内，
SystemUI 拿到的 `audio` 只是 BinderProxy，`setVolumeForUid` 在这种调用侧上不保证生效（p3.8 实测过）。

日志：

| 日志 | 含义 |
| --- | --- |
| `FLOAT_HANDLE_MUTE_INSTALLED` | SystemUI 侧钩子挂载成功 |
| `FLOAT_HANDLE_MUTE_DOWN_<包名>_t<任务号>` | 按下即解析出目标（每秒最多一行） |
| `FLOAT_HANDLE_MUTE_NO_TARGET` | 收到触摸但读不到目标（字段名变了，或这一下不是浮标） |
| `FLOAT_HANDLE_MUTE_REQ_<包名>_t<任务号>_ok<0/1>` | 已写请求，是否写成功 |
| `PILL_LONG_PRESS_REQ_<包名>_t<任务号>` / `PILL_LONG_PRESS_MUTE_<包名>` | system_server 收到请求并完成静音 |
| `PILL_LONG_PRESS_UNMUTE_<包名>` | 再次长按恢复 |

已用 `settings put global flymefreeform_mute_request '包名|任务号|序号'` 单独验证过后半段：
对正在播放的抖音精选写请求 → `dumpsys audio` 的 `appVolume Map` 该包变 0.0，再写一次恢复原值。

## 7. 贴边浮标真正该挂的位置（p3.17）

上一版挂在 SystemUI 的 `com.oplus.zoom.ui.floathandle.FloatHandleTouchHandler`，装机后连我自己用
`adb shell input` 长按都没有任何日志。查窗口表才定位到原因：

```
Window #11 Window{... u0 OplusOSZoomFloatHandleView#97}:
  mSession=Session{... 9896:1000}   ← 9896 就是 system_server
  ty=2314 fl=NOT_FOCUSABLE NOT_TOUCH_MODAL ...
```

也就是说这条小条是 **system_server 自己用 WindowManager 加的 View**，
SystemUI 里那套同名类在这个 ROM 上收不到触摸。真正的实现类在 `oplus-services.jar`：

| | 类 | 进程 |
| --- | --- | --- |
| 迷你窗/浮标窗口 | `com.android.server.wm.floathandle.FloatHandleView` | system_server |
| 触摸入口 | `FloatHandleView#processTouchEvent(MotionEvent)` | system_server |
| 目标信息 | `getFloatHandleInfoList()` → `FloatHandleInfo{packageName,taskId}` | system_server |

所以 p3.17 把钩子改挂在这里，并直接在本进程落账（`MiniWindowMute.toggleFromPill`），
不再经过 `Settings.Global` 中转。查这张表的过程也顺手留下了一条经验：
**判断一个窗口归谁，只看 `dumpsys window windows` 里的 `mSession`，不要看类名。**

### 为什么 adb 验不了这条

`input` 注入的事件被 system_server 自己的窗口拒收（同一个窗口，真手指有效，注入了没反应），
所以「拖动小条 / 长按小条」这两步只能由人在屏幕上做。这条链路的验证必须靠一次真实长按。

## 8. 不能吞抬手（p3.20）

p3.19 已经能真的静音，但出了个副作用：**长按后小条不回弹，停在你松手的位置，还要再点一下才收回去**。
原因很直接——原来在按住到阈值时就触发，并把随后的 `ACTION_UP` 吞掉（返回 true）。
原厂那条流里，抬手才是「结束拖动 → 回弹/收边动画」的开关，被吞掉就卡在拖动态。

现在改成**抬手时判定**，全程 `return false`，一个事件都不拦：

- 按下：解析目标、记下时间与坐标（不拦截）；
- 移动：超过 80px 视为拖动，放弃这次判定（原厂长按拖拽照常可用）；
- 抬起：按住 ≥ 450ms 才静音，然后原样把事件交回原厂。

阈值取 450ms 是因为本 ROM 自己的长按阈值就是 400ms
（`FloatHandleView.LONG_PRESS_TIME_OUT = 400`，从 dex 里直接读到的常量）。
比它稍晚一点判定，能保证抬手时原厂已经在长按态，不会被当成单击而把小窗展开。

## 9. 按住当场生效 + 震动反馈（p3.21）

p3.20 的手感还是反的：用户的原话是「只有在抬手后才知道是否关闭声音，
而一般应该是关闭声音后才会下意识抬手」。也就是**反馈必须发生在按住的过程中**，
抬手只是结束动作。

p3.21 把触发点挪回按住期间，同时不重演 p3.19 的卡死：

- 按下照旧解析目标、记时间与坐标，然后用 `HOLD_MS`（450ms）派一个定时任务，
  到点就 `fire()`：静音 + 一次 `HapticFeedbackConstants.LONG_PRESS` 震动；
- 定时任务**只做动作，不拦事件**，`processTouchEvent` 全程 `return false`；
- 抬手只做收尾：定时器没来得及跑的（按住不到 450ms 就松手、但时间够阈值的），补判一次；
  已经响应过的什么都不做。事件原样交回原厂，回弹/收边照常；
- 拖动超过 80px 立刻取消定时任务，原厂的长按拖拽换位置不受影响。

震动是这条链路唯一的「即时回执」：声音的开关本身有延迟（混音器生效 + 应用自己缓一拍），
不加触感的话用户仍然只能靠听，等于没解决。单击小条展开、长按小条静音两种意图也因此更容易区分。

## 10. 长按动作可切换：静音 / 暂停播放（p3.22）

需求：同样是按住小条半秒，动作要能在「静音」和「暂停播放」之间选，而不是写死静音。

设置项从开关改成三态选择：**关闭 / 静音 / 暂停播放**，两者互斥。
旧设备升级后原来的 `zoom_mini_long_press_mute_v1` 仍然有效（静音选项不会丢），
新增的 `zoom_mini_long_press_pause_v1` 与它互斥，两个都为假即关闭。

### 暂停为什么不用 MediaController

先按「拿会话 → `transportControls.pause()`」写的第一版，实测不成立：
**抖音精选正常播放时，它的 MediaSession 一直报 `state=STOPPED(1)`**。
这个状态既判断不出「正在放」，`pause()` 下去也不生效。

改用显式按键：`KEYCODE_MEDIA_PAUSE` 真机有效（画面停住、出现播放按钮），
`KEYCODE_MEDIA_PLAY` 能正常继续。区别在于 `KEYCODE_MEDIA_PLAY_PAUSE`（键值 85）
在会话状态为 STOPPED 时被丢掉，所以不能图省事用它对折。

因此这一层的判定不依赖会话状态，只信自己的台账：

- 长按前先确认这个包**真的有活跃会话**（`MediaSessionManager.getActiveSessions` 里按包名匹配），
  没有就放弃并记 `PILL_PAUSE_NO_SESSION_<包名>`——宁可什么都不做，也不能把按键打到别的应用身上；
- 发键优先走 `AudioManager.dispatchMediaKeyEvent`（语义正确、不改输入流），
  抛异常时退回反射 `InputManager.injectInputEvent`（`input keyevent` 走的就是这条）；
- 「是不是我停的」记在模块自己的集合里，第二次长按发 `KEYCODE_MEDIA_PLAY`。

### 调试通道

Debug 构建可以直接验这一层，不用先摆出迷你窗：

```
settings put global flymefreeform_debug_pause com.ss.android.yumme.video
```

往这个键写一个包名，1.5 秒内就会被消费一次，日志给出 `PILL_PAUSE_<包名>` /
`PILL_PLAY_<包名>` / `PILL_PAUSE_NO_SESSION_<包名>`。真机验证结果：
第一次写 → `PILL_PAUSE_com.ss.android.yumme.video`，画面停住；
第二次写 → `PILL_PLAY_...`，画面继续。
