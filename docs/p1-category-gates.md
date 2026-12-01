# P1-a 落地记录：三级门禁（配置层 + 撤钩语义）

> 版本 `0.3.0-p1.1`（versionCode 31）。本阶段只做「门禁」，不动 UI、不拆大文件。
> 排期仍按方案第 5 节：先小窗（P3-A），再通知（P3-B），最后系统域（P3-C）。

## 1. 三级门禁是什么

```
模块总闸 settings.enabled
  └─ 大类总闸 categoryRadial / Zoom / Notify / System
       └─ 各功能开关（左右角区、点窗外关闭、手柄上滑收起 ……）
```

硬规则：**大类关闭 = 撤钩**，不是在判定处 `return false`。
理由（已写进 `ModulePreferences` 注释）：只在判定里短路，会留下仍然吞触摸的信号器、
仍然占着输入流的 monitor 通道、以及残留的吃触摸透明 overlay。

## 2. 代码改动清单

| 文件 | 改动 |
|---|---|
| `config/ModulePreferences.kt` | 新增 4 个键 `category_{radial,zoom,notify,system}_enabled_v1` + `DEFAULT_CATEGORY_ENABLED = true`，附「为什么必须撤钩」的注释 |
| `config/ModuleSettingsSnapshot.kt` | data class 加 4 字段；`writeTo` 落盘；`readFrom` 读取并做**升级推导**；新增 `effectiveOutsideTapCloseMode` / `effectiveSwipeUpToMiniEnabled` 两个生效值 |
| `config/ModuleCategory.kt` | 新文件：四类枚举（底栏五类 = 这四类 + 无总闸的「通用」）+ `isCategoryEnabled()` |
| `framework/FrameworkConnectionRepository.kt` | `setCategoryEnabled(category, enabled)`，走 `updateSettings` → 落盘 + 推给 Hook 进程 |
| `platform/coloros/ColorOsFreeformCoordinator.kt` | `applySettings` 与 `isCornerHotZoneHit` 加 `categoryRadialEnabled` 门禁（关闭即 `unregisterPointerListener` + 撤窗 + 取消手势） |
| `platform/coloros/ColorOsFreeformLauncher.kt` | 新增 `launchFullscreen()`：小窗大类关闭时的退化路径 |
| `platform/coloros/ColorOsFreeformCoordinator.kt#launchCommittedApp` | 小窗大类关闭 → 普通全屏启动、不写「最近小窗」、打 `ZOOM_CATEGORY_OFF_FULLSCREEN` |
| `hook/OutsideTapCloseHookInstaller.kt`（221/235/376） | 改用 `effectiveOutsideTapCloseMode`，受系统增强大类约束 |
| `hook/HandleSwipeUpHookInstaller.kt`（53） | 改用 `effectiveSwipeUpToMiniEnabled` |
| `ui/ControlScreen.kt` + `ui/FlymeFreeformNavHost.kt` + `MainActivity.kt` | 「通用」页顶部新增「功能大类」卡片，四个总开关 |
| `app/src/main/res/values/strings.xml` | 9 条文案 |
| `app/src/test/.../ModuleSettingsSnapshotTest.kt` | 新增 3 个用例：默认全开 + 往返、老配置推导、系统增强大类失效子功能 |

## 3. 升级推导（老版本没有这四个键）

| 大类 | 键缺失时怎么推 |
|---|---|
| 呼出菜单 | `左角区开 || 右角区开` |
| 小窗 | `true`（当前没有子开关能代表它） |
| 通知 | `true`（占位，暂无子功能） |
| 系统增强 | `手柄上滑收起开 || 点窗外关闭 != 关闭` |

为什么不能直接取默认 `true`：会把用户其实没在用的大类强行打开；
也不能直接取 `false`：升级后功能凭空消失。

## 4. 真机验收（PKJ110 / ColorOS 17.0.1.201 / Android 17）

设备 `6fb60354`，root 为 KernelSU，装 `0.3.0-p1.1`，`setprop ctl.restart zygote` 后解锁复测。

| 用例 | 操作 | 结果 |
|---|---|---|
| 呼出菜单关 | 关掉大类 → 回桌面 → 角区斜滑 | **系统最近任务正常出现**，扇形不弹；日志里该段时间**没有** `GESTURE_DOWN` / `CORNER_POINTER_SUPPRESSED`（说明 monitor 已被撤，不是"判定放过"）✅ |
| 呼出菜单开 | 重新打开 → 角区斜滑 | 扇形恢复，`GESTURE_ACTIVATE` 正常 ✅ |
| 小窗关 | 关小窗大类 → 角区呼出并提交 Gmail | **Gmail 全屏打开**（非小窗）＋日志 `ZOOM_CATEGORY_OFF_FULLSCREEN com.google.android.gm.ConversationListActivityGmail` ✅ |
| 小窗开 | 重新打开 → 角区呼出提交 | 小窗正常，带标题三点、可拖动 ✅ |

界面证据：`docs/evidence/p1-category-card.png`（功能大类卡片）、
`docs/evidence/p1-radial-off-recents.png`（关掉大类后系统最近任务照常出现）、
`docs/evidence/p1-zoom-off-fullscreen.png`（小窗关闭时 Gmail 全屏）。

## 5. 未通过 / 待查（诚实记录）

1. **系统增强大类：点窗外关闭在 ColorOS 17 上没测出效果。**
   关闭大类时点窗外确实**不关窗**（符合预期）；但重新打开大类后再点窗外，
   窗口同样不关，说明该 hook 在本 ROM 上可能根本没拿到事件（`OutsideTapCloseHookInstaller`
   依赖 caption 的 `getTouchableRegion` 扩区，17 上该点是否仍被调用未验证）。
   这不是本阶段引入的回归——该功能属 P3-C 系统域，需单独排查 hook 点，暂列 open。
2. **本地单测 runner 起不来（环境问题，非本次代码问题）。**
   `:app:testDebugUnitTest` 报 `ClassNotFoundException: Files\Java\jdk-18/0/2/1\bin;C:\Program`，
   原因是机器上 Oracle JDK 18 装在带空格的 `C:\Program Files` 下且被注册表检测到；
   `build_log.txt` 里已有同类历史记录。本次新增用例**编译通过**，但没在本地跑到绿灯，
   需要在无该 JDK 的环境（CI 或换机器）补跑。

## 6. P1-b 第一刀：把「更多」面板从 2797 行文件里搬出去

| 文件 | 行数 | 说明 |
|---|---|---|
| `window/CornerRadialOverlayView.kt` | 2797 → **1828** | 只留扇形本体：手势、布局、进出场、窗口生命周期 |
| `window/MorePanelUi.kt` | 新增 **1125** | 「更多」面板界面层：`MoreAppsPanel` + `PanelKeyboard` + `PanelKeyboardKey` + 首字母/拼音工具 |

搬迁方式：`成员函数 → 同包扩展函数`（`internal fun CornerRadialOverlayView.MoreAppsPanel`），
逻辑一行未改；只是被扩展函数访问的状态从 `private` 放宽到 `internal`
（`catalog`、`side`、`panelImages`、`listener`、`morePanel*`、`basePanelMetrics`、
`resetPanelTimeout/resetPanelGeometry/commitPanelGeometry/refreshPanelMetrics`、`panelReveal`、
companion 里的 `PANEL_*` 常量）。

真机冒烟（同一台 PKJ110）：呼出扇形 → 选中「更多」→ 面板正常弹出，
搜索框、最近使用、字母索引、应用网格全部正常渲染；点击面板外可关闭。

同时落了一个门禁脚本，把"单文件 ≤700 行"变成可执行检查：

```powershell
pwsh -File tools/check-kotlin-file-size.ps1          # 报告
pwsh -File tools/check-kotlin-file-size.ps1 -Fail 1500  # 超 1500 行直接失败
```

当前榜单（`-Fail 0` 输出）：`CornerRadialOverlayView` 1828、`ControlScreen` 1608、
`MorePanelUi` 1124、`ColorOsFreeformCoordinator` 968、`PinnedAppsScreen` 759、
`ColorOsSidebarClient` 719。

## 7. 下一段（P1-b 续）

1. `CornerRadialOverlayView` 第二刀：把内圈惯性 / 悬停状态机（约 400 行，字段与函数强耦合）
   连同状态一起外置为 `window/radial/InnerSpinState`，让几何计算变成可单测的纯函数。
2. `ControlScreen`（1608 行）按底栏拆成 5 个页面文件，为 P2 换 COUI 铺路。
3. 大类总闸与"撤钩"接到 App 侧作用域状态：目前只在 system_server 侧生效，
   UI 上应显示「该大类已关闭，相关 Hook 未安装」。


## 8. P1-b 第二刀：`ControlScreen` 拆完（0.3.0-p1.3 / p1.4）

`ui/ControlScreen.kt` 1608 → **637 行**，只留"入口 + 底栏 + 跨页共享件"：

| 文件 | 行数 | 内容 |
|---|---|---|
| `ui/ControlScreen.kt` | 637 | `ControlScreen` 入口、`PanelBottomBar`、`CornerRangePreview`、`PreferenceIcon`、`TriggerShapePreference`、两个 Remote 滑块、框架状态文案 |
| `ui/RadialSettingsCard.kt` | 333 | 扇形页主体 `SettingsCard` |
| `ui/SettingsPickers.kt` | 406 | `SelectionColorPreference` + `HsvColorPicker` |
| `ui/SettingsCards.kt` | 596 | 「更多」「交互」「通用」三页的卡片 |

全部同包（`io.github.mangi.flymefreeform.ui`），只做物理搬迁：`private fun` → `internal fun`，
被跨文件读取的 `TriggerRangePreview` / `FrameworkPresentation` 两个数据类同步放宽。
`cornerRangePreview` 这个预览态仍留在 `ControlScreen` 作用域，靠回调下发给 `SettingsCard`，
所以热区预览的实时联动没变。

编译期只报过三类错：重复的 `@Composable`（切分点偏移一行）、`private in file` 符号不可见、
`internal` 函数暴露 `private` 参数类型——都是搬迁必踩的，逐个放宽即可，没有逻辑改动。

真机冒烟（PKJ110 / ColorOS 17.0.1.201）：

- 扇形页：开关、形状切换、触发范围、面板缩放、扇形半径、选中圈厚度全部正常；
  选中圈颜色点开后 HSV 面板就地展开（色板 + 色相条 + 跟随系统）。
- 更多页：宽/高/圆角/水平/垂直五个 1% 步进滑块渲染与数值正确。
- 交互页：点窗外关闭（双击）、快速上滑切换迷你窗。
- 通用页：功能大类三个总闸（呼出菜单 / 小窗 / 系统增强）、框架服务已连接、
  模块作用域三行全绿。

证据：`docs/evidence/p1-b-controlscreen-split.png`、`docs/evidence/p1-b-general-tab.png`。

## 9. 下一段

1. `CornerRadialOverlayView`（1828）第二刀：内圈惯性 / 悬停状态机外置为 `window/radial/InnerSpinState`。
2. `MorePanelUi`（1124）拆键盘与网格两块。
3. 大类总闸在 UI 上回显「已关闭，Hook 未安装」的作用域状态。

## 10. P1-b 第三刀：`MorePanelUi` 拆出搜索键盘（0.3.0-p1.5）

`window/MorePanelUi.kt` 1124 → **979 行**，新增 `window/PanelKeyboardUi.kt` **296 行**
（`PanelKeyboard` + `PanelKeyboardKey` + `initialOf` / `hideIme` / `pinyinInitialsOf`）。
同为物理搬迁，`CornerRadialOverlayView` 的扩展函数签名未变，面板调用点一行没改。

真机验证：呼出扇形 → 提交到「更多」→ 面板弹出 → 点搜索框，自绘字母键盘
（A–Z / 删除 / 清空 / 完成）正常浮在面板底部，右侧 A–Z 索引条尺寸未被压缩。
证据：`docs/evidence/p1-b-panel-keyboard.png`。

## 11. 过程中发现的既有缺陷（未修，留作下一个专项）

**点搜索键盘的字母键会让整个面板消失**，键位上没反应。已排除本次拆分：
第一刀（`ca5bae8`）之前的结构同样存在。当前掌握的现象与证据：

- 点搜索框 → 先起系统 IME（OPPO 键盘），随后回退到自绘键盘，这一步正常；
- 点自绘键盘第一行第一个键 → 面板直接收起；
- 点键盘上方 24dp 的标题行/按键间隙（非可点区域）→ 触摸会**穿透**到面板后面的
  应用网格，把那个 App 以自由窗拉起来（实测点 A 上方拉起了「爱思助手」）。

这两条指向同一个方向：键盘区域的触摸命中判定与实际绘制位置不一致，或者面板的
「点外部关闭」判定把键盘区算成了外部。下一步用 `PANEL_` 前缀日志把
`onDismissRequested` 与 `onKey` 两条回调分别打点，先确定是"键没收到"还是
"键收到了但面板被关"，再定改法。**没有验证过的改动不并入主线**，所以这一版的
候选修法（强制自绘键盘 / 键盘空白区吃触摸）都已在本地回退。

## 12. 修掉「搜索打几个字面板自己关掉」（0.3.0-p1.6，versionCode 39）

**是我上一轮判断错了，不是点歪。** 根因是面板的**空闲超时**，与键盘无关：

`CornerRadialOverlayView.PANEL_TIMEOUT_MS = 15_000`，超时 Runnable 直接 `requestDismiss()`。
超时只被 `MorePanelUi` 根 `Box` 的 `pointerInput { awaitFirstDown(); resetPanelTimeout() }`
续命——**点系统输入法的按键，事件根本不经过面板窗口**，续不上。于是面板打开满 15 秒，
不管你在不在打字，都会自己收起来。打字超过十几秒就必然复现，手快的人连着打完看不见。

日志直接抓到了这条路径（`adb logcat`，system_server 里的 `FlymeFreeform` tag）：

```
I FlymeFreeform: PANEL_DISMISS panel=true
I FlymeFreeform: OVERLAY_REMOVE path=onDismissRequested<-requestDismiss<-timeout$requestDismiss
```

改法：搜索态挂起超时。

- `CornerRadialOverlayView` 新增 `suspendPanelTimeout()`（只 `removeCallbacks(timeout)`）；
- `MorePanelUi` 里 `LaunchedEffect(useSystemIme, showKeyboard)`：任一为真则挂起，
  都关闭则 `resetPanelTimeout()` 恢复计时；
- 顺带留了两条常驻诊断：`PANEL_DISMISS panel=<是否面板态>` 与
  `OVERLAY_REMOVE path=<调用链>`，以后再出现"面板莫名消失"能一眼定位是谁收的。

真机验证（PKJ110 / ColorOS 17.0.1.201）：面板 → 点搜索框 → 起系统输入法 →
**静置 20 秒面板仍在**；切英文键盘键入 `wn`，列表实时过滤到 `TwDown`，面板不消失。
证据：`docs/evidence/p1-b-search-timeout-fixed.png`。

## 13. 关闭按钮两段式（0.3.0-p1.7，versionCode 40）

搜索态下第一次点右上角 ✕ 只做「清空关键词 + 退出搜索 + 收系统输入法」，列表恢复全量；
第二次点才真正关掉面板。没进搜索时点一次就关，行为和以前一致。

实现：`MorePanelUi` 顶栏 ✕ 的点击回调先判 `query.isNotEmpty() || useSystemIme || showKeyboard`，
命中就复位这三个状态并 `hideIme(hostView)`；`hostView` 从 `LocalView.current` 提前取好
（`@Composable` 调用不能写进点击 lambda）。

真机验证：面板 → 搜索 → 键入 `n` → 过滤到「牛牛视频 / EDIFIER Connect / nn」一带 →
第一次点 ✕：关键词清空、回到 `D` 段全量列表、面板仍在（+0.6s / +2.6s 两次 dump 都在）；
第二次点 ✕：面板关闭。
证据：`docs/evidence/p1-b-two-stage-close.png`。

## 14. 内圈滚轮第 1 步：几何/动画数学抽成纯函数（0.3.0-p1.8，versionCode 41）

`CornerRadialOverlayView` 里内圈滚轮的公式和状态长期搅在一起（`innerAngleOffset` 是 Compose 状态，
`innerSpinVelocity` / `ValueAnimator` 每帧改它，绘制侧再用 `derivedStateOf` 读），
一次性搬状态机必然出现"能编译但手感变了"。所以拆两步，这一步只动**纯数学**：

新增 `window/radial/InnerSpinMath.kt`（`internal object`，8 个无状态函数，全部显式传参）：

| 函数 | 替代的原内联代码 |
| --- | --- |
| `stepDegrees(count, maxSlots, fixedStep, span)` | `innerSpinStepDegrees` 的 `when` 分支 |
| `windowPosition(k, count, offset, step, span)` | `innerSpinWindowPosition` 的取模成环 |
| `displayAngle(pos, leftSide, safe)` | `innerSpinDisplayAngle` 的左右基准 |
| `normalizeOffset(offset, count, step)` | `normalizeInnerSpinOffset` 的 `[-ring/2, ring/2]` 归一 |
| `snapEasing(t)` | `snapEasing` 的 easeOutBack 常量 |
| `depthScale(ordinal, count, amplitude)` | `innerSpinDepthScale` 的中间档位放大 |
| `decayedVelocity(v, dampingPercent)` | `stepInnerSpinInertia` 里的 `velocity *= damping` |
| `snapTarget(offset, step)` | `startInnerSpinSnap` 的 `round(offset/step)*step` |

调用点全部改成委托，**公式、运算顺序、浮点常量都没改**（这一步的目标是"手感零变化"，
不是优化）。`innerSpinDepthEffect` 开关判断和 `count <= 1` 早退仍留在 View 侧，
数学函数保持纯粹。

说明一点：这一步**没有减少行数**（`CornerRadialOverlayView` 1828 → 1838，
带名参数的委托调用和原公式差不多长），收益在内圈几何从此可单测、可复用，
第 2 步整体搬 `InnerSpinState` 时不会把公式一起搬错。

真机验证（PKJ110 / ColorOS 17.0.1.201，内圈已配 5 个 pin）：

- 角落斜滑呼出 → 悬停（0.25s）→ 内圈变成可滚动窗口，外圈静止；
- 第二次触摸沿弧拖动并松手：内圈连续转动、窗口内应用整组置换（GitHub / Gmail / 音乐 / 抖音
  的先后顺序变化，边界有新条目补进来），惯性衰减后吸附停住；
- 停住后再间隔 0.7s 抓两帧，**两帧字节完全一致** → 没有吸附抖动/来回摆。

证据：`docs/evidence/p1-c-inner-spin-rotate.png`（转动中）、`p1-c-inner-spin-settled.png`（吸附静止）。
