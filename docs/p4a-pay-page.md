# P4-A 聚合支付二级页（移植 Oupao `PayPanel`）

## 入口在哪

「更多」面板顶栏右侧、关闭按钮左边多一个二维码图标。只在**至少一格支付动作开着**时出现 ——
关掉功能后面板里连按钮都不留，不会点进去看到一个空页。

点开是同一块面板里的二级页（2×2 网格），左上角返回回到应用列表。

## 为什么不做成独立浮层

Oupao 的 `PayPanel` 是单独加一层窗口（全屏半透明背景 + 圆形卡片）。我们已经有面板窗口，
再开一层会多出两个问题：面板与支付窗谁先关、点外面该关哪个。直接做成**面板内的二级页**：

- 只有一块窗口，返回/关闭/超时都走面板既有那套；
- 不用为支付单独处理焦点与 IME；
- 面板拿走触摸（二级页根节点吃掉空白点击），不会点穿到下面的应用图标。

## 四格是什么

固定四个动作，顺序即优先级（顺序写死在 `PayActions.ALL`，界面不参与排序）：

| 格 | 启动方式 |
| --- | --- |
| 微信收付款 | 显式 Activity `com.tencent.mm.plugin.offline.ui.WalletOfflineCoinPurseUI` |
| 微信扫一扫 | 显式 Activity `com.tencent.mm.plugin.scanner.ui.BaseScanUI` |
| 支付宝付款码 | `alipays://platformapi/startapp?appId=20000056` |
| 支付宝扫一扫 | `alipays://platformapi/startapp?appId=10000007` |

二级页上限就是 4（2×2）。**分身（`pkg#uid`）这一批不做**：我们的应用目录还没有分身条目，
硬塞会做出「点开是主账号」的假功能。

## 窗口形态

和普通应用同一条规则，不算特例：小窗大类总闸开着 → 带小窗参数启动；关着 → 普通全屏。
点下去必须有反应，所以不吞点击。

启动走 `ColorOsFreeformLauncher.launchIntent`：支付不是启动器图标，`CATEGORY_LAUNCHER +
setComponent` 拼不出来，只有微信显式 Activity 或支付宝深链两种形状。

## 失败怎么表现

- 应用没装 / 深链没人接：`PAY_LAUNCH_TARGET_UNAVAILABLE`（打点，界面回到桌面）；
- 被系统拒绝：`PAY_LAUNCH_SECURITY_REJECTED`；
- 环境闸门（横屏暂停 / 游戏模式 / 关键界面）拦下：`PAY_LAUNCH_ENV_BLOCKED`；
- 未知动作：`PAY_LAUNCH_UNKNOWN_ACTION`（正常路径不会出现，防以后改名漏改一处）。

界面上不预判成功：格子照常可点，图标缺失时画占位圆，结果以启动是否真的发生为准。

## 配置

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `pay_enabled_v1` | 关 | 面板顶栏要不要这个入口 |
| `pay_wechat_paycode_v1` | 开 | 微信收付款 |
| `pay_wechat_scan_v1` | 开 | 微信扫一扫 |
| `pay_alipay_paycode_v1` | 开 | 支付宝付款码 |
| `pay_alipay_scan_v1` | 开 | 支付宝扫一扫 |

总闸默认关：它是往面板里加一个入口，用户没点名要就不该自己出现。子项默认开，一开就是满四格。

## 相关文件

- `config/PayActions.kt`：动作表、包名、文案、Intent 拼装、`select`（6 例单测）
- `config/ModuleSettingsSnapshot.kt`：五个字段 + `enabledPayActions`
- `window/PayPanelPage.kt`：二级页（2×2、返回、空态、图标缺失占位）
- `window/MorePanelUi.kt`：顶栏入口 + 二级页覆盖
- `window/CornerRadialOverlayView.kt`：`payActions` 字段 + `onPayCommitted`
- `platform/coloros/ColorOsFreeformLauncher.kt`：`launchIntent`
- `platform/coloros/ColorOsFreeformCoordinator.kt`：撤面板 → 下一帧启动 → 打点
- `ui/SystemCards.kt#SystemPayCard`：总闸 + 四行 + 一条顺序说明
