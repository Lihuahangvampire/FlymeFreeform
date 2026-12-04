# p4l：设置页说明文字改成「?」点开看

## 需求

设置页每行标题下的说明文字占地方、又把值挤走（下拉行的值被压成三行）。改成行尾一个「?」，
点开弹层看说明，风格要跟 COUI 一致。

## 做法：只改封装层，不动 122 个调用点

所有行都走 `ui/coui/CouiRows.kt` + `CouiPageParts.kt`，所以改在封装层：

- 新增 `ui/coui/CouiHelp.kt`：`CouiHelpMark(text)` = 28dp 点击区 + 18dp 描边圆 + 11sp「?」
  （`labelTertiary`，底色 `labelTertiary` alpha 0.06）；点击弹 `CouiHelpDialog`
  （`Dialog` + COUI `Card` + `bodyM` 正文 + 右下 `TextButton`「知道了」）。
- `CouiSwitchRow` / `CouiSwitch` / `CouiSlider`：`summary = null`，`endActions` 放「?」。
- `CouiArrow` / `CouiInfo`：行尾顺序 = 值 / 调用方 `endActions` → 「?」→ 箭头。
- 新增 `summaryPinned` 开关：状态类文案（模块状态、版本号、检查更新、框架服务、权限、
  备份结果、通知正文、扇形应用数）为 true，保持标题下可见，不出「?」。
- `CouiValueText` 加 `maxLines = 1` + 省略号，防值把行撑高。

## 下拉行：从 Dropdown 改成选项卡

`OverlaySpinnerPreference` 只有 `startAction` / `bottomAction`，塞「?」会把标题顶歪（三个方向都试过）。
最后改成 `ArrowPreference`：行尾 = 当前值 + 「?」+ 箭头，点击弹
`ui/coui/CouiChoiceDialog.kt`（COUI `Card` + 标题 + 限高 380dp 可滚选项列 + 右侧 `Check` 标记 +
右下「取消」）。多词选项另给短标签（`side_swipe_mode_form_short` 等），避免值折行。

## 验收

真机逐页截图：菜单 / 小窗 / 通知 / 系统 / 通用五页，行尾「?」与开关、箭头对齐；
点「?」出说明弹层；下拉行点开出选项卡，选中后值更新、弹层关闭。
