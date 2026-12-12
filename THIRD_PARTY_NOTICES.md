# 第三方资源声明

## 代码与设计来源

本项目以 GPL-3.0 发布。以下参考项目同为 GPL-3.0：本项目**未整文件复制**其源码，
但部分实现思路与平台行为结论（ColorOS 输入链路、系统手势入口）来自这些项目，按要求在此标注。

| 项目 | 版本 / 提交 | 许可 | 使用方式 |
| --- | --- | --- | --- |
| Hoerire/Free | 4.1.5 (`af5de23`) | GPL-3.0 | 输入链路架构参考：system_server 内 gesture monitor + `pilferPointers`、`SystemGesturesPointerEventListener` 抑制思路、ColorOS 17 上 SPY 窗口失效的实测结论。本项目对应实现为 `SystemServerGestureMonitor.kt`、`SystemGestureSuppressor.kt`、`CornerSuppressionProbe.kt`，按本仓库分层与命名重写；热区门禁改由协调器统一提供。**另有一处整文件移植**：`hook/notify/suggest/ClipboardClassifier.kt`（剪贴板 7 类识别与域名→包名映射表）按其 `bubble/ClipboardClassifier.kt` 移植，仅改包名并补注释，文件头已注明来源与许可。 |
| Hexue3/oupao-window | 4.5.3x (`70b04f8`) | GPL-3.0 | 仅作行为参考（反编译产物，不复制代码）；差异功能按本架构重写，见 `docs/refactor-integration-plan.md`。 |
| Mangi-11/Flyna | v0.1.2 (`993a73a`) | GPL-3.0 | 与 Free 同源的上游（ColorOS 17 桌面手势 / 扇形浮窗）。本仓对应实现：`hook/LauncherHookInstaller.kt` 的新旧两个 TouchInteractionService 类名探测、扇形内外圈分侧与快捷项排序的行为参考；均按本仓库分层重写，未复制文件。 |
| suqi8/coui | 2.1.0 | Apache-2.0 | Maven 依赖：`coui-ui` / `coui-preference` / `coui-icons` / `coui-blur` / `coui-navigation3-ui`。 |
| Compose-Miuix / miuix | 见 `gradle/libs.versions.toml` | Apache-2.0 | Maven 依赖：`miuix-ui` / `miuix-preference` / `miuix-blur`（设置页组件与模糊）。 |
| Markus-Q/ColorOS-17-Jetpack-Compose | 仓库主干 | Apache-2.0 | 浮层玻璃材质按其实测配方移植：`ui/coui/CouiGlass.kt` 取自 `iris-effects/GlassMaterial.kt` + `Backdrop.kt`（模糊 + Luminosity/Overlay 色层 + 描边与边缘光），删去外发光、渐进模糊与触摸动效，文件头注明来源与许可。其余 ColorOS 17 视觉标定仅作参考。 |

与原项目的语义差异（例如热区内纯垂直上滑不再交还系统手势）在对应源码注释中标注。

## 图标资源

应用图标中的蓝色气泡图案取自魅族 22 的 Flyme 12.6.0.0A 官方固件，原资源属于“系统界面工具”应用，该应用包含“应用小窗”组件。固件来源：[Flyme 系统更新页面](https://www.flyme.com/firmwarelist-207.html#3)。

本项目保留原始透明 PNG 的图案与配色，增加白色自适应背景、比例留白与单色着色配置。图案的相关权利归原权利人所有，不属于本项目原创资源。固件内未发现该图标的独立再分发许可；公开分发前仍需确认相应授权，本声明不构成授权。

Flyme 小窗是面向 ColorOS 的非官方独立实现，与魅族、Flyme、OPPO、ColorOS 及其关联方无关。使用该图案不代表上述主体对本项目的授权、背书或支持。
