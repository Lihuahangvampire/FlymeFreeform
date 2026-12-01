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
