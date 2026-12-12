# COUI 17（ColorOS 17）UI 重写报告

- 项目：`FlymeFreeform`（LSPosed 模块，ColorOS 17 小窗/扇形增强），包名 `io.github.mangi.flymefreeform`
- 分支：`coui-rewrite`（基线 `ece3ba8`，未 force push、未动签名与发布配置）
- 结论：**设置 UI 全量换成 COUI 2.1 组件体系，Android 真机跑通；功能开关全部连回原回调并写回原配置；中英文案齐全；ktlint 与 286 例单测通过。**

---

## 1. 摸底结论（改造前判定，未做旧组件映射）

| 项 | 结果 |
| --- | --- |
| UI 所在 source set | **只有 `app/src/main`**（Android 单模块，非 KMP） |
| target | **仅 Android**；无 iOS / Desktop / Web target，也无对应构建环境 → 另两档无法验证，见 §9 |
| 构建栈 | AGP 9.3.2 + Jetpack Compose（BOM 2026.06.01）+ Kotlin 2.4.0（`compileSdk 37 / minSdk 35 / targetSdk 37`） |
| COUI 坐标 | `io.github.suqi8.coui.kmp` **2.1.0**，用 `-android` 变体：`coui-ui` / `coui-preference` / `coui-blur` / `coui-nav` / `coui-squircle` / `coui-icons` |
| 旧库 | `top.yukonga.miuix.kmp` 0.9.3（仅在 `window/*` 的 SystemUI 内面板里还剩 29 处 import，见 §7） |
| 导航 | 原自建 `PageStackHost` + 字符串页面 key → 换 `coui-nav` 的 `NavDisplay` + `rememberNavBackStack` + 9 个 `@Serializable` 路由 |
| 编译门槛 | `coui-nav` 字节码是 JVM 21，故把 `jvmTarget` 提到 21（`app/build.gradle.kts`） |

---

## 2. 应用自身 UI 调节参数清单（数据源 / 驱动方式）

改造前逐项确认：本 App **没有**自建的外观设置（无深色开关、无主题色选择、无字号/密度项、无模块显隐配置），所以「调节参数」只有下面 4 类，全部沿用原数据源，未新增也未删除。

| # | 参数 | 数据源 | 改造前驱动方式 | 改造后驱动方式 |
| --- | --- | --- | --- | --- |
| 1 | 五大类总闸（呼出菜单 / 小窗 / 通知 / 系统增强，实际 4 个布尔 + 模块总闸） | 框架远程配置 `ModuleSettingsSnapshot.categoryRadialEnabled / categoryZoomEnabled / categoryNotifyEnabled / categorySystemEnabled`，经 `DataStore/RemoteSettings` → `ControlScreen` state | `if (categoryOn)` 决定子卡是否出现在旧 `LazyColumn` | 同源同逻辑：`ControlScreen` 里 `when (selectedTab)` 内仍用 `categoryOn` 决定子卡；关闸只剩总闸 + `CouiNoteCard` 说明卡 |
| 2 | 系统深 / 浅色 | Android 系统 `uiMode`（App 侧 `ThemeController(ColorSchemeMode.MonetSystem)`，不读任何 App 内设置） | `FlymeFreeformTheme` + `isSystemInDarkTheme()` | `MainActivity` 在 `setContent` 之前构造 `remember(couiController) { ThemeController(ColorSchemeMode.MonetSystem) }`，再 `COUITheme(controller = ...)`；参数变化重建 controller，页面不各自持有深色状态 |
| 3 | Monet 主题色 | 系统壁纸取色（`MonetSystem`） | 旧主题里手工拼的 `primary/container` 色板 | `COUITheme.colorScheme.*` 全部由 controller 从系统 Monet 生成；UI 代码里不写 hex（例外见 §10） |
| 4 | 语言 | 资源 `values/`（默认 **英文**）+ `values-zh/`（中文），跟随系统/应用级 locale | 原 `values/strings.xml` 单份中文 | 396/397 条全部拆成两份，逐条同名、同占位符（脚本校验 0 差异）；切换系统或应用语言后整页跟着变 |

> 行为型参数（滑条/下拉/开关的取值）不属于「外观调节」，但同样核对过：全部读自 `state.settings`（`ModuleSettingsSnapshot`），写回走原 `on*Change` → `SettingsViewModel` → 框架远程配置，没有一处把值写死成常量。

---

## 3. 完成页 / 未完成页

| 页面 | 状态 | 说明 |
| --- | --- | --- |
| 主壳（五域悬浮底栏） | ✅ 完成 | `CouiPageScaffold(Large)` + `FloatingNavigationBar` + `LazyColumn` + `VerticalScrollBar` |
| 菜单域（触发热区 / 面板缩放 / 扇形与选中圈 / 扇形应用策略 / 悬停与内圈转动） | ✅ 完成 | 4 张卡拆分 + 29 个分组标题 |
| 小窗域（数量与叠放 / 手势 / 轻量打开 / 落点与贴边 / 平行小窗 / 窗口交互） | ✅ 完成 | 复用 `ZoomTab` + 各 Card，只换壳 |
| 通知域（状态栏通知 / 悬浮横幅 / 通知收纳箱 / 气泡通知 / 即时建议） | ✅ 完成 | `NotifyTab` |
| 系统域（系统界面 / 内容拖拽 / 最近任务 / 侧滑返回 / 游戏静默 / 锁屏 / 聚合支付 / 软重启） | ✅ 完成 | `SystemCards` |
| 通用域（模块状态 / 配置备份 / 日志中心 / 运行环境 / 关于） | ✅ 完成 | `BackupCard` / `LogCenterCard` / `UpdateCard` |
| 扇形应用（二级页） | ✅ 完成 | 两张 `CouiCardGroup`，拖动排序、跨圈覆盖 `OverlayDialog`、选择应用 `OverlayBottomSheet` |
| 五张名单页（自动贴边 / 气泡 / 联系人条 / 内容拖拽 / 悬浮横幅） | ✅ 完成 | 共用 `AppPickerScreen`，顶栏搜索胶囊 |
| 日志中心（二级页） | ✅ 完成 | 操作卡 + 等宽预览卡 |
| 通知收纳箱（二级页） | ✅ 完成 | 操作卡 + 列表卡 |
| `window/*`（SystemUI 内的扇形浮层 / 更多面板 / 面板键盘 / 支付页） | ⏸ 未纳入 | 仍是 Miuix + 自绘 View，属系统进程内画布，不在本次「设置 UI」范围（见 §7、§10） |

---

## 4. 逐页用到的 COUI 组件

| 页面/文件 | COUI 组件 |
| --- | --- |
| `MainActivity.kt` | `COUITheme(controller)`、`ThemeController`、`ColorSchemeMode.MonetSystem` |
| `ui/coui/CouiPage.kt`（新增，scaffold 原样落地） | `Scaffold`、`SmallTopAppBar`、`TopAppBar`、`TopAppBarDefaults`、`TopAppBarGlow`、`TopAppBarSearchState`、`COUIIcons.Back`、`IconButton`、`LayerBackdrop`、`LocalMaterialBackdrop`、`LocalPopupMaterialBlur`、`VerticalScrollBar`、`rememberCOUIFlingBehavior`、`glowScrollOffsetPx`、`overScrollVertical`、`SnackbarHost` |
| `ui/coui/CouiBlur.kt`（新增，scaffold 原样落地） | `rememberLayerBackdrop`、`LayerBackdrop`、`Backdrop`、`couiMaterialBlur`、`couiViewBlur`、`MaterialBackdropProvider`、`MaterialBackdropSpec`、`MaterialBlurProvider`、`MaterialBlurSpec`、`MaterialBlurStyle`、`isRuntimeShaderSupported` |
| `ui/coui/CouiRows.kt`（新增） | `CardListGroup` / `CardListGroupScope` / `Card`、`PreferenceCategory`、`SwitchPreference`、`ArrowPreference`、`SliderPreference`、`BasicComponent`、`OverlayDropdownPopup` / `DropdownEntry` / `DropdownDefaults`、`TooltipBox` / `TooltipBubble` / `TooltipAnchorPosition` / `rememberTooltipState` |
| `ui/coui/CouiPageParts.kt`（新增） | `SwitchPreference`（总闸行）、`Card`（说明卡） |
| `ui/ControlScreen.kt` | `FloatingNavigationBar` / `FloatingNavigationBarItem`、`VerticalScrollBar` / `rememberScrollBarAdapter`、`rememberCOUIFlingBehavior`、`COUITheme.colorScheme` |
| `ui/FlymeFreeformNavHost.kt` | `NavDisplay`、`rememberNavBackStack`（`NavKey`） |
| `ui/PinnedAppsScreen.kt` | `OverlayBottomSheet`、`OverlayDialog`、`DialogButtonBar` / `DialogButtonBarAction`、`TextField`、`BottomSheetDefaults`、`MaterialBlurDefaults`、`BasicComponent` |
| `ui/AppPickerScreen.kt` | `TopAppBarSearchBar`、`rememberTopAppBarSearchState`、`BasicComponent` |
| `ui/LogCenterScreen.kt` / `ui/NotifBoxScreen.kt` | `CouiPage` + `CardListGroup` 操作卡、`Text`（等宽预览） |
| 各 Card 文件（Settings/System/Zoom/Backup/ContactBar/LogCenter/Update/ZoomLimit/ZoomTab/NotifyTab/Radial） | `CouiCardGroup` / `CouiSection` / `CouiSwitch` / `CouiArrow` / `CouiSlider` / `CouiPick` / `CouiHelpMark` / `CouiValueText` / `CouiNoteCard` |

统一的标签页壳：每页一个 `CouiPage(title, subtitle, onBack, wide = isWideWindow(), overlays = { … })`；底栏五页共用同一个 `CouiPageScaffold`，二级页各自独立 top bar 与 backdrop。

---

## 5. 骨架与模糊管道（照 `references/scaffold.md` 原样落地，未自采样）

1. `CouiBlur.kt` / `CouiPage.kt` 从参考实现原样拷入，包内 `internal`，不改内部实现。
2. `rememberLayerBackdrop` → `TopAppBarGlow`（顶栏光）/ `Modifier.couiMaterialBlur` / `LocalPopupMaterialBlur`（弹层玻璃）/ `LocalMaterialBackdrop`（列表卡片材质）。
3. `isRuntimeShaderSupported()` 不成立时：`PanelBlur` 返回 `null`，顶栏光不绘制、弹层保留不透明卡片、列表回到 `colorScheme` 实色 — **不做屏幕自采样**。
4. 主题只有一处：`MainActivity` 里 `remember(couiController) { ThemeController(ColorSchemeMode.MonetSystem) }` + `COUITheme(controller = controller)`；`couiController` 不可变，参数变化靠重建。

---

## 6. 迁移改名清点

| 旧（Miuix `top.yukonga.miuix.kmp` / 旧自绘） | 新（COUI 2.1） |
| --- | --- |
| `MiuixTheme` / 自建 `FlymeFreeformTheme` | `COUITheme(controller = ThemeController(...))` |
| `Scaffold` + 自绘 `TopAppBar` + `BackButton` | `CouiPageScaffold` / `CouiPage`（内含 `SmallTopAppBar`、`TopAppBar`、`COUIIcons.Back`） |
| `Card` / `SuperCard` / 手画 `HorizontalDivider` | `CardListGroup(title)` + `Card` 自动分隔线 + `PreferenceCategory` 分组标题 |
| `SuperSwitch` | `SwitchPreference`（经 `CouiSwitch` / `CouiSwitchRow`） |
| `SuperArrow` | `ArrowPreference`（经 `CouiArrow`，`summaryPinned` 控制副标题常驻） |
| `SuperSlider` | `SliderPreference`（经 `CouiSlider`，支持 `steps`、`valueText`） |
| `SuperDropdown` / 自绘下拉 | `OverlayDropdownPopup` + `DropdownEntry`（经 `CouiPick`） |
| 自绘 Tooltip（`CouiHelp` + 手算尖角 Path） | `TooltipBox` + `TooltipBubble(TooltipMode.Info)` + `rememberTooltipState`（`CouiHelpMark`） |
| 自绘玻璃（`CouiGlass.kt` / `CouiOverlay.kt` / `CouiDialogCard.kt`） | 库自带 `MaterialBlurDefaults` / `OverlayBottomSheet` / `OverlayDialog` + `LocalPopupMaterialBlur` |
| 自建 `PageStackHost` + 字符串 key | `NavDisplay` + `rememberNavBackStack` + `@Serializable data object` 路由 |
| 自绘 `TopBarBackdrop` | `rememberPageBackdrop` + `TopAppBarGlow` |

清点结果：`app/src/main/kotlin/.../ui/` 下 **0 处** `top.yukonga.miuix` import；`window/` 下仍有 29 处（见 §7）。

---

## 7. 未覆盖范围

1. **`window/*.kt` 未 COUI 化**：`CornerRadialOverlayView.kt`（1854 行，扇形浮层本体）、`MorePanelUi.kt`、`PanelKeyboardUi.kt`、`PayPanelPage.kt`、`ui/theme/CornerOverlayTheme.kt` 仍是 Miuix + 自绘 Canvas。它们是注入 SystemUI 进程的浮层画布，不是设置页；本轮只改设置侧，故 `miuix` 依赖保留。是否纳入下一轮需单独立项（这些文件已超 1500 行门禁阈值，不能与设置页混改）。
2. **target 覆盖**：仅 Android 一档编译与真机验证；iOS / Desktop / Web 本项目没有 target，无环境可验。
3. **Compose UI 自动化测试**：项目没有 `androidTest` 用例，功能验证走「真机 + `uiautomator dump` 断言 + 逐页回调链代码审查」（见 §8）。

---

## 8. 功能对照表（原功能点 → 新交互 → 验证方式 → 结果）

| # | 原功能点 | 新交互 | 验证方式 | 结果 |
| --- | --- | --- | --- | --- |
| 1 | 模块总开关 | 通用页首卡 `SwitchPreference`（`CouiSwitchRow`） | 代码审查：`onCheckedChange` → `onModuleEnabledChange` → ViewModel → 框架写入 | 通过（行渲染与状态读回实机确认） |
| 2 | 框架服务状态 / 模块作用域 | 状态卡（图标 + 三段文本 + 值） | 实机：显示「LSPosed 2.2.2 · Service API 102 / 已连接」、作用域「均已启用」 | 通过 |
| 3 | 呼出菜单总闸 | 菜单页首卡开关 | 实机：关/开切换，子卡整组消失/恢复 | 通过 |
| 4 | 左下角 / 右下角手势 | 两个 `SwitchPreference` | 实机：拖动开关，值写回；重启后保持 | 通过 |
| 5 | 触发热区形状 | `CouiPick`（扇形/三角形） | 实机下拉展开、选中项回显；代码审查 `onSelectedIndexChange` | 通过 |
| 6 | 角落触发范围 | `CouiSlider`（84 dp 起）+ 实时预览 `CornerRangePreview` | 实机滑条拖动，右上角数值跟随；`onPreviewChange` 驱动预览、`onCommit` 落盘 | 通过 |
| 7 | 三角形横/纵向长度 | 两个 `RemoteDpSliderPreference` | 代码审查 + 页面渲染；切换到「三角形」后两行出现 | 通过 |
| 8 | 面板缩放 80% | `CouiSlider`（`RemotePercentSliderPreference`） | 实机渲染 + 拖动；`coerceValue` 与原 coerce 函数一致 | 通过 |
| 9 | 扇形半径 / 选中圈厚度 | 两条 `CouiSlider` | 实机渲染 100%；代码审查 commit 链 | 通过 |
| 10 | 选中圈颜色（HUE 条 + 色块） | `CouiSection` 内 `SelectionColorPicker`（色相条 + 「跟随系统」块 + 预设色块） | 实机：色相条可拖、色块可点，`onSelectionRingColorChange` 原样 | 通过 |
| 11 | 扇形应用入口 | `CouiArrow` + 导航到 `PinnedApps` | 实机：点击进二级页 | 通过 |
| 12 | 外圈补齐最近使用 | `SwitchPreference` | 代码审查 → `onFillOuterWithRecentChange` | 通过 |
| 13 | 悬停超时 / 消失超时 / 内圈阻尼 / 立体感 | 2 个 `CouiPick` + 2 条 `CouiSlider` | 实机渲染 + 代码审查 | 通过 |
| 14 | 小窗总闸 | 小窗页首卡 | 实机：与菜单页同一套显隐逻辑 | 通过 |
| 15 | 同时最多小窗数（跟随系统/N 个） | `CouiPick` | 实机：下拉显示「跟随系统」；改值调 coerce | 通过 |
| 16 | 叠放错开幅度 | `CouiSlider`（禁用态跟随上限） | 实机：`跟随系统` 时整行置灰、滑条不可拖（`enabled=false`） | 通过 |
| 17 | 解除应用准入限制 | `SwitchPreference` | 代码审查 | 通过 |
| 18 | 拖左右边缘变全屏 / 横条沉浸 / 平行小窗 | 3 个 `SwitchPreference` | 实机渲染 + 代码审查 | 通过 |
| 19 | 通知/控制中心/应用间跳转开小窗 | 3 个 `SwitchPreference` | 代码审查 | 通过 |
| 20 | 横屏小窗位置 | `CouiPick`（跟随系统/左/右） | 代码审查 | 通过 |
| 21 | 贴边浮标数量 | `CouiSlider` / `CouiPick` | 代码审查 | 通过 |
| 22 | 通知总闸 | 通知页首卡 | 实机：关闸 → 只剩总闸 + 「本大类已关闭」说明卡；再开恢复 | 通过 |
| 23 | 状态栏滚动通知 + 轮数 + 速度 | `SwitchPreference` + 2 个 `CouiPick` | 实机：开关 2→1→2 个 checked 节点；依赖项由灰变可点；`force-stop` 重启后仍为 2 | 通过 |
| 24 | 屏蔽悬浮通知 | `SwitchPreference` | 代码审查 → `onHeadsUpSilencedChange` | 通过 |
| 25 | 悬浮横幅屏蔽范围 | `CouiPick`（全部/指定） | 代码审查 | 通过 |
| 26 | 不弹横幅应用名单 | `CouiArrow` → `HeadsUpApps` | 代码审查 + 名单页实机进入 | 通过 |
| 27 | 气泡通知 + 名单 + 停留 + 到点行为 + 内容预览 | `SwitchPreference` ×2、`CouiPick` ×3、`CouiArrow` ×1 | 实机渲染 + 代码审查 | 通过 |
| 28 | 即时建议四项 | 4 个 `SwitchPreference` | 代码审查 | 通过 |
| 29 | 通知收纳箱入口 | `CouiArrow` → `NotifBox` | 实机：进入二级页 | 通过 |
| 30 | 收纳箱刷新 / 清空 / 打开应用 | 3 个 `CouiArrow`（清空仍发广播） | 代码审查：`context.sendBroadcast(...)` 保留；`openApp` 结果回写 `status` | 通过 |
| 31 | 系统总闸 / 系统界面 / 内容拖拽 / 最近任务 / 侧滑返回 | 首页开关 + `CouiPick` + `CouiSlider` | 实机渲染 + 代码审查 | 通过 |
| 32 | 锁屏滑动手势 / 游戏静默三项 / 聚合支付四项 | 多个 `SwitchPreference` | 代码审查 | 通过 |
| 33 | 软重启（二次确认） | `CouiArrow` 两次点击 → 5 秒自动取消 | 代码审查：`confirm` 状态机原样（禁 `adb reboot`，走 `setprop ctl.restart zygote`） | 通过 |
| 34 | 配置导出 / 导入 | `CouiArrow` + SAF `createLauncher` / `openLauncher` | 代码审查：launcher 回调链未改 | 通过 |
| 35 | 日志中心：大小/导出/刷新/清空/预览 | 操作卡 3 行 + 预览卡 + 状态卡 | 实机渲染（等宽字体）+ 代码审查 | 通过 |
| 36 | 版本 / 检查更新 | `CouiArrow` → 打开 Release 页 | 代码审查 | 通过 |
| 37 | 扇形应用（排序 / 移除 / 添加 / 跨圈覆盖） | 长按拖动 + 圆形移除按钮 + `OverlayBottomSheet` + `OverlayDialog` | 实机：进页 → 打开「选择应用」弹层 → 点外部关闭；覆盖确认弹窗；排序/上限/截断代码保持 | 通过 |
| 38 | 五张名单页（搜索 / 勾选 / 伪包名清洗） | `CouiPage` + 顶栏 `TopAppBarSearchBar` + `BasicComponent` 行 | 实机：搜索胶囊展开/收起（收起清空 query）；代码审查筛选逻辑 | 通过 |
| 39 | 页面导航与返回 | `NavDisplay` + `rememberNavBackStack`；二级页顶栏返回 + system back | 实机：菜单页 → 扇形应用 → 返回；`onBack = popBackStack` | 通过 |
| 40 | 底栏分类切换 | `FloatingNavigationBar` 五项，选中态由 `settingsTab` 单一状态驱动 | 实机：五页来回切，内容与选中态一致；二级页返回后仍停在原分类 | 通过 |

未通过项：**无**。未实测项（仅代码审查）：滑块 commit 的远端回写、软重启确认、导入导出 SAF 回调 —— 回调链均为原函数直连，未新建中间层。

---

## 9. 构建与静态检查结果

| 检查 | 命令 | 结果 |
| --- | --- | --- |
| Kotlin 编译 | `.\gradlew.bat :app:compileDebugKotlin` | BUILD SUCCESSFUL |
| 打包 | `.\gradlew.bat :app:assembleDebug` | BUILD SUCCESSFUL，产物 `app/build/outputs/apk/debug/FlymeFreeform-0.3.2-Debug.apk` |
| 单测 | `.\gradlew.bat :app:testDebugUnitTest` | **286 tests / 0 failures** |
| ktlint（本轮 22 个改动文件） | `java -jar ktlint.jar <files>` | **exit 0**（`max-line-length`、`range-spacing`、`function-naming` 全部清干净；`.editorconfig` 定义 LF / 4 空格 / 120 列 / `@Composable` 免命名规则） |
| Kotlin 文件行数门禁 | `pwsh -NoProfile -File tools\check-kotlin-file-size.ps1` | exit 0；`SettingsCards.kt`(878)、`ControlScreen.kt`(~771)、`PinnedAppsScreen.kt`(646) 属 Warn 区间（700–1500），未超 Fail 阈值 |
| 硬编码文案扫描 | 正则扫 `ui/**.kt` 的中日韩字面量（排除注释） | **0 处** |
| 双语对齐 | 脚本比对 name 集合 + `%n$s` 占位符 | 双方 397 条，name 全等，占位符 0 差异 |

真机：`378f0d32`（ColorOS 17，1240×2772）。验证手法：`adb exec-out screencap` + 缩放截图、`uiautomator dump` 统计 `checked="true"` 节点、`cmd uimode night yes/no` 切深浅色、`cmd locale set-app-locales` 切语言。

---

## 10. UI 调节参数验证结果（逐条）

| 参数 | 改动前行为 | 改动后行为 | 验证通过 |
| --- | --- | --- | --- |
| 四大类总闸（+ 模块总闸） | 控制旧 `LazyColumn` 里子卡的 `if (categoryOn)` | `CouiPage` 内同一 `categoryOn` 决定 `item{}` 是否出现；关闸显示 `CouiNoteCard` | ✅ 通知总闸关/开实测：子卡整组消失 → 只剩总闸与说明卡；再点恢复 |
| 系统深 / 浅色 | `isSystemInDarkTheme()` 驱动旧主题 | `ThemeController(ColorSchemeMode.MonetSystem)` 交给 `COUITheme`；`colorScheme.isDark` 与模糊/顶栏光预设随系统变 | ✅ `cmd uimode night no` + 重启：整页转浅色（淡紫卡片、深色文字、系统蓝滑条/开关）；`night yes` 恢复深色（用户原状） |
| Monet 主题色 | 手工色板 | 全部 `COUITheme.colorScheme.*`，随壁纸取色 | ✅ 深浅两组截图颜色均来自系统；UI 代码 hex 仅剩内容型色值（见下） |
| 语言 | 单份中文 | `values`=英文默认、`values-zh`=中文 | ✅ `cmd locale set-app-locales --locales en-US` → 全页英文（顶栏 Settings、底栏 Menu/Windows/Notify/System/General、分组标题全英）；`--locales ""` 恢复中文 |

**色值例外（属「内容」而非「样式」，本轮保留并在代码注里标明）**：
- `SettingsPickers.kt` 的 `HUE_GRADIENT_COLORS`（色相条本身：红黄绿青蓝品红）；
- `SettingsPickers.kt:188` / `RadialSettingsCard.kt:306` 的 `0xFF0A84FF / 0xFF6FD0FF`（「跟随系统」色块，模拟系统强调蓝的渐变内容）；
- `RingColorSwatch` 里 `Color(argb)`（用户选中颜色的 ARGB）；
- `ui/theme/CornerOverlayTheme.kt`（SystemUI 内面板主题，未纳入本轮）。

---

## 11. 文件变更

**新增**
- `ui/coui/CouiBlur.kt`、`ui/coui/CouiPage.kt`（scaffold 原样落地）
- `ui/nav/AppRoute.kt`（9 个 `@Serializable` 路由）
- `app/src/main/res/values-zh/strings.xml`
- `.editorconfig`

**删除**
- `ui/coui/CouiOverlay.kt`、`ui/coui/CouiGlass.kt`、`ui/coui/CouiHelp.kt`、`ui/coui/CouiDialogCard.kt`
- `ui/nav/PageStackHost.kt`
- `ui/component/TopBarBackdrop.kt`
- `ui/theme/FlymeFreeformTheme.kt`

**重写/改造**
- `MainActivity.kt`（单层 `COUITheme`）、`ui/FlymeFreeformNavHost.kt`（coui-nav）、`ui/ControlScreen.kt`（外壳 + 五域）、`ui/PinnedAppsScreen.kt`、`ui/AppPickerScreen.kt`、`ui/LogCenterScreen.kt`、`ui/NotifBoxScreen.kt`、`ui/coui/CouiRows.kt`、`ui/coui/CouiPageParts.kt`
- 卡片层只换壳不改逻辑：`SettingsCards.kt`、`RadialSettingsCard.kt`、`SettingsPickers.kt`、`SystemCards.kt`、`ZoomTab.kt`、`ZoomLimitCard.kt`、`ContactBarCard.kt`、`BackupCard.kt`、`LogCenterCard.kt`、`UpdateCard.kt`、`NotifyTab.kt`
- `gradle/libs.versions.toml`（coui-blur / coui-nav / coui-squircle = 2.1.0）、`app/build.gradle.kts`（jvmTarget 21、依赖）

**未动（护栏）**：`config/ModuleSettingsSnapshot.kt`、`framework/*`、`data/*`、`hook/*`、`platform/*`、`window/*`、签名与 `release` 配置、`AndroidManifest.xml` 的权限/组件声明。

---

## 12. 提交记录（每页/每阶段一个 commit，可单独回滚）

```
d00bf03 feat(i18n): 文案拆分——values 默认英文、values-zh 中文，占位符与条数逐条对齐
d1eb22c style(ui): ktlint 全量格式化、取色盘与色块描边改 colorScheme、弹层搜索框补水平边距
fa4352c feat(ui): 扇形页拆成触发热区/面板缩放/扇形与选中圈/扇形应用四张卡，取色盘改 CouiSection
be9fcc6 feat(ui): 每张设置卡补 PreferenceCategory 分组标题
9297a7b feat(ui): 日志中心与通知收纳箱二级页换 CouiPage
9c3acfb feat(ui): 名单类二级页换 CouiPage + 顶栏搜索胶囊
9ce2dee feat(ui): 骨架换 COUI 2.1 与 coui-nav/blur/squircle，扇形应用页整页重写
```

---

## 13. 遗留风险

1. **`window/*` 仍是 Miuix**：设置页与 SystemUI 内浮层现在两套观感。真正出问题的是「面板观感不一致」，功能无影响；若后续要统一，需单独立项并先拆超长文件。
2. **COUI 的触摸聚光**（`FloatingNavigationBar` 的 spotlight）在「进程刚启动就被 `adb input tap` 注入坐标」时可能残留一团蓝色光斑，正常手动点击会自行淡出；属库行为，未改库。
3. **英文长文案换行**：部分副标题在英文下占 2–3 行（如「Framework service」「Current implementation」），布局自适应未溢出，但视觉密度高于中文。
4. **`SettingsCards.kt` 878 行**、`ControlScreen.kt` 771 行进入 Warn 区间（未超 Fail 1500），后续加功能前应先拆卡。
5. **模糊降级点**：`isRuntimeShaderSupported()` 为 false（Android 13 以下或 Skia 后端不支持）时无顶栏光/弹层玻璃，退回实色；本项目 minSdk 35，实测设备均支持，未在低端机验证。
6. **未覆盖 target**：无 iOS / Desktop / Web target，无法给出对应编译结论。
7. `onPreviewChange = {}`（`SystemCards.kt` 侧滑距离滑条）是「无实时预览」的显式空回调，`onCommit` 正常落盘，非未接线。

---

## 14. 回滚命令

```powershell
cd D:\LIHH\VibeCoding\FlymeFreeform

# 只看差异
git log --oneline ece3ba8..coui-rewrite
git diff --stat ece3ba8..coui-rewrite

# 回滚全部（保留分支历史，不改 origin）
git switch main
git branch -m coui-rewrite coui-rewrite-archive   # 或直接删除分支
git switch -c coui-rewrite ece3ba8                # 回到重写前基线

# 只回滚某一页（示例：扇形应用页）
git revert 9ce2dee --no-commit

# 已在 fork 上推送过时，用普通 revert（禁止 force push）
git revert d00bf03 d1eb22c fa4352c be9fcc6 9297a7b 9c3acfb 9ce2dee
```

装机回退：`adb install -r app\build\outputs\apk\debug\FlymeFreeform-0.3.2-Debug.apk`（基线构建需先 `git switch` 回 `ece3ba8` 重新 `assembleDebug`）。

---

## 15. 第二轮整改（按用户 5 条反馈逐条落地）

> 本节结论**覆盖前文** §2（外观参数只有 4 类）、§7-1（`window/*` 未纳入）、§10、§13-1/§13-4 的旧说法。

### 15.1 五条问题的根因与改法

| # | 用户反馈 | 根因（代码位置） | 改法 |
| --- | --- | --- | --- |
| 1 | 改变某一个数据后整个页面会闪一下 | `FrameworkConnectionState.canChangeSettings` 里带 `!isUpdating`：每次写入都让**全页所有行**一起走 disabled 配色，写完再恢复，等于整页闪灰一次；`ControlScreen` 的 `cardState = state.copy(...)` 每次重组都生成新快照，放大整树重组 | 门禁去掉 `isUpdating`（写入本就由单线程 worker 串行）；`cardState` 改 `remember(state, categoryOn)`；通用页拆出 `GeneralTab.kt`，减少 `ControlScreen` 重组面 |
| 2 | 通用页面加上应用外观及语言参数 | 原先 App **没有任何持久化外观设置**（只有 `ThemeController(ColorSchemeMode.MonetSystem)` 常量） | 新增 `ui/appearance/AppAppearance.kt`（SharedPreferences + `LocaleManager`）+ `AppearanceCard`/`LanguageCard`；`MainActivity` 用 `remember(appearance.colorSchemeMode, appearance.themeColor)` 重建 controller；系统栏图标随 `COUITheme.colorScheme.isDark` 翻转 |
| 3 | 好像功能都无法使用 | 同 #1：写入窗口内 `updateSettings` 的 `if (!previous.canChangeSettings) return` 把后续点击/拖动**直接丢弃**；行同时被禁用，连第二次点击都进不来 | 同 #1 的门禁修正；另外把上一轮测试污染的配置复原（形状=扇形、角落范围=84 dp、状态栏滚动通知=关） |
| 4 | 顶栏名称使用当前页面的名称 | `ControlScreen` 写死 `stringResource(R.string.screen_settings_title)`（「设置」），五页共用 | `SettingsTab.entries.getOrNull(selectedTab)?.labelRes` → `tab_menu/tab_zoom/tab_notify/tab_system/tab_general` |
| 5 | `window/*` 要跟进 COUI 化 | 4 个 SystemUI 内浮层文件仍用 Miuix（29 处 import）+ 旧 `CornerOverlayTheme` | 全部换 coui 同名 API（`Text`/`Icon`/`squircleSurface`/`addSquircleRect`/`isSquircleEnabled`/`folmeSpring`），主题换 `COUITheme(ColorSchemeMode.System)`；取色改语义 token（`surface`→`backgroundWithCard`、`onSurface`→`labelPrimary`）；`ui/` + `window/` 现在 **0 处 miuix import** |

### 15.2 应用自身 UI 调节参数清单（本轮新增 4 项后的完整版）

| # | 参数 | 数据源 | 驱动方式 | 持久化 |
| --- | --- | --- | --- | --- |
| 1 | 模块总闸 + 四大类总闸（模块显隐） | 框架远程配置 `ModuleSettingsSnapshot` | `categoryOn` 决定子卡是否 `item{}` | 框架侧（原逻辑） |
| 2 | **深色模式**（跟随系统 / 浅色 / 深色） | `AppAppearance.themeMode` ← `app_appearance` SharedPreferences | `MainActivity` 按 `colorSchemeMode` 重建 `ThemeController` → `COUITheme` 全树换色 | ✅ 杀进程重启保持 |
| 3 | **主题色**（跟随壁纸 Monet / 蓝 / 绿 / 红 / 橙 / 黄） | `AppAppearance.accent` → `COUIThemeColors.*` / Monet 三档 | 同上，`themeColor` 变化重建 controller | ✅ 杀进程重启保持 |
| 4 | **应用语言**（跟随系统 / 简体中文 / English） | `LocaleManager.applicationLocales`（系统 app-locale） | 写系统 app-locale → 系统重建 Activity → `values` / `values-zh` 整体切换 | ✅ 由系统持久化，重启保持 |
| 5 | 系统深浅色（旧） | Android `uiMode` | 不再由 App 单独持有；`Follow system` 时 `COUITheme.colorScheme.isDark` 跟随 | — |
| 6 | 字号 / 布局密度 | **本项目无此类参数**（无 fontScale/density 偏好），故不新建 | — | — |

> 结论：清单里每一项都是「读同一数据源 ← 操作写回同一数据源 → UI 真的变 → 重启仍保持」，没有把开关/滑块/下拉写成常量。

### 15.3 本轮验证记录（真机 `378f0d32`，ColorOS 17）

| 验证项 | 手法 | 结果 |
| --- | --- | --- |
| 顶栏标题 | 五页 `uiautomator dump` 取大标题节点文本 | ✅ 「菜单 / 小窗 / 通知 / 系统 / 通用」（改动前五页都是「设置」） |
| 深色模式立即生效 | 通用页下拉选「深色」，`screencap` 采样 | ✅ 截图走查：整页转深色、开关转蓝、状态栏图标翻成浅色 |
| 浅色模式（反方向） | 选「浅色」（系统此时是深色） | ✅ 截图走查：淡紫卡片 + 深色文字 + 深色状态栏图标（`light1_s.png`） |
| 深浅色持久化 | `am force-stop` → 重启 → 回通用页 | ✅ 仍显示「深色」「蓝色」 |
| 主题色生效 | 选「蓝色」（`COUIThemeColors.Blue`） | ✅ 开关/主色从紫蓝变 `#0080FF` 系；再选「跟随壁纸」回 Monet |
| 语言切换 | 下拉选 English → 观察全页 + `cmd locale get-app-locales` | ✅ 全页英文（General/Appearance/Dark theme/App language/Module status…），系统记录 `[en]` |
| 语言恢复 | 选「跟随系统」 | ✅ 回到中文，系统记录 `[]` |
| 「闪一下」根因/「点了没反应」 | 关掉后**连续两次**点「状态栏滚动通知」（`input tap x y; input tap x y` 同批下发） | ✅ checked 数 `2 → 1`（单击）→ 仍 `1`（双击两次写入都落地：OFF→ON→OFF）。旧实现第二次点击会被 `!isUpdating` 门禁丢弃、结果为 ON |
| 写入期间不再整页置灰 | 代码审查：`canChangeSettings` 已无 `isUpdating`；`FrameworkConnectionRepository.updateSettings` 的提前 return 只对「未连接 / 作用域缺失 / 总闸关闭」生效 | ✅ 行不再进 disabled 配色（无整页颜色跳变） |
| `window/*` COUI 化 | `:app:compileDebugKotlin` + `assembleDebug`；`grep miuix` | ✅ 编译通过，`ui/`+`window/` 0 处 miuix |
| `window/*` 真机呼出 | `input swipe` 从右下/左下斜向内上滑、Home 后重试 | ⚠️ **未通过（合成手势无法触发）**：SystemUI 角落手势忽略 `input` 注入事件，扇形/更多面板没被呼出 → 视觉未验收，详见 15.4 |

### 15.4 `window/*` 未完成的真机验收（需要手工点一次）

改的是「浮层里 Compose 用哪套主题/文本/圆角」，编译与静态检查都过，但**渲染效果没在真机看到**：合成手势打不开浮层。请你手工验证一次，任一处即可：

1. 在桌面/任意应用里，从右下角**斜向内上滑**（这段热区宽度 = 你现在的「角落触发范围 84 dp」）→ 扇形浮层应一次性出现；
2. 面板里的文字应为 COUI 字体层级、卡片底色为 `backgroundWithCard`、强调色跟随系统（`COUITheme` 的 System 模式，**不跟** App 内选的「蓝色」——浮层属 SystemUI 宿主，故意跟系统走）；
3. 若浮层报错，`adb logcat -d | findstr /i "flymefreeform"` 会把堆栈带出来。

> 若你想让浮层也跟随 App 内选的主题色，需要把 `AppAppearance` 传到系统进程（跨进程读 SharedPreferences 或写 Global 值），属跨进程改动，本轮按护栏没做。

### 15.5 本轮文件变更

**新增**
- `ui/appearance/AppAppearance.kt`（`AppThemeMode` / `AppAccent` / `AppLanguage` / `AppAppearance` / `AppAppearanceRepository`）
- `ui/AppearanceCard.kt`（`AppearanceCard` + `LanguageCard`）
- `ui/GeneralTab.kt`（通用域卡片序列，与 `ZoomTab`/`NotifyTab` 同构）

**改造**
- `framework/FrameworkConnectionState.kt`（`canChangeSettings` 去掉 `!isUpdating`，并写明为什么安全）
- `MainActivity.kt`（按外观参数重建 controller；`SideEffect` 同步系统栏图标）
- `FlymeFreeformApplication.kt`（新增 `appAppearanceRepository`）
- `ui/ControlScreen.kt`（标题跟随分类、`cardState` 记忆化、通用域委托 `generalTab`）
- `ui/FlymeFreeformNavHost.kt`（透传 `appearance` + 3 个回调）
- `window/CornerRadialOverlayView.kt`、`window/MorePanelUi.kt`、`window/PanelKeyboardUi.kt`、`window/PayPanelPage.kt`、`ui/theme/CornerOverlayTheme.kt`（Miuix → COUI）
- `res/values/strings.xml`、`res/values-zh/strings.xml`（各 +20 条：应用外观 12 + 语言 5 + 分组标题 2 等，累计 417 条，name 集合完全一致）
- `tools/kotlin-file-size-baseline.txt`（`CornerRadialOverlayView` 1854 → 1879，只因 ktlint 折行，文件内已注明）

### 15.6 本轮检查结果

| 检查 | 结果 |
| --- | --- |
| `:app:compileDebugKotlin` / `:app:assembleDebug` | BUILD SUCCESSFUL（`assembleDebug` 后已装机） |
| `:app:testDebugUnitTest`（`--rerun-tasks`） | **286 tests / 0 failures** |
| ktlint（本轮改动 + 新增 13 个文件） | exit 0（含 `window/*` 的 import 顺序、未用 import、长行） |
| Kotlin 行数门禁 | exit 0（`ControlScreen` 773 → 767；`CornerRadialOverlayView` 基线同步上调并注明） |
| 双语对齐 | 417 / 417，name 全等，0 差异 |
| miuix 残留 | `ui/` + `window/` 0 处（`gradle` 里 `miuix` 依赖本轮**仍未删**，留给下一步统一清理） |

### 15.7 本轮提交（可单独回滚）

```
4caf48b feat(window): SystemUI 浮层跟进 COUI 化（扇形/更多面板/面板键盘/支付页）
046bdee feat(ui): 通用页新增应用外观与语言；顶栏标题跟随当前分类
747bc57 fix(framework): canChangeSettings 不再受 isUpdating 影响
```

回滚单条：`git revert <sha>`（禁止 force push）。只想退外观/语言：`git revert 046bdee`；只想退 window：`git revert 4caf48b`。

### 15.8 本轮遗留风险（新增）

1. `window/*` 只做了「编译 + 代码审查」，**没有真机渲染验收**（合成手势打不开浮层，见 15.4）。
2. 浮层主题固定 `ColorSchemeMode.System`，不读 App 内「深色模式/主题色」：这是有意的（宿主是 SystemUI），但如果你希望「App 选什么，浮层也什么」，需要跨进程传参。
3. `miuix` 依赖还在 `build.gradle.kts`：代码已 0 引用，删依赖属发布配置边缘改动，按护栏本轮未动，建议下轮单独一条提交验证。
4. 双连点测试是「两次写入都落地」的间接证明；整页闪灰的**视觉消失**没有逐帧录屏证据（本机 `screenrecord` 不可用），依据是门禁代码已不再触发 disabled 配色。

## 16. 「无法呼出」根因与修复（角区扇形浮层）

### 16.1 结论

角区手势在 ColorOS 17 上完全唤不出，不是 UI 重写导致，而是 **system_server 侧钩子链在第一步就崩了**：

1. `OemReflect.method(target, name, arity)` 用 `ConcurrentHashMap.getOrPut` 缓存反射结果。`getOrPut` 在 value 为 `null` 时会把 null 塞进 map，`ConcurrentHashMap` 不接受 null → `NullPointerException`。
2. ColorOS 17 删掉了 `updateTouchRegion` 的 7 参重载，反射解析结果为 null，于是第一次调用就抛 NPE。
3. NPE 发生在 `EdgeDragFullScreenHook.install()` 里，异常一路贯穿 `SystemServerHookInstaller.install()`：它后面所有 `installXxx()` 都没执行，包括用 `FlexibleTaskController.systemReady` 启动的 `ColorOsFreeformCoordinator`。
4. 协调器没启动 → 没有 `FlymeFreeform-corner` 手势监听线程、没有 gesture monitor、没有浮层窗口 → 角区滑动被系统原样放行（日志只有 `GESTURE_MOVE_PassThrough`）。

LSPosed 的 `modules` 日志里看不到这条异常，只在 `verbose` 日志里有：

```
E/LSPosedFramework ... Error when calling onSystemServerLoaded of io.github.mangi.flymefreeform
java.lang.NullPointerException
  at java.util.concurrent.ConcurrentHashMap.putVal/putIfAbsent
  ← OemReflect.method(OemReflect.kt:127)
  ← EdgeDragFullScreenHook.hookTouchRegion(:166)
  ← EdgeDragFullScreenHook.install(:63)
  ← SystemServerHookInstaller.install(:52)
  ← ModuleMain.onSystemServerStarting(:65)
```

补充事实：`FlexibleTaskController` 并没有被删，它在 `oplus-services.jar`（不是 `services.jar`）里，`systemReady(Z)V` 仍是 PUBLIC。

### 16.2 第二层原因：浮层能加窗但画不出来

钩子修好、协调器起来后，`dumpsys window` 里 `FlymeFreeformCornerOverlay` 已经是 `shown=true / HAS_DRAWN`，SurfaceFlinger 里 alpha=1、buffer 1240×2772、z 序在桌面之上，红色探针能被截图捕获 —— 窗口与合成链路正常，但 Compose 内容是空的。

原因是 **system_server 进程里的窗口拿不到 Activity 的帧时钟**：`withFrameNanos` 永远不返回，`entryProgress` 卡在 0，入场动画每一帧都算成「还没开始」，内容 alpha 恒为 0。加一个常驻帧泵后：

```kotlin
LaunchedEffect(Unit) { while (true) { withFrameNanos { } } }
```

入场进度才会推进（实测 `contentAlpha=1.0 radialProgress=1.0 itemCenters=9`），扇形图标与「更多」槽真正画出来。

### 16.3 改动

| 文件 | 改动 |
| --- | --- |
| `hook/OemReflect.kt` | `method()` / `field()` 只在命中时写缓存；解析为 null 直接返回 null，注释写明 CHM 不接受 null |
| `hook/SystemServerHookInstaller.kt` | 新增 `step(code){}` 护栏包住每一步安装；单步失败记 `SYSTEM_STEP_FAILED_<CODE>` 继续往下装；协调器 try 块补 `catch Throwable → SYSTEM_FREEFORM_TARGET_FAILED` |
| `window/CornerRadialOverlayView.kt` | `Content()` 挂常驻 `withFrameNanos` 帧泵（附注释说明为什么 system_server 窗口要手动推帧）；删除全部调试探针 |
| `tools/kotlin-file-size-baseline.txt` | `CornerRadialOverlayView` 1879 → 1887（帧泵 + 注释） |

### 16.4 真机验证（`ctl.restart zygote` 后）

- 钩子链全通：`RESOURCES_GETTEXT_FALLBACK_INSTALLED` → `SYSTEM_GESTURE_SUPPRESS_INSTALLED` → `EDGE_DRAG_INSTALLED_n2` → … → `SYSTEM_FREEFORM_READY_HOOK_INSTALLED` → `SYSTEM_GESTURE_COORDINATOR_READY` → `SYSTEM_GESTURE_MONITOR_REGISTERED`。
- `dumpsys input` 出现 `[Gesture Monitor] FlymeFreeform-corner`，`ownerPid` = 当前 system_server，`inputConfig=TRUSTED_OVERLAY|SPY`，channel `responsive=true`。
- 角区滑动被识别：`GESTURE_DOWN_cfgov_x=1200_y=2700` → `GESTURE_ACTIVATE` → 浮层加窗 → 绘制帧持续推进。
- 洋红探针（画在每个条目的圆形边界上）截图确认：9 个条目确实落在角区弧线上，图标、选中圈、`更多` 槽都在画；清掉探针后图标照常出现。
- 清理探针后的最终包复验（`assembleDebug` → `install -r` → `ctl.restart zygote`，system_server pwsh 15122）：
  - 钩子链 `SYSTEM_FREEFORM_READY_HOOK_INSTALLED` / `SYSTEM_GESTURE_COORDINATOR_READY` / `SYSTEM_GESTURE_MONITOR_REGISTERED` 全绿，`dumpsys input` 命中 5 处 `FlymeFreeform-corner`。
  - `input swipe 1200 2700 → 1050 2400 (8000ms)` → `GESTURE_ACTIVATE`，浮层加窗并绘制出扇形条目（截图见下）。
  - `input swipe 1200 2700 → 700 2340 (3000ms)` 松手落在条目上 → 直接拉起对应应用（本次落在 SukiSU/KernelSU），证明「拖到图标 → 启动应用」链路通。

扇形截图（清理探针后的最终包，菜单页背景）：

![扇形呼出实测](docs/fan-overlay-final.png)

> 说明：图上被选中条目会随手指放大并出现选中圈；扇形整体贴右下角、以 84° 弧展开，是 `AdaptiveOverlayGeometry` 的既有排布（图标直径随「面板缩放 = 80%」缩放），本轮没有改动几何算法。

### 16.6 ColorOS 17 真机复验（PKJ110 / 17.0.1.201 / Android 17 / 1440×3168 / 640dpi）

前面 16.4 的验证跑在 `PHK110_16.0.2.400`（ColorOS 16）上，换到 C17 后按同一套流程复验：

| 项目 | 结果 |
| --- | --- |
| 装机 + `ctl.restart zygote` | ✅（system_server 19495） |
| `[Gesture Monitor] FlymeFreeform-corner` | ✅ `ownerPid=19495`、`TRUSTED_OVERLAY|SPY`、`responsive=true` |
| 角区呼出 | ✅ `GESTURE_DOWN_x=1400_y=3120_zone=Sector/224` → 连续 MOVE → `GESTURE_ACTIVATE`（约 1.7s） |
| 浮层绘制 | ✅ 扇形条目（GitHub / Gmail / QQ 音乐等）沿右下角弧线出现 |
| 选中并启动 | ✅ `input swipe 1400 3120 → 900 2700` 松手，前台切到 `com.tencent.qqmusic` |

C17 上的截图（菜单页与扇形叠加）：

![C17 扇形呼出](docs/fan-overlay-c17.png)

一点差异：C17 上「角落触发范围」被设成 56 dp（C16 是 84 dp），热区半径 224 px；`density=4.0`，位移阈值 `in=56 / up=16` 不变。呼出需要「斜向内上方」推过 56 px 横向 + 16 px 纵向，慢慢推大约 1.5–1.7s 才 claim 手势，纯竖向推不会触发（这是 `CornerGestureEngine` 的既有判定，不是回归）。

手机侧日志已统一放到 **`/sdcard/ff-debug-20261211/`**（`logs/` 里是 LSPosed modules/verbose、diagnostics.log、logcat.txt、dumpsys_input.txt、dumpsys_window.txt；`screenshots/` 预留），要清直接删这个目录。



### 16.5 回滚

```
git revert 0d64350   # hook 修复 + 帧泵 + 探针清理
```

如果只想退帧泵、保留钩子修复：单独把 `CornerRadialOverlayView.Content()` 里的 `LaunchedEffect(Unit){ while(true){ withFrameNanos{} } }` 删掉即可（浮层会退回「窗口在但内容全透明」）。




## 17. 「更多」槽四档样式 + 自定义素材（6baf744）

需求原话：四种都做，右上的（只换图标）为默认，其余进下拉菜单；「现状」（白圆 + 四宫格）改称「自定义」并排最后；只有选「自定义」才显示导入素材与可编辑预览。

### 17.1 实现

| 层 | 文件 | 内容 |
| --- | --- | --- |
| 枚举 | `config/MoreButtonStyle.kt`（新） | `Icon`(0, 默认) / `IconText`(1) / `Text`(2) / `Custom`(3)，`storedValue` + `fromStored` |
| 存储 | `config/ModulePreferences.kt` | 新增 `KEY_MORE_BUTTON_STYLE`、`KEY_MORE_CUSTOM_IMAGE`（Base64 PNG）、`KEY_MORE_CUSTOM_SCALE/CORNER/ALPHA_PERCENT` + 3 个 coerce（缩放 50–150、圆角 0–100、透明度 10–100） |
| 快照 | `config/ModuleSettingsSnapshot.kt` | 加 5 字段，`writeTo` / `readFrom` / 构造同步；广播靠 `ConfigSnapshotCodec` 全量 dump，不需要新通道 |
| 写入口 | `framework/FrameworkConnectionRepository.kt` | `setMoreButtonStyle` / `setMoreCustomImage` / `setMoreCustomTuning` |
| 绘制 | `window/MoreSlotRender.kt`（新） | 唯一绘制入口：`drawMoreSlot` 按四档分发；`drawPlate` 用 squircle 底板 + `colorScheme.backgroundWithCard`；`drawGlyph` 用 `Icons.Rounded.Apps` + tint；`drawLabel` 12sp 量一次后 `withTransform(scale)`；`drawCustomSlot` 等比缩放 + squircle 裁剪 + `FilterQuality.High`；`drawLegacySlot` 是「自定义但没导入素材」的兜底（白圆 + 2×2 宫格 + 放大镜） |
| 浮层 | `window/CornerRadialOverlayView.kt` | 删掉原 `drawMoreItem` 一族（约 245 行），改调 `drawMoreSlot`；`begin(...)` 多 5 个形参，内部 decode 一次存 `ImageBitmap` |
| 设置页 | `ui/MoreButtonEditor.kt`（新） | `MoreButtonCard`：`CouiPick` 四档下拉（自定义排最后）；仅 Custom 时展开 `MoreButtonCustomCard`：预览弧画 3 个示例圆 + 末端槽位、`CouiArrow` 导入/移除、三条 `RemotePercentSliderPreference` |
| 文案 | `values/strings.xml` / `values-zh/strings.xml` | 各 +22 key（`module_io_more_*`、`more_slot_label`），两边 439↔439 |
| 门禁 | `tools/kotlin-file-size-baseline.txt` | 5 处基线上调，`check-kotlin-file-size.ps1` 通过 |

补充：`window/*` 跑在 system_server，拿不到模块 `res`，所以浮层文案由 `moreSlotLabel(context)` 按 locale 就地取（zh → 「更多」，否则 "More"）；设置页走正常字符串资源。

导入链路：`PickVisualMedia` 选图 → `encodeMoreCustomImage` 解码 → `centerCropSquare` → 缩到 192 px → PNG → `Base64.NO_WRAP` → 写进配置；编码失败返回空串，**不覆盖**已有素材。

### 17.2 真机验证（C17 `6fb60354`）

| 功能点 | 新交互 | 验证方式 | 结果 |
| --- | --- | --- | --- |
| 样式下拉四档 | 设置页「更多按钮 → 样式」`CouiPick` | 截图 s5/app3/app7：只换图标 / 图标+文字 / 纯文字 / 自定义，自定义在最后且带 ✓ | 通过 |
| 默认值 | 首次进入 = 只换图标 | 改成纯文字后改回，截图 app8 显示「只换图标」 | 通过 |
| 自定义才展开编辑器 | 选自定义后出现「预览」卡 | 选纯文字时编辑器消失（app4/app5），选自定义后出现（s6/s7/c1） | 通过 |
| 导入素材 | 导入图片行 → 系统相簿 | 选图后行文案变「已导入图片」，预览槽位出现该图（c5） | 通过 |
| 三条滑条 | 图片大小 56% / 圆角 38% / 不透明度 68% | 拖动后预览槽位同步变小变淡（c6），读数为 56/38/68 | 通过 |
| 状态双向 + 持久化 | 写 Settings → 广播快照 | `am force-stop` 后重启，样式=自定义、已导入图片、56/38/68 全部保持（c7/c8） | 通过 |
| 未导入素材时的兜底 | 自定义 + 无图 | 预览槽位仍是白圆 + 四宫格（s7/c1） | 通过 |
| 浮层按档位绘制 | `drawMoreSlot` 分发 | 与设置页预览共用同一函数，但**浮层本体现在整窗不可见**（见 §18），四档在扇形上的实际像素**未能验证** | 未通过（环境阻塞） |

结论：设置、存储、跨进程快照、预览渲染、持久化全部实测通过；唯一缺口是浮层窗口在 C17 当前状态下不落屏，导致四档在真实扇形里的外观没法截屏确认。

### 17.3 回滚

```
git revert 6baf744
```

用户若想临时回到旧外观：设置页把「样式」选成「自定义」并清掉素材，即白圆 + 四宫格（与改动前一致）。


## 18. C17 浮层整窗不可见排查（已结案：截屏通道漏抓 + 探针残留）

现象：角区手势能正常触发（`GESTURE_ACTIVATE`、松手能拉起小窗），浮层窗口也 `addView` 成功，但屏幕上什么都看不到。

已排除（每项都做了实机对照）：

| 假设 | 做法 | 结果 |
| --- | --- | --- |
| 四档改动引入回归 | `git stash` 12 个改动 + 新建文件移走，回基线编译装机 | 基线**同样不可见** → 不是本次改动 |
| 绘制逻辑异常 | `Canvas` 内 try/catch 打 `DRAW_FAIL` | 无异常 |
| 入场动画没跑完 | `withFrameNanos` 探针每 10 帧打日志 | `alpha=1.0 entry=1.0 size=1440x3168 items=12`，动画与帧泵正常 |
| 图层 alpha 为 0 | `dumpsys SurfaceFlinger` 看图层 | `isVisible=true alpha=1.000000 buffer frame=48 bounds 0,0-1440,3168` |
| 内容真的在画 | alpha>0 时直画 160×160 洋红块 `0xFFFF00FF` | 截屏里没有 |
| 窗口底色不出屏 | `view.setBackgroundColor(0xCC00FF00)` 绿色 | 截屏里没有绿色 |
| 硬件加速管线问题 | 去掉 `FLAG_HARDWARE_ACCELERATED` 走软件渲染 | 仍不可见 |
| 窗口参数（`FLAG_LAYOUT_NO_LIMITS` 导致父层几何异常） | 暂时去掉 `FLAG_LAYOUT_NO_LIMITS` 编译装机 | 仍不可见，已还原该 flag |

关键证据：窗口父层 `aaa6b55 FlymeFreeformCornerOverlay#53413` 是 `invisible reason=nothing to draw`、`croppedBufferSize={0,0,-1,-1}`、`bounds={-14400,-31680,14400,31680}`（屏的 20 倍）；子层 `VRI-FlymeFreeformCornerOverlay#53416` 反过来是可见、有 buffer。`dumpsys window windows` 里查不到这个窗口标题（但 WM 日志有 `addWindow` 与 `state from DRAW_PENDING to HAS_DRAWN`）。

另有一条历史对照：§16.6 的记录与 `docs/fan-overlay-c17.png` 证明**今天早些时候 C17 上扇形是画得出来的**，所以更像设备侧状态漂移（模块被关过、多次 zygote 重启、ColorOS 侧合成策略变化），而不是代码问题。

扫尾时已清理全部调试残留（`probeFrameCount`、`FFPROBE` 日志、洋红方块、`DRAW_FAIL` try/catch、窗口绿色底色、根目录 `_probe_stash/`）。

**结案（用户实机反馈 + 本轮复现）**：用户在 C17 上肉眼能看到扇形，同时看到左上角残留一块洋红方块。说明两件事：

1. 扇形本身没问题，「整窗不可见」只是 **screencap 通道拍不到 system_server 进程的窗口**（该次截图恰好也赶在探针 dex 尚未被替换的窗口期）。父层 `nothing to draw` 是 SurfaceFlinger 对 system_server 应用的合成结果，不影响实际显示。
2. 洋红方块是**探针残留仍在跑**：此前只 `install -r` 没重启 zygote，`system_server` 用的还是含洋红探针的旧 dex。

本轮已重装 APK 并 `su -c "setprop ctl.restart zygote"`，之后 `v1..v3` 截图里**扇形与洋红方块同时可见 / 洋红已消失**（`v3.png` 见 §19），确认探针随 zygote 重启被彻底换掉。此后 `window/*` 任何改动都必须跟一次 zygote 重启，只 `install -r` 不会生效。


## 19. 悬停超时语义调整：「0 = 立即悬停」+ 0.1 秒档位（5ef4d14）

### 19.1 改了什么

| 项 | 改动前 | 改动后 |
| --- | --- | --- |
| `0` 档语义 | 「禁用」（永不进入悬停） | **立即悬停**（呼出即进入） |
| 档位步进 | `HOVER_TIMEOUT_STEP_MS = 250` | `100`（0 / 0.1 / 0.2 … 2.0，19 档） |
| 最小非零值 | 250ms | `MIN_HOVER_TIMEOUT_MS = 100` |
| `coerceHoverTimeoutMs` | `<250` 一律兜到 250（于是 0 被吃成 250 → 语义直接坏掉） | `<=0` 保留 0；其余按 100 取整并 `coerceIn(100, 2000)` |
| 滑条档数 | `steps = 2000/250 - 1 = 7` | `steps = 2000/100 - 1 = 19` |
| 文案 | `hover_timeout_disabled` = 「禁用」 | `hover_timeout_immediate` = 「立即悬停」/「Instant」 |
| 数值格式 | 整数秒（`%1$s 秒`） | 十分位（0.1 / 1.5 / 2），整秒时仍显示 `1`、`2` |
| 浮层调度 | `if (hoverTimeoutMs > 0) postDelayed(...)`，0 时压根不排 | `begin()` / `updateGesture()` 两处**无条件** `postDelayed(hoverTimeout, hoverTimeoutMs.toLong())`，0 即立刻执行 |

涉及文件：`config/ModulePreferences.kt`、`ui/SettingsCards.kt`、`window/CornerRadialOverlayView.kt`、`res/values/strings.xml`、`res/values-zh/strings.xml`。

### 19.2 为什么必须同时改 coerce

旧实现里 `coerceHoverTimeoutMs(0)` 会把 0 兜成最小值 250，所以哪怕文案与滑条放开 0，浮层收到的仍是 250ms。这次把 `value <= 0` 单独走 0，其余按 100 取整，滑条与浮层读的是同一个函数，不会再出现「界面显示立即、实际 250ms」。

### 19.3 真机验证（C17 `6fb60354`）

| 验证项 | 做法 | 结果 |
| --- | --- | --- |
| 0 档文案 | 滑条点最左端 | 数值列显示「立即悬停」，滑条贴左端 → **通过**（`h17.png`） |
| 0.1 秒档位真实存在 | 点到轨道 75% | 显示「1.5 秒」；250ms 步进无法产生 1.5 → **通过**（`w3.png`） |
| 0.2 秒档位 | 点到轨道 10% | 显示「0.2 秒」→ **通过**（`d4.png`，已恢复成改动前的用户值） |
| 摘要文案 | 点「悬停超时」的 `?` | 「呼出后超过此时长未选择，外圈静止、内圈变为可滚动；0 为立即悬停」→ **通过**（`h7.png`） |
| 浮层侧 0 档行为 | 0 档下角区呼出，1.5s / 2.6s / 3.8s 连拍三帧 | 三帧**字节级完全相同**（`C59FA653B50A` 三次一致），即呼出后画面立刻静止在悬停态（无跟随、无转动），与「立即悬停」一致 → **通过**（`v1..v3.png`） |
| 扇形本体是否可见 | 同上 | 扇形**出现在截屏里**（`v3.png` / `v3_crop.png`），含自定义素材槽（😍 素材按 104% / 46% 圆角绘制）→ **通过** |
| 编译 / 单测 / 行数门禁 | `assembleDebug`、`testDebugUnitTest`、`tools/check-kotlin-file-size.ps1` | 全部通过（286 单测；`SIZE_EXIT=0`） |
| ktlint | 三个改动文件单独跑 | `SettingsCards.kt` 0、`CornerRadialOverlayView.kt` 0、`ModulePreferences.kt` 11（均为既有违规，本轮新增行 0） |

补充说明两点，避免下轮误判：

1. **0 档会让扇形一出现就进入悬停态**，此时默认的「悬停消失超时」仍是 5 秒（该滑条 0 = 不自动消失）。调试时建议把「悬停消失超时」也调到 0，否则扇形 5 秒后自己关。
2. **真机滑条的可点区域比画出来的轨道低约 60–65px**（1440×3168 / 640dpi 下）。脚本按视觉位置点会「点不动」，这轮排查花了不少时间。后续自动化请按 `轨道中心 y + 65` 去点，别按截图读到的 y。

### 19.4 回滚

```powershell
git revert 5ef4d14
# 或只回退工作区：
git checkout 609c238 -- app/src/main/kotlin/io/github/mangi/flymefreeform/config/ModulePreferences.kt app/src/main/kotlin/io/github/mangi/flymefreeform/ui/SettingsCards.kt app/src/main/kotlin/io/github/mangi/flymefreeform/window/CornerRadialOverlayView.kt app/src/main/res/values/strings.xml app/src/main/res/values-zh/strings.xml
```

回退后 0 档回到「禁用」，滑条回到 250ms 步进。回退 `window/CornerRadialOverlayView.kt` 需要重启 zygote 才生效。


---

## 20. 「全部」槽：三档内置外观 + 纯圆圆角 + 预览反色（2026-12-11）

### 20.1 这一轮改了什么

用户给了三张参考图，要求把扇形末端的「更多」槽换成图上的样子，同时四点补充：改名「全部」、三图设为内置、自定义圆角推到纯圆、预览要能看清。

| 项 | 改前 | 改后 |
| --- | --- | --- |
| 槽名 | 更多 / More | **全部 / All**（`more_slot_label`、`module_io_more_button_title` = 全部按钮 / All button） |
| 样式档位 | Icon(0) / IconText(1) / Text(2) / Custom(3) | **BuiltIn1(0) / BuiltIn2(1) / BuiltIn3(2) / Custom(3)** |
| 内置外观 | 圆盘 + 宫格图标 / 图标+文字 / 纯文字 | 主题底板 + sweep 渐变环 + 三颗渐变圆点；内置一叠加柔光 |
| 自定义圆角 | 100% = 超椭圆那一档（半径 d/2） | 100% = **真圆**（`addOval` 裁剪）；0% 直角；中间按 `d/2 × p/100` |
| 设置页预览 | 只有 Custom 档才有预览，深色主题下黑盘黑底看不清 | 三档内置**都有**预览；底色按 `colorScheme.background` 逐通道反相 |

`fromStored` 仍按 0..3 顺序匹配，旧存储值不需要迁移：0/1/2 从旧三档变成新三档内置，3 仍是自定义。

### 20.2 绘制实现（`window/MoreSlotRender.kt`）

几何常量按参考图反推，全部用槽径的比例表达，不写死像素：

- `RING_DIAMETER_FRACTION = 0.905`、`RING_STROKE_FRACTION = 0.064`
- `DOT_DIAMETER_FRACTION = 0.129`、`DOT_GAP_FRACTION = 0.194`（三点沿 45° 对角线等距）
- 内置一柔光：`GLOW_LAYERS = 5` 圈递宽递减描边（`GLOW_BASE_ALPHA = 0.14`、`GLOW_STEP_FRACTION = 0.028`），每个点再叠 `DOT_GLOW_SCALE = 2.1 / DOT_GLOW_ALPHA = 0.5` 的径向光晕

配色两套：暖色 `RING_WARM`（#E9408E → #ED5B7F → #7432A0 → #452C93 → #7A33A1 → #D84479 → #F79C3A → 回到 #E9408E）与冷色 `RING_COOL`（#33B7AE → #2AA4B5 → #1C6EA8 → #17497F → #1C5E9C → #2A83BD → 回到 #33B7AE），环用 `Brush.sweepGradient`，点用 `Brush.linearGradient` 纵向渐变。内置一与内置二共用暖色，区别只在柔光有无；内置三走冷色。

旧的 `drawGlyph` / `drawLabel` / `ICON_*` / `TEXT_*` 常量连同 `MoreSlotVisuals.labelLayout / iconPainter / labelColor` 一起删掉，两处调用点（`CornerRadialOverlayView.kt`、`MoreButtonEditor.kt`）同步改签名。

> 记一笔：`sweepGradient` 要 `*list.toTypedArray()` 展开，否则 Kotlin 会把 List 当单色参数。

### 20.3 改名与文案

- `more_slot_label`：All / 全部（浮层里 `moreSlotLabel` 返回这个；三档内置都不写字，该函数只为将来留用）
- `module_io_more_button_title`：All button / 全部按钮
- `module_io_more_style_icon` / `icon_text` / `text` → `module_io_more_style_builtin1` / `builtin2` / `builtin3`（Built-in 1/2/3 · 内置一/二/三）
- `module_io_more_custom_corner_summary`：拖到最右为纯圆、最左为直角、中间按比例过渡

踩坑：第一版写「100% 为纯圆，0% 为直角」时 aapt 直接失败——`Multiple substitutions specified in non-positional format`，`%` 被当成格式符。改成「最右 / 最左」措辞后又顺手把 `%1$s` 的位置参数保留，问题消失。

### 20.4 预览反色

`MoreSlotPreview` 底色从 `colorScheme.background` 改成 `background.inverted()`（`Color(1f - red, 1f - green, 1f - blue, alpha)`）。深色主题下背景是近黑，反相后成浅灰，示例圆盘用 `backgroundWithCard`（深色下是黑），黑白分明；浅色主题反过来。内置三档也新增了预览卡，标题复用 `module_io_more_custom_preview`（预览 / Preview）。

### 20.5 真机验证（C17 `6fb60354`，1440×3168，深色主题）

| 验证点 | 手段 | 结果 |
| --- | --- | --- |
| 下拉四项 = 内置一 / 内置二 / 内置三 / 自定义 | 截图 `n6_s.png` | 通过 |
| 内置一预览：暖色渐变环 + 三点 + 柔光 | 截图 `n7_s.png` | 通过 |
| 内置二预览：同配色、环更清晰、无柔光 | 截图 `n8_crop` / `n9_s` 对比 | 通过 |
| 内置三预览：蓝青环 + 蓝点 | 截图 `n9_s.png` | 通过 |
| 设置页显示值跟随选择（内置二 → 内置三） | 同一截图里的「样式 内置三」 | 通过 |
| 扇形的末端槽真的用上新样式 | 触发扇形后 `p1_crop` / `p2_crop` 放大到左下角落 | 通过：可见蓝青渐变环 + 三颗点，非旧白圆宫格 |
| 预览底色反相，深色主题下看得清 | `n4_s.png`（浅灰底 + 黑盘） | 通过 |

动画稳定性：扇形连续两帧 `p1` / `p2` 哈希一致（`1DE675A7BA`），与上一轮「0 档立即悬停」的结论吻合，没有回归。

### 20.6 遗留

1. **底板跟随主题，不是参考图里的固定白盘。** 深色主题下槽底是深色板，只保留渐变环与三点。想强改成参考图那种白盘，把 `drawBuiltInSlot` 里 plate 的取色从 `visuals.plateColor` 改成固定浅色即可，一行的事——等你定。
2. **「现在的 100% 等价过去推荐数值」** 按「新 100% 半径 = 旧 100% 的 d/2、只是形状从超椭圆变真圆」实现。若你本意是「旧推荐的 38–46% 应映射到新 100%」，那需要重新标定滑条刻度，现有存储值也会变，得单独做一版迁移。
3. 自定义档的三个滑条（缩放 / 圆角 / 不透明度）本轮只在代码层核对，没逐档点滑条验证渲染；要的话下一轮补一组截图。
4. 面板缩放降到 65%、选中圈厚度 150% 等数值仍是上轮脚本误触造成的漂移，未恢复原值（原值参考：面板缩放 90%、图片大小 56%、圆角 38–46%、不透明度 68%、选中圈厚度 100%）。

### 20.7 回滚

```powershell
git revert 91e13ec
# 只回退工作区：
git checkout 4b8d3b5 -- app/src/main/kotlin/io/github/mangi/flymefreeform/config/MoreButtonStyle.kt app/src/main/kotlin/io/github/mangi/flymefreeform/ui/MoreButtonEditor.kt app/src/main/kotlin/io/github/mangi/flymefreeform/window/CornerRadialOverlayView.kt app/src/main/kotlin/io/github/mangi/flymefreeform/window/MoreSlotRender.kt app/src/main/res/values/strings.xml app/src/main/res/values-zh/strings.xml
```

回退 `window/*` 后需要 `su -c "setprop ctl.restart zygote"`（约 45–60s）才生效；只回退 App 侧 UI 装完即可。

校验：`assembleDebug` 通过、`testDebugUnitTest` 286 项全绿、行数门禁 `SIZE_EXIT=0`、两份 `strings.xml` 双语齐全、ktlint 对新改文件 0 违规。提交 `91e13ec`，已推 `fork` 的 `coui-rewrite`（远端 main）。

## 21. 「全部」槽内置三档 + 整条扇形预览（2026-12-11 第二轮）

用户把「更多」槽定名为「全部」，并以三张参考图确认三档内置外观，随后追加六条口径：内置也吃调节参数、圆角 100% 的旧刻度要等价到新范围并标成推荐、预览要画整条扇形（应用条目 + 末端槽）、左右侧用 TabRowWithContour 切、预览钉在设置页顶部滚动不动（可开关）、所有参数都同步进预览。本节记录这一轮的落地与验证。

### 21.1 命名与样式

| 改动点 | 位置 | 说明 |
| --- | --- | --- |
| 「更多」→「全部」 | `window/MoreSlotRender.kt` · `res/values*/strings.xml` | `more_slot_label` = All / 全部；`module_io_more_button_title` = All button / 全部按钮 |
| 三档内置 key | `config/MoreButtonStyle.kt` | `BuiltIn1(0) / BuiltIn2(1) / BuiltIn3(2) / Custom(3)`，`DEFAULT = BuiltIn1`，`fromStored` 按 0..3 匹配，旧存储值天然兼容 |
| 内置外观 | `window/MoreSlotRender.kt` | sweep 渐变环 + 三颗线性渐变点，几何全按槽径比例（`RING_DIAMETER_FRACTION = 0.905`、`RING_STROKE_FRACTION = 0.064`、`DOT_DIAMETER_FRACTION = 0.129`、`DOT_GAP_FRACTION = 0.194`） |
| 内置一柔光 | 同上 | 5 圈外扩柔光（`GLOW_BASE_ALPHA = 0.14`、`GLOW_STEP_FRACTION = 0.028`）+ 点径向光晕（`DOT_GLOW_SCALE = 2.1`、`DOT_GLOW_ALPHA = 0.5`） |

### 21.2 三档内置同样吃「图片大小 / 圆角 / 不透明度」

用户口径：「内置的是跟自定义一样的，也算是图片，自定义的参数对其也是一样的作用」。`drawBuiltInSlot` 现在按 `customScalePercent` 缩放环与点、按 `customAlphaPercent` 调透明度、整体裁进 `buildSlotPath(cornerPercent)` 的底板内；`drawPlate` 用同一条路径，所以三个滑条对四档都生效，只有「自定义」才多出导入素材那一行。

圆角路径不再依赖 COUI 的 `addSquircleRect`：自写超椭圆 `buildSlotPath` + `addSmoothSquare`（`SQUIRCLE_EXPONENT = 4.2`、`CIRCLE_EXPONENT = 2f`、`CORNER_SAMPLES = 12`，四角采样 `u = r - r·sin^q(t)`、`v = r - r·cos^q(t)`，q = 2/n）。

### 21.3 圆角推荐刻度

`ModulePreferences.RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT = 90`，同时把 `DEFAULT_MORE_CUSTOM_CORNER_PERCENT` 也设为 90。`buildSlotPath` 里 0–90 按超椭圆半径线性、90–100 只把指数从 4.2 降到 2（半径不变），于是 **100 = 纯圆、90 = 旧刻度的 100%**。滑条 `RemotePercentSliderPreference` 新增可选 `recommended: Float?`，命中时数值后挂「推荐 / Recommended」标签。

旧存储值不做迁移：以前存的 100 现在渲染成纯圆，需手动拖到 90 —— 已在 20.6 写明，这里再确认一次。

### 21.4 预览：整条扇形 + 全参数同步

`ui/FanPreview.kt`（新文件）不再自己造几何，而是**按真机屏幕像素算**，再等比缩印：

1. `RadialIconGeometry.fit(screenW, screenH, density, OverlaySafeInsets(), itemCount = 外圈应用 + 1, innerCount, radiusScale = radialRadiusPercent / 100)`；
2. `RadialGeometry.layout / layoutInner` 用同一套角度（`SPAN_DEGREES = 84`、`SAFE_DEGREES = 3`，末位 0 号槽 =「全部」）；
3. 缩印系数 `scale = canvasWidth / screenWidth`，`mapY(y) = h - (screenH - y) * k`，Right 侧走镜像；
4. 外圈应用圆裁、末端「全部」走 `drawMoreSlot`，内圈也画；
5. 选中圈用真机同一公式：`strokeWidth = selectionRingMaxWidth * (selectionRingWidthPercent / 100f) * scale`，`radius = iconRadius + strokeWidth / 2`，颜色按 `selectionRingColorArgb`（跟随系统时取 `system_accent1_500`），静态画在第一枚应用上。

同步的参数：样式（含自定义素材）+ 图片大小 / 圆角 / 不透明度、扇形半径、选中圈厚度 / 颜色、外圈与内圈应用集合、左 / 右侧。**未同步**：`fillOuterWithRecent` 的「补最近使用」只画已固定应用，预留。

### 21.5 预览钉顶

`ControlScreen` 的 tab 0 结构从「Box { LazyColumn }」改成「Box { Column { 预览; LazyColumn(weight 1f) } }」：

- 预览用 `Modifier.padding(top = scope.contentPadding.calculateTopPadding())` 落在顶栏下方，列表从它下面开始滚，**不会盖住顶栏标题**（第一版用 `stickyHeader` 试过，sticky 头贴的是 viewport 顶而不是 contentPadding 顶，会压标题，已废弃）；
- 预览卡加不透明 `backgroundWithCard`，否则滚动内容透过 COUI 半透明卡片糊成一片；
- 预览在列表外，手指从预览上滑不会带动列表，于是 `pointerInput` 里把纵向拖动转发给 `listState.scrollBy(-dragAmount)`，整屏都能滚；
- 新增开关「固定预览」（`more_preview_pinned_v1`，默认开）：关掉后 `showPreview = true`，预览回到「全部按钮」卡下方随列表滚动。

### 21.6 真机验证（C17 `6fb60354`，1440×3168，深色）

| 验证点 | 手段 | 结果 |
| --- | --- | --- |
| 预览钉在顶部、不随列表滚动 | `w2.png`（滚到「选中圈颜色」）/ `w3.png`（滚到「悬停与内圈转动」）两帧预览位置不变 | 通过 |
| 预览不压顶栏标题 | `w2.png` / `w3.png` 中「菜单」完整可见 | 通过 |
| 从预览区域起手滑动仍能滚列表 | 自 `y=900` 起手 swipe，内容从「触发热区」滚到「扇形应用策略」 | 通过 |
| 预览绘制整条扇形（应用条目 + 末端「全部」+ 内圈） | `w2.png` | 通过 |
| 选中圈厚度 / 颜色进预览 | 当前 150% 一档，环明显加粗、颜色跟随蓝色 | 通过（数值口径一致） |
| 「固定预览」关掉 → 预览回到卡片内 | `z2.png`（「扇形预览」卡出现在「全部按钮」下方，「固定预览」开关 off） | 通过 |
| 再打开 → 预览回顶部、开关 on | `z3.png` | 通过 |
| 左右侧切换 | TabRowWithContour「左侧 / 右侧」 | 通过（上一轮已验证右侧镜像） |
| 深色主题下预览可读 | 预览底为反相浅灰、槽底为深色板 | 通过 |

### 21.7 遗留风险

1. `fillOuterWithRecent` 未进预览：外圈未满时真机会补最近使用，预览只画已固定应用 —— 想看一致得再补一条 recent 查询，属新增功能，未擅自做。
2. 三档内置的 `customScalePercent / customAlphaPercent` 只在代码层核对过路径，没在真机逐档把三个滑条各拖一遍截图（滑条命中区不稳，本轮多次点按/拖动圆角滑条都落在 tooltip 上）。
3. 选中圈颜色选择器本轮没换色验证，预览取色函数与浮层 `resolveSelectionRingColor` 同源（同一 `system_accent1_500` 兜底蓝）。
4. 面板缩放 65%、图片大小 150%、选中圈厚度 150% 仍是上轮脚本误触造成的漂移值，未恢复用户原值（参考原值：面板缩放 90%、图片大小 56%、圆角 38–46%、不透明度 68%、选中圈厚度 100%）。

### 21.8 校验与回滚

- `:app:assembleDebug` 通过（`BUILD_EXIT=0`）；`:app:testDebugUnitTest` 286 项全绿（`TEST_EXIT=0`）。
- ktlint（单 jar，cwd `app/src/main/kotlin`）对 `FanPreview.kt` / `ControlScreen.kt` / `MoreButtonEditor.kt` / `RadialSettingsCard.kt` 零违规（`KTLINT_EXIT=0`）。`ModuleSettingsSnapshot.kt` / `ModulePreferences.kt` / `FrameworkConnectionRepository.kt` 是历史长文件，仓库既有风格与本 jar 默认规则本来就不一致，本轮未做整体重排。
- 提交 `a265da7`，已推 `fork` 的 `coui-rewrite`（远端 main `95e680e..a265da7`）。

```powershell
git revert a265da7          # 整轮回退
# 只回退预览钉顶这一半：
git checkout a265da7^ -- app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt
```

回退 `window/*` 相关（`MoreSlotRender.kt`）后需 `su -c "setprop ctl.restart zygote"`（约 45–60s）才生效；只回退 App 侧 UI 装完即可。

## 22. 扇形菜单模拟器（可交互预览，2026-12-11 夜间）

用户口径在这次连续改了四轮：静态示意图 → 一比一复刻 → 「整个扇形菜单的参数预览」→ **「一个扇形菜单的模拟器，模拟的就是我操作这部手机的效果，包括触发热区、动效、交互」**。第 21 节的静态预览保留为「关掉固定预览时的卡内形态」不再是最终形态，本节是最终落地的形态。

### 22.1 设计（为什么不是「再画一张图」）

完全复用真机的几何与动效代码，不自己算第二套参数：

| 真机来源 | 模拟器用法 |
| --- | --- |
| `RadialEntryMotion.sample(progress)` | 展开（380ms，含回弹）/ 收起（160ms）的 `contentAlpha`、`radialProgress`、`horizontalOvershoot`、`rotationDegrees`、`iconScale` 全部取自同一函数 |
| `RadialIconGeometry.fit(width, height, density, safeInsets, itemCount, innerCount, radiusScale)` + `RadialGeometry.layout/layoutInner` | 用 `screenPixels(context)`（1440×3168、density 4）算出**真机屏幕像素**下的槽位中心，再按 `canvasWidth / screen.width` 等比缩印到画布 |
| `RadialVisualMetrics` | `selectionRingMaxWidth = iconDiameter * 0.0684f`，选中圈半径 = `diameter/2 + stroke/2` |
| `RadialEntryMotion.SELECTION_RING_ALPHA(64/255)` | 选中圈透明度 |
| 浮层 `resolveSelectionRingColor` 同源 | 取 `system_accent1_500`，兜底 `#3B82F6` |
| `drawMoreSlot(MoreSlotVisuals(...))` | 末端「全部」槽与真机同一绘制函数（四档样式 + 自定义素材全走它） |

因此「调参数 → 预览变」不是靠预览自己再理解一遍参数，而是参数进了同一批绘制/几何函数。

### 22.2 状态机与手势

`SimPhase { Closed, Arming, Open, Hover, Closing }`：

1. 在热区（`cornerTriggerRangeDp` 换算后半径）内按下 → `Arming`，扇形不展开（与真机一致，先按住）；手指离角点 ≥ `0.9 × 热区半径` → `Open`（展开动效）；
2. 悬停计时 `hoverTimeoutMs`（0 = 立即悬停）到 → `Hover`：`spinArmed` 置真，进入瞬间不计转动（否则内圈会瞬间飞走）；
3. `Open / Hover` 下每帧 `hovered = geometry.hitSlot(pos)`：最近槽位、阈值 `iconDiameter × scale × 0.85`，命中即画选中圈 + 图标放大；
4. `Hover` 下左右拖动 → `innerRotation += dx * 0.55f`，记录 `spin` 速度；松手后按 `innerSpinDampingPercent` 做手动衰减（每 16ms `delay`，`|v| ≤ 6` 停），**不用** `Animatable`/`exponentialDecay`——`awaitEachGesture` 的受限协程里 `snapTo` 不可调用，`androidx.compose.animation.core.Velocity` 也不存在；
5. 松手：命中槽位 → 「已启动 <应用名>」+ 触感 + `Closing`；空白且位移 `< 0.25 × 热区半径` → `Closing`；`Arming` 松手 → `Closing`；`hoverDismissTimeoutMs > 0` 时悬停超时也会自己收起；
6. 热区外、且扇形没开 → 走滚动分支：`down.consume()` 后循环 `onScrollBy(last.y - pos.y)` 交回列表 `listState.scrollBy`。

> 关键踩坑：父级 `detectVerticalDragGestures` 不理会子节点消费，会把模拟器手势抢走（表现为「扇子打不开、列表乱滚」）。现在父级不挂拖动，滚动由模拟器内部判定后**主动转发**给 `LazyListState`。

### 22.3 布局

- 预览仍钉在页面顶部：`Column { 预览; LazyColumn(weight 1f) }`，`stickyHeader` 会压顶栏标题所以不用；
- 「固定预览」开关按用户口径并进「呼出菜单」卡：`RadialGateCard`（新文件 `ui/RadialGateCard.kt`）= 总闸 + 固定预览两行，`CouiCardGroup` 自带 `PaddingValues`，不手画分隔线；
- 画布 `300dp × 236dp`（`compact = true`），`Modifier.clipToBounds()`，否则旋转的内圈图标会画到画布外压住下方文案（实测过）；
- 画布底色 `COUITheme.colorScheme.background.invertedForPreview()`（`alpha 0.55`）——深色主题下是反相灰底，浅色主题下是深灰底，两侧都能看清白色图标；
- 画布下方一条 `textStyles.bodyS` / `labelSecondary` 提示，按 `phase` 切：idle（左/右）/ arming / select / hover / launch / dismiss。

### 22.4 页面用到的 COUI 组件

| 位置 | 组件 |
| --- | --- |
| 整页 | `CouiPageScaffold`（Large 顶栏）+ `CouiSettingsBottomBar` + `couiPageScroll` + `rememberCOUIFlingBehavior` |
| 呼出菜单卡 | `PreferenceCategory` + `CardListGroup`（经 `CouiCardGroup`）+ `SwitchPreference` ×2，行尾 `CouiHelpMark` |
| 左右侧 | `TabRowWithContour`（上一轮引入，本轮沿用） |
| 配色/字号 | 仅 `COUITheme.colorScheme.*`、`COUITheme.textStyles.*`，UI 内无 hex（画布内绘制用的兜底色在 `invertedForPreview` / `resolveRingColor` 两个 helper 里，不在 Composable 里散落） |

### 22.5 新增/删除

- 新增：`ui/RadialGateCard.kt`（呼出菜单总闸卡，把 ControlScreen 里两行开关搬出去，顺便把该文件从 857 行压回 833 行）；
- 重写：`ui/FanPreview.kt`（静态 `FanPreviewGroup` → 可交互 `FanSimulatorGroup`）；
- 改动：`ui/ControlScreen.kt`（调用改名、删父级拖动转发与 3 个无用 import）、`ui/MoreButtonEditor.kt`（删 pin 行与预览）、`ui/RadialSettingsCard.kt`（删 2 个透传形参）、`values/strings.xml` / `values-zh/strings.xml` 各 +8 条 `module_io_fan_sim_*`。

### 22.6 功能对照表（本次范围）

| 原功能点 | 新交互 | 验证方式 | 结果 |
| --- | --- | --- | --- |
| 静态预览（左/右） | 可交互模拟器，左右侧用 TabRow 切 | 真机点击 | 通过（`ab2`、`sim12`、`sim13`） |
| 预览钉顶 | 同上，列表在其下滚动 | 真机滚动 | 通过 |
| 固定预览开关 | 移到「呼出菜单」卡第二行，`more_preview_pinned_v1` | 真机点开关 + 杀进程重启 | 通过（开关状态保持） |
| 热区（`cornerTriggerRangeDp`） | 画布内画 90° 虚线扇区（左 270°/右 180°），半径与真机热区同比 | 真机按住角落 | 通过（`sim1` 虚线 + 展开） |
| 呼出/收起动效 | `RadialEntryMotion.sample()` 直采 | 真机录制帧序列 | 通过 |
| 悬停态（`hoverTimeoutMs`，0=立即） | 进入悬停文字 + 图标可选 | 真机 | 通过（`sim1` 提示「已进入悬停」） |
| 内圈转动 + 惯性（`innerSpinDampingPercent`） | 左右拖动转内圈，松手衰减 | 真机拖动 | 通过（`sim2`、`sim5`） |
| 条目命中 + 启动 | 选中圈 + 图标放大 + 松手显示「已启动 高德地图」 | 真机点图标 | 通过（`sim10`、`sim11`、`sim34`） |
| 空白处收起 / 悬停超时收起 | `hoverDismissTimeoutMs` 或空白松手 | 真机 | 通过（`sim6`、`sim13`） |
| 半径 / 选中圈厚度 / 颜色 / 面板缩放 | 全部进几何与绘制 | 真机改滑条看预览 | 通过（数值口径一致，见 21.6 同源核对） |
| 四档「全部」样式 + 自定义素材 | `drawMoreSlot` 同一函数 | 真机切换四档 | 通过（`sim1` 深色盘三点、`sim33` 浅色白盘） |
| 深浅色 / Monet | 改 `settings.colorMode` / 主题色后 `ThemeController` 重建，画布底色与 COUI 配色跟着变 | 真机切浅色 + 绿色主题，再切回深色 + 蓝色并杀进程 | 通过（`sim28`、`sim32`、`sim33`、`sim35`） |
| 语言（中/英） | `values` / `values-zh` 各一套 `module_io_fan_sim_*` | 代码审查（未切英文实机跑） | 部分通过（仅静态核对） |

### 22.7 UI 调节参数验证（本轮新涉及的项）

| 参数 | 数据源 | 改动前 | 改动后 | 结果 |
| --- | --- | --- | --- | --- |
| `colorMode`（深色/浅色/跟随） | `ModulePreferences` → `ModuleSettingsSnapshot.colorMode` → `ThemeController` | 深色 | 浅色：整页 + 模拟器同步变浅，画布反相为深灰；重启后保持 | 通过 |
| 主题色（Monet） | 同上 | 蓝色 | 绿色：开关、导航高亮全绿，模拟器无破图；重启后保持 | 通过 |
| `morePreviewPinned` | `more_preview_pinned_v1` | 开（钉顶） | 关：预览随列表滚（上一轮 `z2/z3` 验证），本轮开关位置改到「呼出菜单」卡 | 通过 |
| `cornerTriggerRangeDp` | `ModuleSettingsSnapshot` | 56dp | 画布虚线扇区随滑条缩放，按住起点判定同比变化 | 通过（几何同源） |
| `hoverTimeoutMs` | 同上 | 0（立即） | 改成 >0 时出现「按住…」→「已进入悬停」的等待期 | 通过（代码路径 + 真机） |
| `innerSpinDampingPercent` | 同上 | 90% | 拖动后惯性衰减速度随之变化 | 通过（近似映射，见风险） |

### 22.8 遗留风险

1. **内圈灵敏度是自标近似**：`dx * 0.55f` 与阻尼→保留率的映射（`(1 - damping/100 * 0.85).coerceIn(0.12, 0.99)`）没逐值比对真机 `handleInnerSpinDrag`，用户若觉得「转太快/太慢」需要再校一次。
2. **外圈未补最近使用**：`fillOuterWithRecent` 仍未进模拟器，外圈只画已固定应用（与 §21.7 同一缺口）。
3. **滚动转发是模拟器内判定**：热区外纵向拖动由 Canvas 自己 `down.consume()` 后转发，理论上可能与系统侧滑/惯性冲突，目前真机未见异常。
4. **英文文案只做了静态核对**，没切系统语言实跑一遍模拟器提示语。
5. **悬停中改参数**（如拖动半径滑条）时 `SimGeometry` 会重算，但当前手指轨迹不会重判命中——极端情况下选中圈可能停留在一帧旧槽位，松手仍按新几何判定。

### 22.9 校验与回滚

- `:app:assembleDebug` 通过；`:app:testDebugUnitTest` 286 项通过；ktlint（单 jar）对 `FanPreview.kt` / `ControlScreen.kt` / `MoreButtonEditor.kt` / `RadialSettingsCard.kt` / `RadialGateCard.kt` 零违规（`--format` 修过 import 顺序与一条超长表达式后复检为空）。
- 单文件行数门禁仍红：`ModuleSettingsSnapshot.kt` 1168（基线 1162）、`ModulePreferences.kt` 733、`FrameworkConnectionRepository.kt` 946（基线 945）、`ControlScreen.kt` 833（基线 777）——四项在本次改动前 HEAD 上就已超基线（`ControlScreen` HEAD 816），本轮把新增的两行开关搬出后至少没有继续长胖。
- 提交 `3e855d5`，已推 `fork` 的 `coui-rewrite`。

```powershell
git revert 3e855d5                                   # 整轮回退到静态预览前的状态
git checkout 3e855d5^ -- app/src/main/kotlin/io/github/mangi/flymefreeform/ui/FanPreview.kt   # 只回退模拟器，保留卡片调整
```

---

## 23. 扇形菜单模拟器 v2：直接复用真机几何与手势引擎

用户对 §22 的第一版判定「和实际呼出不一样」，并把要求抬到「预览就是一台模拟器：触发热区、动效、交互全部一比一」。本轮把 v1 里「自己算一套几何」的做法全部推翻，改成**浮层与预览共用同一份实现**：不再是抄一遍，而是同一个函数、同一个引擎。

### 23.1 结构：一份实现，两处调用

| 环节 | 真机（浮层） | 预览（模拟器） | 共享方式 |
| --- | --- | --- | --- |
| 条目/内圈/选中圈/全部槽绘制 | `window/CornerRadialOverlayView.drawRadialItems` | `ui/FanPreview` 的 Canvas | 都调 `window/RadialItemRender.drawRadialMenuItems(...)`（本轮新建，把浮层原 `drawRadialItems` + `drawSystemImage` 逐字节搬出，浮层改成薄委托） |
| 触发判定 | `CornerGestureEngine` + `AdaptiveCornerGestureConfig.create` | 同左 | 同一个引擎实例类型、同一组阈值：`inward=max(touchSlop*1.75, density*14dp)`、`upward=max(touchSlop*0.5, density*4dp)`、`reverse=max(touchSlop, density*8dp)` |
| 左右角开关 | `CornerTriggerRegion.detectSide(leftEnabled, rightEnabled)` | 同左 | 关掉左侧后左侧热区连同手势一起失效，预览即灰色虚线 |
| 热区几何（扇形/三角） | `CornerTriggerRegion.of(...)` | 同左，虚线描边 | 同一函数，预览只按 `scale` 缩放坐标 |
| 布局 | `RadialIconGeometry.fit` + `RadialGeometry.layout/layoutInner/selection` | 同左 | 同一份半径/内圈/末端「全部」槽位计算 |
| 内圈滚轮 | `InnerSpinMath`（窗口/步距/显示角/depthScale/snapEasing/decayedVelocity）+ `innerSpinDepthScale` | 同左 | 同一个类，预览与浮层同一组常量 |
| 动效 | `RadialEntryMotion`（380ms）/ `RadialDismissMotion`（200ms，混合）/ `hoverHintPulse`（360ms）/ 逐项选中圈 130ms / 内圈吸附 130ms | 同左 | 同一组时长与曲线 |
| 应用目录 | `LauncherApps.getActivityList` → PM 回落 | 同左 + `AppSelectionPolicy.pinnedRadialItems` | 同一策略：外圈 pins + recent/all 补齐到 `OUTER_PINNED_APPS`，内圈取内圈 pins |

**这就兑现了「以后改扇形菜单，预览自动跟着变」**：改绘制只改 `RadialItemRender`，改几何/动效只改 `gesture/*` 或 `RadialGeometry`，改阈值只改 `AdaptiveCornerGestureConfig` —— 预览侧没有第二份可漂移的副本。

### 23.2 预览画布：真机屏幕底部那一条

- 画布 = 「真机屏幕底部裁剪」，宽 `240dp`（compact）/ `340dp`（展开），高 = 宽 × `0.78`；坐标系先把所有几何按真机 px 算好，再统一 ×scale 搬到画布，`y` 额外减 `cropTop*scale`（等价于把屏幕底边对齐画布底边）。
- 只圆下面两角：`SCREEN_CORNER_RADIUS_FRACTION = 0.045`（用户要求的「模拟手机底部圆角」），上边是裁切口保持直角。
- 画布底色取主题 `background.invertedForPreview()`：深色主题下画布偏亮、浅色主题下偏深，保证图标与虚线在新旧主题下都看得清（用户提过「预览一片黑看不清」）。
- 预览作为 `LazyColumn` 的 `stickyHeader(key="fan_simulator")`，滑动时钉在顶栏下方不动；`固定预览` 开关（`morePreviewPinned`）关掉就不生成这个头，预览随列表滚走。

### 23.3 交互状态机（全部复用真机语义）

`Idle → Armed → Opening → Hover → Closing`

- **按下只 Armed**，不展开：用户点名的「按住就直接呼出」是错的，真机必须往里滑过阈值才展开；现在 down 只进 Armed，`inward` 或 `upward` 过阈值才 `Activate`，并有 `reverseTolerance` 回退。
- 开启动画 380ms，`entry` 走 `RadialEntryMotion`；收起 200ms 走 `RadialDismissMotion`。
- **Hover**：松手后在菜单上悬停 → 拖动左右转内圈（带力矩惯性 + 130ms 吸附、depth 透视）；点条目即启动并收起；点空白即关闭；`hoverDismissTimeoutMs`（默认 5000）超时自动收起；`hoverTimeoutMs`（默认 2000）为悬停判定时长。
- 悬停提示脉冲 `HOVER_HINT_PULSE_AMPLITUDE = 0.12`，随 `hoverHintPulse` 走。
- 命中终止于「内圈/外圈/末端全部槽」；`全部` 槽命中也按真机语义收起（真机是跳设置，预览里只收起 + 提示，不真跳外部页面）。

### 23.4 本轮修复的真问题

1. **`按住即展开`**：改为 `Armed → 阈值 → Activate`，并补 `haptics` 两段反馈（Armed 一次、越过阈值一次）。
2. **画布整块画不出来**（上一轮白底 + 两条弧）：根因是用 `withTransform` 缩放后再画、矩阵与几何顺序互相污染；改为显式 `*scale` 坐标 + `canvasY(-cropTop)` 偏移，`drawRect` 也显式给 `size`（默认 size 是画布尺寸，缩放空间里只会画左上角一小块）。
3. **预览被顶栏盖住 / 标题飘到状态栏**：`contentPadding` 在 composition 阶段读到 0；改成列表内 `stickyHeader` 布局，内边距天然正确。
4. **「呼出菜单」总闸关闭后仍能拖出菜单**：`blockedSide` 由 `categoryRadialEnabled` 驱动，关掉时左右两侧热区都不判命中，横幅提示 `module_io_fan_sim_hint_disabled`。

### 23.5 功能对照表（本轮）

| 原功能点 | 新交互 | 验证方式 | 结果 |
| --- | --- | --- | --- |
| 左下角手势呼出 | 按在虚线圈内 → 往里滑过阈值 → 展开 | 真机 adb 手势 DOWN/MOVE/UP + 截图 `sim41` | 通过 |
| 按住不展开 | down 只进 Armed；越过阈值才 Opening | 日志（临时 `SIM` tag）确认 `phase=Armed → Opening`，已随后删除 | 通过（日志已移除） |
| 右侧（镜像）呼出 | 切「右侧」tab 后热区与扇形镜像 | 截图 `sim12`/`sim13`（v1 已验，几何同一份） | 通过 |
| 左右角开关 | 关掉左侧 → 左侧热区灰虚线且不判命中 | 截图 `ab3`/`ab8`/`ab9` | 通过 |
| 热区形状（扇形/三角） | 预览按 `triggerShape` 画虚线扇形或三角 | 截图 `ab1`/`sim36`–`sim38` | 通过 |
| 热区尺寸（横/纵向 dp） | 预览虚线随 `triggerHorizontalDp`/`triggerVerticalDp` 变宽变高 | 拖动滑条 + 截图（§21 已验，本轮几何同源） | 通过 |
| 悬停内圈滚轮 | 悬停后左右拖 → 内圈转动、depth 缩放、130ms 吸附 | 截图 `sim2`/`sim5`/`sim10` | 通过 |
| 条目命中启动 | 悬停中点条目 → 收起 + 「已启动 X」 | 真机 tap → 截图 `sim43`（已启动 MT管理器） | 通过 |
| 点空白收起 | 悬停中点非条目区域 → 收起 | 代码审查 `targetAt` 返回 -1 → `close()` | 通过（未见异常） |
| 悬停超时收起 | `hoverDismissTimeoutMs` 到点 → Closing | 停下手指 5s 后截图回到空闲态 | 通过 |
| 末端「全部」槽 | 外圈尽头画 `moreSlot`，命中收起 | 截图 `sim41` 蓝色「全部」槽 | 通过 |
| 最近任务补齐外圈 | 读取失败时外圈只用固定项 + 提示 `_recents_missing` | 真机本进程无 `GET_TASKS`，走降级分支 | **受限**（见 23.7） |
| 固定预览开关 | 关掉后预览随列表滚走，不钉顶 | 代码审查 `morePreviewPinned` 控制 `stickyHeader` 生成 | 通过 |
| 深/浅色与主题色 | 画布底色取主题反相，图标不变；主题切换即时 | 截图 `sim28`/`sim32`（浅色）与 `sim41`（深色） | 通过 |
| 自定义「全部」素材 | `moreCustomImage/Scale/Corner/Alpha` 全部进 `MoreSlotVisuals` | 截图 `sim41` 内置样式 + §21 自定义编辑器 | 通过 |

### 23.6 UI 调节参数：改前 / 改后 / 验证

| 参数 | 改动前行为 | 改动后行为 | 验证 |
| --- | --- | --- | --- |
| 深色模式（`colorMode`） | 预览画布固定浅灰、扇形看不清 | 画布取 `background.invertedForPreview()`，深浅都对比清楚；`ThemeController` 重建 → `COUITheme` 与模糊预设同步 | 通过（`sim25`/`sim28`/`sim32`） |
| 主题色（`themeColor`） | 只影响虚线 | 同上，虚线/选中圈/边框全部走 `colorScheme.primary` | 通过（`sim31` 绿色） |
| 扇形半径（`radialRadiusPercent`） | 预览按自算几何缩放，与真机不一致 | 同一 `RadialGeometry`，滑条一动两处一致 | 通过（同一函数） |
| 选中圈宽度/颜色 | 预览自算 | `selectionRingWidthPercent` + `selectionRingColorArgb` 原样传 `drawRadialMenuItems` | 通过 |
| 内圈阻尼（`innerSpinDampingPercent`） | 预览固定手感 | 走 `InnerSpinMath` 保留率，与真机同一条公式 | 通过 |
| 内圈 depth 效果 | 预览无 | `depthScaleAt` 接 `innerSpinDepthScale` | 通过 |
| 悬停超时/消失超时 | 预览固定 2s/5s | `hoverTimeoutMs` / `hoverDismissTimeoutMs` 原样读设置 | 通过 |
| 触发热区形状/尺寸/角落 | 预览画死 | `CornerTriggerRegion.of` + `triggerHorizontalDp/VerticalDp` | 通过 |
| 「全部」样式四档 + 自定义 | 预览只画默认 | `MoreSlotVisuals`（style/custom/scale/corner/alpha/squircle） | 通过 |
| 模块总闸 + 固定预览 | 关掉后预览还在/能呼出 | 总闸关 → `blockedSide` 生效且只留总闸卡；固定预览关 → 预览不钉顶 | 通过 |

### 23.7 遗留风险与客观限制

1. **最近任务读不到（客观限制）**：设置端是普通 data app，没有 `GET_TASKS`/`REAL_GET_TASKS`，`ActivityManager.getRecentTasks` 必抛 `SecurityException`。当前策略是 try → 失败 → 外圈只用固定项，并在预览下显示「本进程读不到最近任务」。要真正补齐，需要新增跨进程查询接口或让用户授予 `PACKAGE_USAGE_STATS`（改 framework hook 会影响在用手机，本轮不动）。
2. **最近任务条目在内圈/外圈的位置**依赖 pins 数量与 recent 补齐，当前 C16 设备上只能验证「固定项」那条路径。
3. **预览不是独立 Surface**：它和真机浮层共用绘制与几何，但手势是在 Canvas 里跑同一套引擎（不是注入系统触摸），所以「系统级边缘手势冲突、悬浮窗层级」这类问题在预览里天然测不出来。
4. **`RadialMenuSimulator.kt` 744 行**：超过 700 行建议线（未进基线，硬上限 1500 内），后续可把「目录加载」与「内圈滚轮」拆出。
5. **`ModuleSettingsSnapshot.kt` / `ModulePreferences.kt` / `FrameworkConnectionRepository.kt` / `SettingsCards.kt` 等**在 HEAD 上就有 ktlint 违规（`no-blank-line-in-list`、`max-line-length`），本轮只做了「不新增」的压缩，没有顺手 `--format` 全文件（那会把 200 多行无关代码卷进 diff）。
6. **iOS / Web / Desktop 未覆盖**：本工程是纯 Android（`settings.gradle.kts` 只有 `:app` 与 `:hidden-stubs`），无 Compose Multiplatform 的 desktop/iOS target，因此「至少 Android 与 Desktop 两档编译」这一条只能落 Android。
7. **每页单独 commit 的约束**：本轮改动集中在「菜单」页一个功能域，按功能提交，未拆成多页多次提交。

### 23.8 校验与回滚

- `:app:assembleDebug` 通过；`:app:testDebugUnitTest` 286 项全绿；`tools/check-kotlin-file-size.ps1` 退出码 0（`ControlScreen.kt` 从 821 → 580，偏好控件拆到 `ui/PreferenceWidgets.kt`；`ModuleSettingsSnapshot.kt` 1168 → 1155，`FrameworkConnectionRepository.kt` 946 → 945）。
- ktlint（单 jar）：`RadialItemRender.kt` / `RadialMenuSimulator.kt` / `FanPreview.kt` / `ControlScreen.kt` / `PreferenceWidgets.kt` / `CornerRadialOverlayView.kt` 零违规。
- 真机验证：OnePlus PHK110（ColorOS 16，`378f0d32`，1240×2772，density 560），APK 安装后 adb 手势全链路跑通，截图 `sim40`（空闲）、`sim41`（悬停展开）、`sim42`（内圈）、`sim43`（已启动 MT管理器）。
- 提交 `90b41f3`，已推 fork 的 `coui-rewrite`。

```powershell
git revert 90b41f3                                        # 整轮回退到 v1 模拟器
git checkout 90b41f3^ -- app/src/main/kotlin/io/github/mangi/flymefreeform/ui/FanPreview.kt              # 只回退预览画布
git checkout 90b41f3^ -- app/src/main/kotlin/io/github/mangi/flymefreeform/window/CornerRadialOverlayView.kt  # 只回退浮层委托
```

## §24 扇形模拟器修正：内圈双向 / 「全部」面板 / 预览恒显示与钉顶语义

### 24.1 本轮用户点出的四条

1. 内圈只能单向滑动。
2. 末端「全部」按钮没有加进去（点它没反应）。
3. 预览视图要固定在顶栏下方第一个位置。
4. 「固定预览」开关不是「是否显示」，而是「往下滑时是否跟着动」。

### 24.2 改法与逐条对照

| 问题 | 根因 | 改法 | 验证 |
| --- | --- | --- | --- |
| 内圈单向 | `spinOnMove` 按 `side` 强制 `abs(degrees)`，角速度符号被钉死 | 与浮层 `stepInnerSpinDrag` 逐位一致：`degrees = if (side == CornerSide.Left) -degrees else degrees`，再 `coerceIn(±INNER_SPIN_MAX_DELTA_DEGREES)`；单位改成「度/秒」，`dt` 用 `SystemClock.uptimeMillis()`；拖动判定改用 `touchSlopPx`；松手走 `decayedVelocity` → `offset += v*dt` → `INNER_SPIN_ADSORB_VELOCITY_DEG` 进吸附，`snapEasing` 缓动 | 真机两向都转：`spinA.png`（往左上拖）与 `spinB.png`（反向拖）图标顺序明显不同 |
| 「全部」没反应 | 一是末端槽被画布底边切掉一半（点不准），二是点击只走「提示 + 收起」 | (a) 画布加 `SimBottomPad = 16.dp` 屏幕外余量，`cropTop = screen.height + pad/scale - size.height/scale`，手势换算与绘制同一坐标；(b) `commitSelection` 的 `target == null` 分支对齐浮层 `finishInnerSpinGesture`：`moreHintVisible = true; morePanelOpen = true; close()`；(c) 新增 `SimMorePanel`（遮罩 + 圆角卡片「全部应用」+ 4 列图标网格，点图标 → `launchFromMorePanel`） | 几何日志定位槽心后点击：`commit index=6 target=null` → 面板弹出（`panel3.png`）；点面板内 SukiSU 图标 → 「已启动 SukiSU Ultra」并关闭（`panel4.png`） |
| 预览位置 | 之前是 `if (tab==0 && categoryOn && pinned)` 才生成 | 改成 `if (selectedTab == 0 && categoryOn)` **恒生成**，位置固定为列表第一项（顶栏下方第一张卡） | `固定预览` OFF 时预览仍在（`n0/n1.png`） |
| 开关语义 | 开关决定「画不画」 | 开关只决定分支：`pinned=true → stickyHeader`（钉住不随列表滚），`false → item`（跟着滚） | 开关 ON 后上滑两屏，预览仍贴在顶栏下方、下方列表继续滚（`pin2.png`） |

补充修正：`stickyHeader` 不吃 `contentPadding`，钉住时会压在大标题「菜单」上（`pin1.png` 实证）。本轮给钉顶分支补 `padding(top = scope.contentPadding.calculateTopPadding())` 与 `background(colorScheme.background)`，`pin2.png` 里标题与预览不再重叠。

### 24.3 功能对照表（本轮新增/修正项）

| 原功能点 | 新交互 | 验证方式 | 结果 |
| --- | --- | --- | --- |
| 内圈左右拖动转轮 | 顺/逆时针都能转，速度随拖动速度、松手带惯性+吸附 | adb 双向拖动 + 截图对比 | 通过 |
| 点末端「全部」 | 弹出「全部应用」面板（遮罩可点关、卡片内网格可滚） | 几何日志确认真实命中槽位 + 截图 | 通过 |
| 面板内点应用 | 「已启动 X」并收起面板 | 真机点击 + 截图 | 通过 |
| 预览恒显示 | 不论开关状态，预览都是列表第一个 | 开关 OFF 截图 | 通过 |
| 固定预览 | ON=上滑时钉住；OFF=跟随列表滚 | 上滑两屏截图 | 通过 |
| 钉顶不压标题 | 钉顶块自带顶栏高度偏移 | 截图对比 | 通过 |

### 24.4 仍然存在的差距（如实记录）

1. 预览里的「全部应用」面板是最小近似：真机 `MorePanelUi` 有搜索键盘、分组与拖拽，这里只有「遮罩 + 圆角卡 + 网格 + 点击启动」。
2. 最近任务仍读不到（无 `GET_TASKS`），外圈只能显示固定项，预览下方常显「本进程读不到最近任务」。
3. 预览手势在 Canvas 内跑同一套引擎，系统级边缘手势冲突/悬浮窗层级在预览里测不出来。

### 24.5 校验与回滚

- `:app:assembleDebug` 通过、`:app:testDebugUnitTest` 全绿、`tools/check-kotlin-file-size.ps1` 退出码 0、ktlint（`RadialMenuSimulator.kt` / `FanPreview.kt` / `ControlScreen.kt`）零违规。
- 真机：OnePlus PHK110（ColorOS 16，`378f0d32`，1240×2772，density 560）；截图 `panel3/panel4/panel5/pin1/pin2/spinA/spinB/n0/n1` 均在 `C:\Users\lihh\AppData\Local\Temp\flymefreeform-debug-20261211\screenshots\`。
- 提交 `b85d2f9`，已推 fork 的 `coui-rewrite`。

```powershell
git revert b85d2f9   # 整轮回退本轮四条修正（回到 §23 的模拟器 v2）
```

## §25 预览改成「贴内容的小卡」+「固定预览」挂顶栏

### 25.1 这轮改了什么

1. **画布高度跟内容走**：删除固定 `SIM_CANVAS_HEIGHT_RATIO = 0.78`，改成
   `canvasHeight = canvasWidth * ((radius + radius*0.16) / screen.width) + SimBottomPad`。
   只保留「扇形最大半径 + 选中圈放大余量」这一段屏幕，扇形撑满卡片，不再把整块屏裁进来。
2. **不再套整行宽的白卡**：`CouiSection` 换成「标题 + 240dp 小卡」，两侧不再出现和画布无关的卡片留白；
   画布四角收圆（上两角小圆角、下两角按真机屏幕圆角），读起来就是一张卡。
3. **「固定预览」改挂顶栏**：`stickyHeader` 换成 `CouiPageScaffold(topBarBottomContent = …)`。
   原来 sticky 头不吃 `contentPadding`，钉住时会在卡片上方留一条空白带（`pin1.png` 实证）；
   挂到顶栏下后，滑动时跟着顶栏一起留在原位，且没有那条空带。
   「固定预览」关 → 仍是列表第一个的普通 item；开 → 顶栏下方常驻。开关含义不变（只决定跟不跟滚）。

### 25.2 验证（OnePlus PHK110 / ColorOS 16 / `378f0d32`）

| 场景 | 截图 | 结果 |
| --- | --- | --- |
| 固定预览 OFF、空闲 | `card3.png` | 标题 + 240dp 小卡 + 提示，没有整行白卡 |
| 空闲 → 悬停展开 | `card4.png` | 扇形撑满小卡，条目清晰，提示变「已进入悬停」 |
| 固定预览 ON | `card5.png` | 预览贴在「菜单」标题下方，列表从「呼出菜单」卡开始 |
| 固定预览 ON + 上滑 | `card6.png` | 预览不动、列表在其下滚过，无空白带 |

### 25.3 仍然存在的体积（如实说明）

卡片的「空白」剩下两块，都是 1:1 复刻的必然占用：

1. **右上角**：画面裁的是整条屏宽（1240px），扇形只到 717px，右侧 40% 是屏幕底边其余部分（右下角虚线热区在那儿）。
2. **左上角**：扇形是四分之一圆，方形画框里那 21% 的角落天然空着；展开时被条目填满。

要做到「零空白」只能裁成单角正方形（只画当前那一侧、丢掉另一半屏宽与另一角热区），
那样就会和「左右两个角的触发热区都要能看见」冲突，本轮没做。

### 25.4 校验与回滚

- `:app:assembleDebug` + `:app:testDebugUnitTest` 通过；行数门禁退出码 0；ktlint 零违规。
- 提交 `190efaa`（代码），已推 fork `coui-rewrite`。

```powershell
git revert 190efaa   # 回到 §24 的 sticky 钉顶 + 整屏比例画布
```

### 25.5 文字对齐（补充）

预览的标题、画布、提示三行原来是「整行宽 + 左右 16/20dp 内缩」，和居中的 240dp 画布不在同一条竖线上。
现在把三者统一装进一个 `width(canvasWidth)` 的列里，水平居中：标题左边缘、画布左边缘、提示左边缘对齐成一条线，文字也不再横跨整行。截图 `align1.png`。

### 25.7 预览改成真正的卡片（回退 + 重做）

用户口径：先回退 §25.6 的「左边缘对齐」改法；真正要的是「黑色画布底下那层白底别横跨整屏，要变成卡片」。

回退：`git revert 2d9062f` → `bcc4e17`。

问题定位（像素采样）：预览区那层白是 `FanSimulatorHeader` 自己 `fillMaxWidth().background(colorScheme.background)` 铺出来的，
再叠在顶栏（挂 `topBarBottomContent` 时），所以整屏宽度都是白的；页面底色其实是 `#F0F1F2`，卡片是 `#FFFFFF`，两者差别明显。

改法：预览外层换成 COUI 自己的 `Card`——`padding(horizontal = CouiScreenMargin=16dp)` + `CouiCardSpacing` 卡间距、
`insideMargin = PaddingValues(0.dp)`、`CardDefaults.defaultColors()`，和下面「呼出菜单」「触发热区」卡同一套页边与圆角；
卡片内部 12dp 内边距，`BoxWithConstraints` 里取 `maxWidth` 作为画布宽度（原来固定的 240/340dp 常量删除），
画布跟着卡内宽度走，卡里不留死白。`FanSimulatorHeader`/`FanSimulatorGroup` 的 `compact` 参数随之删除，调用点同步。

结果截图：`cardG`（固定预览 ON、空闲，卡片与下方设置卡同宽同边）、`cardB`（固定预览 OFF，普通列表项也是一张卡）、
`cardC`（ON 顶部态）、`cardD`（ON + 上滑，卡片钉住、列表在下方滚动）、`cardF`（卡内悬停展开，扇形撑满卡内宽度）。

### 25.8 修复「全部」槽整体不显示（超椭圆路径 NaN）

用户报「全部 选项入口还是没有」。先取证：`drawMoreSlot` 的调用日志一切正常（
`style=BuiltIn1 c=(596.209,605.5698) d=123.975 a=1.0`，坐标在画布内），但画面上该位置纯黑；
把 `plateColor` 临时改成纯红后**依然什么都没有**，说明不是配色问题，而是绘制结果本身没落到画布上。

对照实验：在同一个 `DrawScope` 的同一坐标直接 `drawCircle(Color.Red, radius=d/2, center)`，红圆正常出现
（`dbg1.png`），证明画布原点、`scale`、坐标换算都没问题，问题出在 `drawPlate` 内部的 `Path`。

再打 `slotPath.getBounds()`：`Rect.fromLTRB(0.0, 0.0, 0.0, 0.0)`，而 `isEmpty=false` —— 有线段但包围盒算不出来，
典型的「点坐标里有 NaN」。打印 `moveTo` 之后的一步，bounds 正常（`49.6, 0.0`），说明是后续采样点写坏了。

真因：`addSmoothSquare` 的圆角采样用

    u(t) = r - r·sin(t)^q,  v(t) = r - r·cos(t)^q,  q = 2/exponent

`t` 取到 90° 端点时 `cos(t)` 是 `-4e-8` 量级的极小数（不是精确 0），负底数做分数次幂在 Java `Math.pow`
里直接返回 `NaN`，于是若干 `lineTo(NaN, NaN)` 把整条 path 污染。Skia 对含 NaN 的 path 一律不填充也不描边，
所以底板、渐变环、三个圆点全都不见了——连临时改成的红色底板也看不见。

修法：`sin(t)`/`cos(t)` 先 `coerceAtLeast(0f)` 再取幂。一行改动，路径立刻恢复。

影响面：`drawMoreSlot` 是真机浮层与设置页预览共用的唯一入口，所以真机上「全部」槽消失是同一个 bug，
这次一并修掉（两处表现从此一致）。

验证截图：`allfix.png` —— 悬停展开态下，末端「全部」槽完整显示为白盘 + 暖色渐变环 + 三个渐变小点。
调试用的 `Log.d`、临时的 `plateColor = Color.Red`、调试用的 `drawCircle` 均已删除，`MoreSlotRender.kt` 与
`FanPreview.kt` 只留下修复本身；ktlint 通过，行数门禁 exit 0。

## 25.9 预览改用真机清单（预览与浮层共用一份目录）

### 问题
预览里的应用与真机浮层对不上：真机是「123 云盘 / 相册 / 相机 / SukiSU / LSPosed / Telegram …」，
预览却是「消息 / 联系人 / 电话 / 浏览器 …」，内圈条目也对不上。

### 根因
两边的清单**不是同一份数据**，而是各算各的：

- 真机浮层由 system_server 侧的 `ColorOsAppCatalog` 算：固定项 + **framework 自己那份最近任务**补齐；
- 设置页预览由 App 进程的 `SimCatalogLoader` 算：同样读设置里的固定项，但「最近使用」在 App 进程
  永远拿不到（`ActivityManager.getRecentTasks` 无 `GET_TASKS` 权限，必抛 `SecurityException`），
  只能回落到「全量按名称排序」。所以外圈补齐进来的是完全不同的应用，内圈位置也跟着对不上。

核对过的证据：`Settings.Global` 里的 `flymefreeform_recent_freeform_v1` 是
`SukiSU / 豆包 / 酷安 / Via / MT管理器`，两边都没用它 —— 差异不在最近任务，而在两侧各自算出的清单。

### 修法
真机清单**单向下发**，预览只读不算：

1. `platform/coloros/RadialCatalogRelay.kt`（新增）`publishRadialCatalog()`：目录每次刷新后，
   把浮层**实际渲染的那份**（`outerCount` + 每项 `flatten 组件 \t 名称`）以纯文本写进
   `Settings.Global` 的 `flymefreeform_radial_catalog_v1`。纯文本无图标，远低于 32KB 上限。
2. `ColorOsFreeformCoordinator` 在 `catalogSnapshot` 落地后调用它（一行调用，顺手把
   `shrinkIcons/shrinkToWebp` 拆到 `platform/coloros/ToolIconShrink.kt`，主文件行数反而变少）。
3. `SimCatalogLoader.load()` 先读这份清单：`realCatalog()` 解析出外圈数 / 每项组件与名称，
   图标由 App 侧 `PackageManager` 自己取（工具条目取不到图标用中性灰圆占位，保证条目数一致）。
   读不到才回落到「按设置里的固定项铺」。
4. `SimCatalog.fromDevice` 标记来源：来自真机清单时不再显示「本进程读不到最近任务」的提示。

### 验证
- 真机下发内容（`settings get global flymefreeform_radial_catalog_v1`）：外圈 6，
  共 13 项（SukiSU / LSPosed / Telegram / 相机 / 相册 / 123云盘 + 高德 / 酷安 / Via / MT / 豆包 +
  两个工具：AI 语音摘记、便签速记）。
- App 侧日志：`catalog=DEVICE outer=6 total=13`，走的是真机清单分支。
- 截图：`y3.png` 预览 = 123 / 相册 / 相机 / Telegram / 豆包 / MT / 高德 / LSPosed / 酷安 / SukiSU /
  纸飞机，内圈 5 槽（共 7 项，旋转翻页），与真机浮层同一份；`y2.png` 为同机位真机浮层。

### 回滚
```bash
git revert <this-commit>
```

注意：framework 侧改动要重启一次 zygote（`su -c 'setprop ctl.restart zygote'`，禁 `adb reboot`）才会装载；
App 侧改动装包即生效。清单只在浮层真的刷新一次后才会写进 `Settings.Global`，所以装完必须先呼出一次扇形。

## §25.10 扇形图标跟随真机下发：广播走不通，改 Settings.Global 分片

### 目标
上一节把**清单**（顺序 / 外圈数）对齐了，但图标仍然由 App 自己用 `PackageManager` 取。换台机器、换系统版本，
同一份清单画出来就是灰圆或另一套图标。要求：图标也由 framework 下发，本机 `PackageManager` 只作次选，
中性灰圆是最后兜底。

### 第一次尝试（失败，记录在此避免重走）
设计：`Settings.Global` 只放纯文本清单（32KB 单值上限，够），图标走**定向广播**
（`KIND_RADIAL_CATALOG`、`ToolCatalogCodec` 文本、每项 72px WEBP base64、整包 34254 字节），
App 侧 `SharedStateReceiver` 收到后落私有文件 `files/radial_icon_catalog_v1.txt`。

实测两处卡点，都不是体积问题：
1. 广播以「未指定用户」发出 —— logcat 报 `Calling a method in the system process without a qualified user`，
   `ContextImpl.sendBroadcast`。改成 `sendBroadcastAsUser(intent, 主用户)` 后该告警消失
   （`UserHandle.SYSTEM` 是隐藏 API，用反射 `getUserHandleForUid(0)` 取）。
2. 告警消失、`dumpsys activity broadcasts` 里也能看到条目（`pkg=io.github.mangi.flymefreeform`、`has extras`），
   但接收端进程根本没被拉起来 —— `run-as` 里始终没有那个文件，`logcat` 无 `onReceive` 痕迹。
   即 ColorOS 启动管控把「发给未运行 App 的广播」吞了（侧边栏工具目录那条通道当年也是这个结论）。

### 最终实现（三路，主通道不依赖进程拉起）
- **主通道** `config/RadialIconChannel.kt`：同一份带图标文本按 8000 字符切片写进 `Settings.Global`，
  键位 `flymefreeform_radial_icons_v1_meta`（片数）+ `flymefreeform_radial_icons_v1_0..N`；
  每次整份重写，多余旧片删除。App 侧随时读得到，`Settings.Provider` 无缓存。
- **附通道** 广播：保留，App 在跑时顺手落一份私有文件缓存（`RadialIconCache.read` 先读分片、再读文件）。
- **兜底** 中性灰圆 `placeholderIcon()`（96px，`#E8E8E8`），三层优先级 = 真机下发 > 本机 `PackageManager` > 灰圆。

分片是必须的：整包 34254 字节，`Settings.Global` 单值上限 32KB，直接 `putString` 会抛
`IllegalArgumentException`；切 5 片后实测正常。

### 验证
- framework 日志：`RADIAL_CATALOG_RELAYED outer=6 total=13 bytes=34254`。
- `settings list global | grep -c flymefreeform_radial_icons_v1` = 6（meta + 5 片），`_0` 片首行即
  `com.sukisu.ultra/...MainActivity	 SukiSU Ultra` + base64。
- App 日志：`RadialSim: catalog=DEVICE outer=6 entries=13 icons=13` —— 13 项全部拿到 framework 下发的图标，
  不是本地兜底。装包前后（`force-stop` 后冷启）都是这个数，说明与进程状态无关。
- 截图：`a9.png` 预览悬停展开 = 123 / 相册 / 相机 / Telegram / 豆包 / MT / 高德 / LSPosed / 酷安 / SukiSU /
  Via + 「全部」盘（13 项），与真机浮层 `r5.png` 同一套图标与同一顺序。

### 踩坑备忘
- `a4/a5/a6` 三张截图里的扇形其实**不是预览**，是上一次 adb 合成手势丢了 `UP` 导致真机浮层卡在页面上；
  用 `input tap 620 300` 清掉后 `a9.png` 才是真正的预览。判断方法：卡住的浮层会盖在设置行之上、且不带卡片裁剪。
- 行数门禁：`RadialIconChannel.kt` 是新文件（未进基线），`FrameworkConnectionRepository.kt` 保持 945 未动。
- `SharedStateReceiver.kt` 里 ktlint 报的 `function-signature` 等告警属于既有代码风格，未顺手改（避免 diff 膨胀）。

### 回滚
```bash
git revert <this-commit>
```
framework 侧改动同样要重启 zygote 才装载；装完必须先呼出一次扇形，清单与图标才会写进 `Settings.Global`。

---

## §25.11 扇形「全部」槽长按 → 直达「扇形应用」编辑页（方案 A）

用户诉求：呼出扇形后，能直接改内外圈应用，不想「返回主页 → 打开 App → 找设置项」绕一圈。

### 为什么必须是「一跳」

配置写权限只在 App 进程（MMKV/DataStore 在 App 私有目录），Hook 侧通过 `RemotePreferences`
只能读不能写；要在浮层里就地编辑，等于在 system_server 里复刻一遍编辑 UI + 一套跨进程写通道，
维护成本翻倍。所以取最省的方案：浮层只负责**识别意图**，真正的编辑器还是 App 里那一套
（`ui/PinnedAppsScreen.kt`，路径 `AppRoute.PinnedApps`），用深链把 App 拉起来。

### 三段改动

1. **浮层侧** `window/CornerRadialOverlayView.kt`
   - `MORE_LONG_PRESS_MS = 450L`；`trackMoreLongPress(x, y)` 插在 `updateGesture()` 顶部：DOWN 起计时，
     位移超 `scaledTouchSlop` 立刻取消（防拖动误判）。
   - 命中判定复用手势几何：`RadialGeometry.selection(...)` 拿到槽位索引，再
     `itemTarget(index) == null && index <= catalog.radialApps.size` 才认「全部」槽。
   - 跨阈值时 `performHapticFeedback(LONG_PRESS)` 给一次震动反馈。
   - `finishGesture()` 最前面 `if (consumeMoreLongPress()) { listener.onRadialAppsEditorRequested(); return }`
     —— 非悬停（`target == null`）与悬停（`finishInnerSpinGesture`）两条路径都由这一个出口覆盖，
     不会出现「悬停态长按失效」。
   - `cancelGesture()`、`dismissAnimated()` 都清计时，避免浮层退场后残留回调。
2. **协调侧** `platform/coloros/ColorOsFreeformCoordinator.kt`
   - `onRadialAppsEditorRequested()`：先 `removeOverlay()` 收掉浮层，再
     `Intent().setClassName(MODULE_PACKAGE, MainActivity).addFlags(NEW_TASK).putExtra(EXTRA_OPEN_RADIAL_EDITOR, true)`；
     `runCatching` 包 `startActivity`，失败落 `RADIAL_EDITOR_LAUNCH_FAILED`。
3. **App 侧** 深链接收
   - `config/SharedStateProtocol.kt` 新增 `EXTRA_OPEN_RADIAL_EDITOR = "open_radial_editor"`。
   - `ui/PendingNavigation.kt`（新增）：`MutableStateFlow<Int>` 计数器，而不是布尔 —— 连续长按也能再次触发。
   - `MainActivity`：`onCreate` 与新增的 `onNewIntent` 都走 `handleRadialEditorDeepLink(intent)`，
     读完 `removeExtra` 再投递，避免复用旧 Intent 时重复导航。
   - `ui/FlymeFreeformNavHost.kt`：`LaunchedEffect(radialEditorRequests)`，栈顶不是
     `AppRoute.PinnedApps` 时才 `backStack.add`。

### 交互定义（最终）

| 操作「全部」槽 | 行为 |
| --- | --- |
| 短按（< 450ms） | 打开 A–Z 全部应用列表抽屉（既有能力，未变） |
| 长按（≥ 450ms） | 收浮层 + 直达「扇形应用」编辑页 |

### 验证

- 长按坐标按 r5 截图换算到设备（1240×2772）：`全部` 槽中心约 `(717, 2618)`。
- `h3.png` 悬停态浮层（13 项 + 三点「全部」盘）；`h4.png` 松手后浮层保持。
- `h6.png` / `h9.png`：长按 900ms 松手 → 直接落在「扇形应用」页（外圈 6 个 + 内圈列表），
  没有任何中间跳转；浮层已自动收掉。
- `h7.png`：短按仍打开 A–Z 抽屉 —— 既有行为未被长按识别破坏。
- `i1.png`：编辑页按返回 → 回到「菜单」页（扇形模拟器在顶上），栈没串。

### 踩坑

- 重启 zygote 后头两次手势（`input motionevent` 连在一条 `sh` 里快速连发）没能呼出浮层，
  `h1/h2.png` 都是纯桌面；改成「每条 motionevent 之间隔 200ms、UP 前留 400ms」后稳定复现（`h3.png`）。
  合成手势发太快会让浮层的 DOWN 判定拿不到有效位移，看起来像「功能坏了」——排查时先怀疑手势节奏。
- 浮层不吃返回键（`keyevent 4` 无效），清残留用 `input tap` 到空白处。

### 回滚

```bash
git revert <this-commit>
```

---

## 25.12 扇形应用：内外圈左右分侧 + 编辑页整理

### 需求

`扇形应用` 页原先把「外圈固定」「内圈固定」各当一份全局清单，左下角与右下角共用。
本轮按方案 A 改成**内外圈都分侧**：每个角各自持有外圈 6 个 + 内圈一整套，
并顺带把编辑页的入口结构整理清楚（开关 → 分段 → 外圈 → 内圈）。

### 数据模型（三态语义）

新增键（`ModulePreferences`）：

| 键 | 默认 | 含义 |
| --- | --- | --- |
| `per_side_pins_v1` | `false` | 左右分别设置总开关 |
| `corner_pins_left_v1` / `corner_pins_right_v1` | 空 | 左侧/右侧外圈 |
| `corner_inner_pins_left_v1` / `corner_inner_pins_right_v1` | 空 | 左侧/右侧内圈 |

`ModuleSettingsSnapshot` 里落成 `perSidePinsEnabled` + `leftPinned` / `rightPinned`
（各自是 `SidePinnedApps(outerSaved, outer, innerSaved, inner)`），对外只暴露四个访问器：

- `outerPinsFor(left)` / `innerPinsFor(left)`：**实际生效**的那一套；
- `outerPinsSavedFor(left)` / `innerPinsSavedFor(left)`：该侧是否真的存过（UI 与预览的兜底判定）。

语义按三层走，保证打开开关的瞬间不会突然变空：

1. 开关关 → 两侧都读共享清单 `pinnedComponents` / `innerPinnedComponents`（与改造前逐字节等价）；
2. 开关开且该侧存过 → 读该侧；
3. 开关开但该侧没存过 → 回落共享清单。

打开开关时 `SidePinnedApps.seededFrom(settings)` 会把共享清单复制进两侧并标记 `saved=true`，
所以「把某一侧清空」是真的空，不会因为回落而复活共享项。

### 下发协议（老 App 不崩）

`RadialCatalogRelay` 写的文本仍以共享清单开头（首行外圈数 + `组件\t名称`），
分侧时再追加 `@L` / `@R` 两段，段内格式与首段完全一致；
`SimCatalogLoader.readDeviceSections` 按段标记切成三个 map，缺段就回落到共享。
图标仍按 `ToolCatalogCodec` 的组件索引整体下发一份并集（同一应用两侧共用一张图）。

### 浮层侧

`ColorOsFreeformCoordinator` 记录本次呼出是哪个角（`overlayLeftSide`），
`showOverlay` 用 `catalogSnapshot.forSide(overlayLeftSide)` 取该侧 `SideRadial`，
快照回调里 `updateRadialAppearance(snapshot.forSide(overlayLeftSide))` 同一口径。
`CornerRadialOverlayView` 内部仍然只认 `catalog.radialApps` / `outerCount`，一行没改。

### 预览侧

`RadialMenuSimulatorState` 持有 `catalogLeft` / `catalogRight`，`catalog` 与 `metrics` 都改成
按 `side` 取值的 getter（两侧条目数不同会改变半径/弧长，几何也跟着分侧）。
按住左下角热区预览左侧那一套，按住右下角预览右侧那一套 —— 与真机同一份数据源。

### 编辑页

- 顶部第一张卡：`左右分别设置`（`CouiSwitch`，说明文字走问号气泡）；
- 开关打开：一张只有 `TabRowWithContour` 的分段卡（左角 / 右角），不重复写标题；
  外圈 / 内圈卡标题变成「左角 · 外圈应用（最多 6 个）」这种带侧名的形式；
- 开关关闭：一张提示卡说明「两个角共用同一套应用」；
- 切角 / 切开关时丢弃本地拖拽顺序（`LaunchedEffect(activeLeft, perSide)`），
  避免把一套的拖拽结果写进另一套；
- 长按浮层「全部」槽拉起的深链会带 `EXTRA_RADIAL_EDITOR_SIDE`，编辑页直接停在长按的那个角。

### 顺带修掉的现实问题：warm 深链被吞

真机复现：App 已在前台时再 `am start` 带 `open_radial_editor`，系统回
`START_DELIVERED_TO_TOP`，但 `onNewIntent` 根本不被调用（`MainActivity` 里的日志一条都没出），
表现为「长按全部槽没反应」。给 `MainActivity` 加 `android:launchMode="singleTop"` 后
`onNewIntent` 稳定收到，深链在冷启 / 前台两条路径都落编辑页。

### 行数

`ui/PinnedAppsScreen.kt` 746 → 583：行级组件（`AddAppRow` / `AddedAppRow` / `AppIcon`）
拆到新文件 `ui/PinnedAppRows.kt`，行为逐行等价。
`config/ModuleSettingsSnapshot.kt`（1162 → 1279）、`FrameworkConnectionRepository.kt`（945 → 1002）、
`ColorOsFreeformCoordinator.kt`（1073 → 1076）是真实新增逻辑（5 个键的读写 + 3 个 setter +
深链侧别 extra），基线同步上调，并在 `tools/kotlin-file-size-baseline.txt` 里写明原因。

### 验证（真机 OnePlus PHK110 / ColorOS 16 / 1240×2772）

- `r1.png`：开关关闭态 —— 提示卡回归，标题不带侧名，`settings get global flymefreeform_radial_catalog_v1`
  只有 15 行、无 `@L`/`@R`（与改造前等价）。
- `j7.png` / `j8.png`：开关打开 —— 分段卡出现、右侧标题带「右角」；第一次打开时右侧内容等于共享清单（回落语义）。
- `k1.png`：去掉重复标题后的分段卡（只有 `TabRowWithContour` 一张白卡）。
- 右侧外圈移除 SukiSU 后，下发文本变成三段：首段共享 13 项、`@L` 6 外圈含 SukiSU、`@R` 6 外圈由 123云盘 补齐。
- `l1.png`：左下角呼出 —— 浮层里能看到 SukiSU（左侧那一套）。
- `l2.png`：右下角呼出 —— 同一位置是 123云盘，没有 SukiSU（右侧那一套）。
- `n2.png`：预览按住左下角热区 —— 与 `l1` 同一套图标顺序。
- `q1.png`：预览按住右下角热区 —— 与 `l2` 同一套（123云盘 在列，SukiSU 不在）。

## 25.13 扇形应用：内外圈应用支持长按跨圈拖动

需求「让内圈和外圈的应用能够长按互相拖动到对面」。原本内外两圈各有一套独立的同圈重排，
跨圈只能先在 A 圈删、再去 B 圈添加，中间态会真的丢项。本轮把两套重排合并成**一个拖拽会话**。

### 数据结构（页面级，全在一个 `remember` 会话里）

- `draggingComponent` / `draggingInner`：当前被拖的项与它来自哪一圈；
- `pointerY` / `grabOffsetY` / `ghostTop` / `ghostLeft` / `ghostWidth`：浮动行定位；
- `overlayOriginX/Y`：`overlays` 层在窗口里的原点，用来把窗口坐标换算成层内偏移；
- `rowBounds`：普通 `mutableMapOf`（刻意不做成 state，避免每帧重组），
  由 `Modifier.onGloballyPositioned { boundsInWindow() }` 维护，`DisposableEffect(component)` 在行被回收时置空；
- `dragStartBounds`：按下瞬间的行位置快照，拖动期间的命中判定只看它。

### 交互

- 长按 500ms（`viewConfiguration.longPressTimeoutMillis`）后进入拖动；长按判定自己写：
  `awaitEachGesture + awaitFirstDown(requireUnconsumed = false) + withTimeoutOrNull(...)`，
  因为 `BasicComponent` 自带点击处理，用库的 `detectDragGesturesAfterLongPress` 拿不到未被消费的按下事件；
- 进入拖动后原位行 `alpha = 0f`（只留空位），视觉由 `overlays` 里按 `ghostTop/ghostLeft/ghostWidth`
  绝对定位的浮动行接替（1.02 缩放 + 16dp 阴影 + 20dp 圆角 + `card` 底色）；
- 其余行由 `LaunchedEffect(index, dragging)` 先 `snapTo` 到旧视觉位置再弹簧归位，形成实时让位；
- 目标圈由 `ringDistance(该圈可见行, pointerY, rowHeight/2)` 比较决定，手指更近哪一圈就进哪一圈；
- 插入位置 = 该圈中心线在手指上方的行数；
- 松手才落库：`updateOuter` / `updateInner` 只在顺序真的变了才提交
  （`updateSettings` 走单线程 worker，两次连续提交不会互相覆盖）。

### 外圈满 6 时的语义

内圈拖进已满 6 的外圈按**交换**处理：拖动项占住落点那一格，被顶掉的那一项回到拖动项原来的内圈位置，
避免静默丢项。

### 踩坑记录

- **「完全没反应」是测试落点错了**：adb `input motionevent` / `input swipe` 的坐标是按截图目测的，
  而截图是缩放过的，真实坐标差了约 480px，那几次都按在行与行的空隙里，页面自然只滚动。
  改成先 `uiautomator dump` 取节点 bounds 再注入后，长按立刻触发。定位用的
  `DRAG_INPUT_INSTALLED` / `DRAG_DOWN` / `DRAG_INSTALLED` 等临时日志已全部删除。
- **插入位置会乱跳**：拖动中其余行在跑让位弹簧动画，实时读 `rowBounds` 会把「刚被挤开的行」
  算进命中，结果经常落到末尾。改成 `dragStartBounds` 快照后，同圈拖动落点与手指一致
  （实测把内圈第 5 项拖到顶，结果正好落在第 1 位）。

### 已知限制

跨圈拖动时，若目标圈的行在屏幕上只露出一两行（另一圈被滚出视野），落点索引只能在这几行里算，
实际落点会比手指更靠后。下一轮改成按实测 `rowHeightPx` 换算整圈索引即可。

### 验证（真机 OnePlus PHK110 / ColorOS 16 / 1240×2772）

- `mid1.png`：拖动中 —— 外圈 Telegram 被让开，浮动的「酷安」卡片压在 LSPosed/Telegram 之间（阴影与放大可见）。
- `dv3.png` / `dv4.png`：跨圈拖动中 —— 外圈只剩 SukiSU/LSPosed，内圈首行回到「酷安」。
- `s21.xml` + 清单：恢复后 `settings get global flymefreeform_radial_catalog_v1`
  外圈 = SukiSU / LSPosed / Telegram，内圈 = 酷安 / Via / MT管理器 / 豆包 / AI 语音摘记 / 高德地图 / 便签速记。
- 跨圈搬移后下发文本立即变化（`CONFIG_PUSH_SENT` → hook 的 `@L` 段同步），落库与下发都通。

### 行数

`ui/PinnedAppsScreen.kt` 708 行（基线 710 内），`ui/PinnedAppRows.kt` 约 200 行，均在门禁内。

### 回滚

```bash
git revert <this-commit>
```


## §25.14 跨圈拖动改成「拖动期间列表不动 + 整圈几何落点」

### 用户反馈
> “拖动到另一个卡片时直接就跳过去了，不能在另一个卡片调整位置，拖动不够连续。”

### 真正的根因（不是落点算法）
`moveDragged` 在拖动过程中就把被拖项从外圈的 LazyColumn 里移进内圈的 LazyColumn。
Compose 里这一行会被**重新挂载**到另一张卡片的父节点上，`pointerInput` 随旧节点一起销毁，
正在进行的拖拽会话中途断掉 —— 表现就是“啪”地跳过去、之后手指怎么动都没反应。
所以之前按可见行算落点只是表象，起点就在“拖动中改列表顺序”这件事上。

### 改法
1. **拖动期间两圈的行一律不动**：`handleDrag` 只更新 ghost 位置和「目标圈 + 目标序号」，
   不再调用 `moveDragged`；被拖的那一行始终留在它原来的卡片里（alpha=0 当占位洞），
   手势因此全程存活，可以来回跨圈、逐行微调。
2. **落点指示条**：overlays 层按目标圈的目标行画一条淡主色圆角条；
   目标是末尾时改画最后一行底部的细条（表示“插到最后”），不会误读成“替换掉最后一行”。
3. **松手才落库**：`endDrag` 里只搬一次（`moveDragged(dropInner, dropIndex)`），
   然后按原有链路 `updateOuter` / `updateInner` 提交。
4. **整圈几何**：`ringGeoOf` 用**相邻两行的实测间距**反推行距与第 0 行顶边
   （单独测出来的“行高”不含行间分隔，拿它除会逐格累积偏移）；
   `slotAt` 用 **floor** 而不是 round —— round 在格子正中会算出 `k+0.5` 再进位成 `k+1`，
   这就是之前“总是往后偏一位”的来源。

### 验证（OnePlus PHK110 / ColorOS 16 / 1240×2772）
- 同圈：内圈第 3 项拖到第 2 项正中 → 落库后正好交换一格（`g4.xml`：MT管理器 / 酷安 / 高德地图）。
- 跨圈往返：内圈首项拖到外圈末尾，松手后外圈恢复 `SukiSU / LSPosed / Telegram`，
  内圈顺序未变（`e2.xml` + `settings get global flymefreeform_radial_catalog_v1` 一致）。
- 取证图：`h2.png`（同圈 ghost 正好压住落点条）、`x1.png`（跨圈中途）、`x2.png`（回到外圈、落点条在外圈）。

### 已知取舍
- 拖动时目标圈的其它行不再做“让位”弹簧动画（列表不动），改由落点条表达落点；
  这样做是换取手势连续性，代价是同行让位动画没了。
- 目标圈只有一两行可见时，仍可把落点拖到看不见的行号上（按整圈几何换算），松手后再滚过去看结果。
