# P2 · COUI 2.1.0 界面重构记录

> 目标：设置页整体换成 ColorOS 风格组件库（`io.github.suqi8.coui.kmp` 2.1.0，Apache-2.0），
> 功能分五大类（菜单 / 小窗 / 通知 / 系统 / 通用），每类第一张卡是该类总闸。

## 1. 依赖接入

`gradle/libs.versions.toml`：

```toml
coui = "2.1.0"
coui-ui = { module = "io.github.suqi8.coui.kmp:coui-ui-android", version.ref = "coui" }
coui-preference = { module = "io.github.suqi8.coui.kmp:coui-preference-android", version.ref = "coui" }
coui-icons = { module = "io.github.suqi8.coui.kmp:coui-icons-android", version.ref = "coui" }
```

`app/build.gradle.kts`：三个模块加在 `libs.miuix.ui` 之后（Miuix 暂时保留，供尚未迁移的卡片使用）。

体积影响：APK 61.2MB → 71.7MB（+10.5MB，COUI 的 ui/preference/icons + compose 运行时）。

### 为什么不用官方文档

COUI 2.1.0 的 AAR 没有发布 docs 站点。做法是把 sources jar 从 Maven Central 拉下来直接读源码：

```
https://repo1.maven.org/maven2/io/github/suqi8/coui/kmp/<module>/2.1.0/<module>-2.1.0-sources.jar
```

展开后在 `commonMain/io/github/suqi8/coui/kmp/...` 下就是真源。关键 API 记录（避免下次再翻）：

| 用途 | 签名 |
| --- | --- |
| 主题 | `COUITheme(controller = ThemeController(colorSchemeMode = ColorSchemeMode.MonetSystem))` |
| 脚手架 | `Scaffold(topBar, bottomBar, content)` |
| 顶栏 | `SmallTopAppBar(title, ...)` |
| 底栏 | `NavigationBar { NavigationBarItem(selected, onClick, icon, label) }`（`NavigationBarItem` 是 `RowScope` 扩展，非泛型） |
| 卡片 | `Card(modifier, cornerRadius, insideMargin, colors, shadow, content)` |
| 卡片分组 | `CardListGroup { item { ... } }`（自动首尾圆角 + 分割线） |
| 分类小标题 | `PreferenceCategory(title, ...)`（**只是标题行，不装子项**） |
| 开关行 | `SwitchPreference(checked, onCheckedChange, title, summary, enabled, startAction, ...)` |
| 滑条行 | `SliderPreference(value, onValueChange, title, summary, valueText, valueRange, steps, onValueChangeFinished, ...)` |
| 跳转行 | `ArrowPreference(...)` / `ListPreference(entries, selectedIndex, ...)` |

## 2. 结构落地

新增 `ui/coui/CouiPageParts.kt`：

- `CouiSection(title, content)` —— `PreferenceCategory` + `Card` 组合，一个逻辑分组。
- `CouiSwitchRow(title, summary, checked, onCheckedChange, enabled)` —— `Card` + `CardListGroup` + `SwitchPreference`，用于总闸。
- `CouiNoteCard(title, summary)` —— 说明/占位卡。
- `CouiScreenMargin = 16.dp`、`CouiCardSpacing = 12.dp`。

`MainActivity` 双主题桥接（过渡态）：

```kotlin
COUITheme(controller = remember { ThemeController(colorSchemeMode = ColorSchemeMode.MonetSystem) }) {
    FlymeFreeformTheme { FlymeFreeformNavHost(...) }
}
```

外层吃到 ColorOS 动态取色（壁纸蓝），内层 Miuix 主题保留给旧卡片，逐页迁完后即可摘掉。

`ui/ControlScreen.kt` 改为 `Scaffold` + `SmallTopAppBar("设置")` + 五底栏：

| 底栏 | 图标 | 首卡（总闸） | 已挂内容 |
| --- | --- | --- | --- |
| 菜单 | 圆环 | `category_radial_enabled` · 呼出菜单 | 原「菜单」页全部卡片 |
| 小窗 | 图层 | `category_zoom_enabled` · 小窗 | 窗口交互卡 + 迁移占位 |
| 通知 | 铃铛 | `category_notify_enabled` · 通知 | 仅总闸 + 占位（模块内暂无通知子功能，入口先藏，键保留） |
| 系统 | 手势 | `category_system_enabled` · 系统 | 仅总闸 + 占位 |
| 通用 | 信息 | `enabled` · 启用交互模块 | 运行状态 / 使用环境 / 关于 |

底栏切换用本地 `enum class SettingsTab` + `rememberSaveable`，不引入 navigation3 —— 后者会给每条 entry 挂全屏 `pointerInput` 阻断层，返回后吞掉输入。

## 3. 真机验收（PKJ110 / ColorOS 17 / Android 17）

| 检查项 | 结论 |
| --- | --- |
| 五底栏存在且可切换 | 通过（菜单/小窗/通用三页截图见 evidence） |
| 顶栏/底栏配色跟随系统动态取色 | 通过（深蓝主题，与壁纸同源） |
| 每页首卡为总闸且可点 | 通过（呼出菜单开关渲染正常） |
| 总闸与旧卡片实时联动 | 通过（关掉呼出菜单后旧卡片仍在，属"置灰不隐藏"未做，见待办） |
| 旧 Miuix 卡片在 COUI 背景上的观感 | 过渡态：圆角/间距/开关样式两套混排，逐页替换中 |

证据：`docs/evidence/p2-coui-menu-tab.png`、`p2-coui-zoom-tab.png`、`p2-coui-general-tab.png`。

## 4. 待办

- 逐页把旧 Miuix 卡片换成 COUI 行组件（`SettingsCards.kt` / `RadialSettingsCard.kt` / `SettingsPickers.kt` / `PinnedAppsScreen.kt`，约 2100 行）。
- 总闸关闭后本页其余卡片整体置灰（当前只有占位说明卡）。
- `CategoryMasterCard` 里重复的四个大类开关随迁移一并删掉。
- 迁完后移除 Miuix 依赖与 `FlymeFreeformTheme` 桥接。


## 5. p2.2 / p2.3：剩余三个设置页 + 编排页全部 COUI 化

### 5.1 新增行级零件 `ui/coui/CouiRows.kt`

一张卡装多行的写法，避免每个调用点重复处理圆角与分割线：

```kotlin
CouiRowGroup {           // Card + CardListGroup
    item { CouiSwitch(...) }
    item { CouiSlider(...) }
}
```

零件：`CouiRowGroup` / `CouiIcon`（24dp，禁用时 `labelTertiary`）/ `CouiValueText` / `CouiSwitch` / `CouiArrow` / `CouiInfo` / `CouiSlider` / `CouiSpinner`。

`CouiSlider` 里显式 `showKeyPoints = false`：我们的步进动辄几十上百档，COUI 默认会在轨道上画等量圆点，直接变成一串珠子。

### 5.2 三个设置卡片文件重写

- `SettingsCards.kt`：删掉重复的 `CategoryMasterCard`（四类总闸已在各页首卡）与未使用的 `MorePanelCustomCard`，其余卡片逐个换成 `CouiRowGroup` 行。
- `RadialSettingsCard.kt`：单卡装左右角开关、形状 spinner、四个滑条、扇形应用箭头行；删掉与通用页重复的模块总闸；新增 `RingColorSwatch` / `SwatchEndRow` 复用件。
- `SettingsPickers.kt`：选中圈颜色行 + 展开的 HSV 色盘（`LocalDensity` 换算指示圈半径）+ 「跟随系统」哨兵行。
- `PinnedAppsScreen.kt`：顶栏 `SmallTopAppBar`、分节 `PreferenceCategory`、两圈各自 `CouiRowGroup`、行 `BasicComponent`（保留 `onSizeChanged` + `graphicsLayer` 拖动位移与 `zIndex`）、红色圆形移除钮、选择器换 COUI `OverlayBottomSheet` + `TextField`、跨圈冲突弹窗换 COUI `Card` + `Button`/`TextButton`。至此全工程 `ui/` 下不再有 Miuix 组件（`window/` 侧的自绘面板仍保留 Miuix 图标与基础件）。

### 5.3 踩坑：`OverlayBottomSheet` 必须写在 `Scaffold` 内容里

COUI 的浮层宿主（`LocalDialogStates`）是由 `Scaffold` **向下**提供的。把 `OverlayBottomSheet(show = ...)` 放在 `Scaffold` 之后作为兄弟节点，它拿不到宿主，`show = true` 也不会画出任何东西——表现是"点『选择应用』毫无反应"，`uiautomator` dump 里也看不到弹层节点（2026-12-01 真机复现，改成 `Scaffold { Box { LazyColumn(...); OverlayBottomSheet(...) } }` 后正常）。

另外弹层默认按内容撑高，列表是 `LazyColumn` 时会一路顶到状态栏；用 `Column(Modifier.fillMaxHeight(0.75f))` + 列表 `weight(1f)` 限高。

### 5.4 真机验收（0.3.0-p2.3）

| 检查项 | 结论 |
| --- | --- |
| 扇形应用页整体 COUI 观感（顶栏/分节/首尾圆角/行分割线/44dp 图标/红色移除钮） | 通过，见 `docs/evidence/p2.3-pinned-apps.png` |
| 「选择应用」底部选择器可打开、可搜索、点外部可关 | 通过，见 `docs/evidence/p2.3-app-picker-sheet.png` |
| 小窗页遗留的「该页还在迁移中」占位卡 | 已删除（该页设置项早已全 COUI） |
| 菜单/小窗/通用三页滑条、色块、箭头行 | 通过（原生滑条无珠点，色块行在尾端） |

### 5.5 附带修掉：覆盖安装后设置页变只读

`adb install -r` / 应用内升级的瞬间，旧进程的服务 binder 还没走完死亡回调，新进程又注册一个，`liveServices.size` 变成 2；旧逻辑一见 2 个就判 `MultipleServices` 并整页只读，而且回落成**模块默认值**（面板缩放变 80%、选中圈厚度变 100%、角落范围变 84dp），看起来像"配置被重置"，必须重启应用进程才恢复。

修法：`FrameworkConnectionRepository.hasDistinctFrameworks()` 按「框架名 + 框架版本」去重——同源的多实例只当一次，继续连第一个并打 `MULTI_SERVICE_SAME_FRAMEWORK` 日志；只有真出现两套不同框架（会争抢同一份配置）才拦。验证：装完立即打开，通用页直接显示 `LSPosed 2.2.2 · Service API 102 已连接`，`50 dp / 90% / 100% / 250%` 原值全部保留。

## 6. p2.4：页面栈自管（弃 navigation3）+ 大类总闸置灰

### 6.1 `ui/nav/PageStackHost.kt`

`rememberSaveable` 存一个 `AppPage` 枚举（`Settings` / `PinnedApps`），`PageStackHost` 负责两件事：压栈时用 `BackHandler` 接管系统返回，以及 180ms 左右滑过渡（前进从右侧进、返回向右侧出）。

navigation3（`NavDisplay` / `rememberNavBackStack`）连同 `miuix-navigation3-ui` 一起从 `libs.versions.toml` 与 `app/build.gradle.kts` 移除，APK 少约 295 KB。真机验证：进入扇形应用页 → 系统返回键回设置页 → 底栏切换、滑条、行点击全部正常，无"返回后首次点击被吞"。

### 6.2 总闸关闭 → 本页置灰

`FrameworkConnectionState` 新增 `settingsLocked: Boolean = false`，`canChangeSettings` 首位判它。`ControlScreen` 按当前 tab 取对应大类总闸，关闭时把 `state.copy(settingsLocked = true)` 传给该页卡片：

- 开关本身保持真实 `checked`（关掉的是功能，不是配置），
- 其余卡片走 COUI 的 `enabled = false` 变淡 + 不可点，属于"置灰不隐藏"，
- 恢复总闸后立即可编辑，无需重进页面。

验证见 `docs/evidence/p2.4-gate-off-dim.png`（小窗页总闸关闭：总闸开关转灰，下方「点击小窗外关闭」「快速上滑切换为迷你窗」两行整体变淡）。

> **0.3.0 起改为隐藏**：真机上"置灰"读起来像"开了但点不动"，用户拍板整块撤掉——关掉总闸后本页只留总闸
> + 一张「本大类已关闭」说明卡（`ZoomTab` / `NotifyTab` 用 `return` 早退，`ControlScreen` 的菜单页与系统页
> 用 `if (categoryOn)` 包裹）。`settingsLocked` 机制保留，作为隐藏之外的兜底（如模块总闸关闭、连接未就绪）。
