# p4.16 锁屏数字键盘滑动输入

移植 oupao `KeyguardSlide.kt` 的思路，只保留 ColorOS 17 新体系，把「一根手指按住不松、
滑过别的数字继续输入」接到原厂密码盘上。`docs/refactor-integration-plan.md` 把它列在
「系统域」最后一批（风险中、必须真机验证）。

## 一、C17 上真正的入口是 KeyView，不是 Keyboard

参考实现在 ColorOS 16 上挂的是 `COUINumericKeyboard#onTouchEvent`，在 C17 上**一次都收不到触摸**。
真机反编译 `SystemUI.apk`（`classes3.dex` 179 处、`classes8.dex` 30 处命中
`com.coui.appcompat.passworddial.*`）确认实际结构是：

- `com.coui.appcompat.passworddial.key.PasswordDialKeyView` 是每一格键的 View（本机实测 238×238）；
- 键盘容器把这些 KeyView 铺在 `COUIPasswordDial` 里，容器的触摸处理不是事件入口；
- 每个 KeyView 自己挂着 ROM 的 `OnClickListener`，`performClick()` 就等于「按了这个数字」；
- `dispatchTouchEvent` 同时负责震动、光效、pressed 态，所以补发合成事件必须走
  `dispatchTouchEvent`，走 `onTouchEvent` 会丢掉视觉效果。

于是钩子只挂 `PasswordDialKeyView#dispatchTouchEvent`，不依赖任何私有方法名，也不碰键盘容器。

## 二、实现

`hook/keyguard/DialHitTest.kt`（纯几何、可单测）：

- `inCenterZone(width, height, x, y, diameterScale = 2/3)`：手指落点是否在该键**中心直径 2/3 的圆**里。
  用圆而不是矩形，是因为原厂键是正圆，矩形四角会让相邻两键的判定区互相咬住。
- `isJitter(...)`：按下点到当前点的位移小于 `slop`（键宽 × 1.5）时不算「滑到了另一格」，
  避免手指按住不动时的抖动被当成换格。
- `isGeometrySane(...)`：键宽高异常（0 或超出屏宽）时放弃接管，防布局尚未测量时误判。

`hook/keyguard/KeyguardSlideHook.kt`：

- `ACTION_DOWN` 落在数字键 → 接管，先补一次 `tap()`（等价原厂点击），再把这一串事件吞掉；
- `ACTION_MOVE` → 只有滑进**别的数字键**的中心圈才再 `tap()` 一次，同格不重复；
- `ACTION_UP` / `ACTION_CANCEL` → 收光效、清状态，然后放行原事件；
- 用 `ThreadLocal` 标记「当前是自己合成的 DOWN/CANCEL」，防止 `performClick()` 引发的递归；
- 触摸探索期（第一次只观察不接管）、开关关闭、`isEnabled=false` 时一律不接管；
- 其它非数字键（删除、紧急呼叫）完全不碰。

日志码：`KEYGUARD_SLIDE_INSTALLED` / `_NO_CLASS` / `_NO_METHOD` / `_FAILED` / `_NOT_DIGIT`（诊断，限 6 条）、
`KEYGUARD_SLIDE_INPUT_<n>_ok<bool>`（成功输入，限 20 条）。

安装点在 `hook/SystemUiHookInstaller.kt`，与 `NavigationHandleImmersiveHook` 并列 —— 这一层不需要
Context，密码盘在 SystemUI 进程里。

## 三、开关链路

- `config/SystemSwitches.kt`：把 `navHandleImmersive` / `recentsClearOnBoot` / `keyguardSlide`
  三项同构读法收在一处，避免 `ModuleSettingsSnapshot` 继续变胖（该文件在基线里只许变小）。
- `ModulePreferences.KEY_KEYGUARD_SLIDE = "keyguard_slide_v1"`，**默认 false**：锁屏是高风险区域，
  用户点名要才开。
- `ModuleSettingsSnapshot.keyguardSlide` + `keyguardSlideActive = categorySystemEnabled && keyguardSlide`。
- 设置页 `SystemCards.SystemKeyguardCard`（`Icons.Rounded.Pin`），插在「游戏静默」和「聚合支付」之间。

## 四、真机验收（PKJ110 / ColorOS 17.0.1.201 / 1440×3168）

1. 装机（vc101，`FlymeFreeform-0.3.0-p4.16-Debug.apk`）→ 等 12s → `setprop ctl.restart zygote` →
   SystemUI 进程日志出现 `KEYGUARD_SLIDE_INSTALLED`（16:29:58）。
2. 设置页打开「锁屏键盘滑动输入」。
3. 锁屏密码盘上一次 `input swipe`：从 4 键中心 `(360,1803)` 滑到 6 键中心 `(1053,1803)`，1100ms。
   结果：圆点从 0 变 2（4→5 一段单独验证），日志连续三条 `KEYGUARD_SLIDE_INPUT_*_oktrue`。
4. 端到端回归：用普通点击输入正确 PIN（8 + 五个 0），**一次解锁成功**，
   `dumpsys trust` 变 `deviceLocked=0`，说明接管后点击链路与原厂一致，没有把正常输入弄坏。

## 五、踩过的坑（后来人别重走）

- **Smart Lock 会让锁屏看不到密码盘**：`dumpsys trust` 显示 `trusted=1` 时锁屏是开挂锁，一划就进桌面。
  解法是 `kill -9 $(pidof com.android.systemui)`，SystemUI 自愈重启后 trust 断开，才出现完整 PIN 盘。
- **锁屏会自己息屏**，且 `screen_off_timeout` 已经设成 1800000 也不管用，`screencap` 只会拿到
  24856 字节的全黑图。用 `svc power stayon true`（USB 连着时保持常亮）才稳定；验收完记得改回去。
- **截图裁切要换算坐标系**：原始图 1440 宽，之前按 720 宽的坐标去裁，裁出来是纯色块，
  看起来像功能失败，其实只是裁错了。
- **息屏判定**：`input keyevent 26` 不一定关屏，`input keyevent 223`（KEYCODE_SLEEP）才是真息屏。

## 六、没做的事

- 没有做 ColorOS 16 兼容分支：`KEYGUARD_SLIDE_NO_CLASS` 时只打一行日志就退出。
- 没有做「滑过删除键就清一位」这类扩展手势 —— 参考实现也没有，且删除键的语义由 ROM 决定，
  贸然接管容易把用户的连续删除变成单次删除。
