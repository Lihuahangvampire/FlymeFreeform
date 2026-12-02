# p3.33 系统域：内容拖拽白名单

移植自 Free 的 `DragUnlockHookInstaller`，按本项目的「钩子声明式注册 + 三级门禁」重写。

## 解决什么

ColorOS 的「内容传送门」允许长按一段文字或一张图片直接拖出来，拖到屏幕侧边或另一个应用里。
但厂商只对白名单里的应用开放：名单外的应用长按完全不接管，用户感觉「这功能坏了一半」。

## 为什么限制这么死

准入判定在 system_server：应用进程 bind 时
`OplusViewDragSystemServer#preBindApplication` → `OplusViewDragRusHelper#getPackageDragConfig(pkg)`，
拿到 null 就直接 return，应用侧 `OplusViewDragManager#init` 也提前结束。

所以放开 = 给包补一份配置。但补配置有两个硬坑，都必须按「按应用 + 保持精简」处理：

1. **binder 载荷**：条目随 `ApplicationInfo` 一起下发，应用发布 ContentProvider 时每个
   ProviderInfo 都带一份。通用条目堆到 284 条 × 多个 provider 就超过 1MB，
   应用在 `onCreate` 直接 abort（Free 文档里记的是「梦幻西游 TransactionTooLargeException」）。
   因此控件表只保留 10 个覆盖面最高的（文本 / 图片 / 网页），且只给用户勾选的应用补。
2. **原厂已登记的大包**：原厂把某个包登记了 30 多个 Activity 时，再追加是「每个 Activity
   补一份 web 控件 + 末尾挂一份通用条目」，条目数线性膨胀。这类包原厂覆盖已经很全，
   收益远小于风险，所以超过 8 个 Activity 条目就直接不动它。

## 两条 Hook 的分工

| 方法 | 作用 |
| --- | --- |
| `getPackageDragConfig(String)` | 负责**匹配**：返回改写的配置对象 |
| `getPackageRawConfigXml(String)` | 负责**让应用侧 init 跑起来** + 让阴影尺寸有值 |

匹配靠通用条目：`activityName` 直接写包名（应用侧是「窗口标题 contains」，标题形如
`包名/Activity`，必然命中）；`ViewDragInfo` 只填 `viewName` + `type`，其余字段为空时
`isEntryNameMatch` / `isParentMatch` / `isExtraInfoMatch` 都返回 true。

XML 刻意**不写控件表**：写进去必然超过 8KB，应用侧会把 XML 压成 gz 重新解析，
解析结果**覆盖**注入的配置对象（属性缺失会解析成 null，匹配直接失效）。
所以 XML 只留一个 `<activity name="包名"/>`，匹配交给配置对象。

## 门禁

`配置可用 && 模块总闸 && 系统大类总闸 && dragUnlockEnabled && 名单非空 && 包在名单里`，
另外游戏模式下一律不接管（游戏里的长按更值钱），横屏不限制。

内置排除包：`android` / `com.android.systemui` / `com.android.settings` /
`com.android.launcher*` / `com.oplus.launcher` —— 这些界面的长按承担排序、编辑，
纳入白名单会与系统手势打架。

## 配置

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `drag_unlock_enabled_v1` | false | 开关 |
| `drag_unlock_packages_v1` | 空 | 名单（逗号分隔，与其它名单页一致） |

## 两道改不了的限制（写在 UI 文案里也不藏着）

- Compose / 自研渲染的页面没有标准控件，按 `getSimpleName()` 匹配不到，拖不出内容；
- 图片必须能从 `ImageView` 的 `drawable` 取到，取不到会被静默丢弃（视频、SurfaceView 都不行）。

## 测试

- `ModuleSettingsSnapshotTest.dragUnlockRequiresSwitchListAndCategoryGate`：开关 / 名单 /
  大类总闸三者缺一即不生效，并验证 `writeTo → readFrom` 后名单原样还原。
- 全量单测：28 类 **177 例**全绿。

## 上机验证要点（等设备接回后跑）

1. 勾一个常用阅读类应用 → 打开文章页长按一段文字，看是否出现拖拽浮起；
2. 拖到屏幕左/右侧边缘，确认「传送到另一应用」的落点提示正常；
3. 打开游戏模式再长按，确认不接管（游戏内长按仍是原生长按）；
4. `logcat | grep FreeformDrag` 应见到 `DRAG_UNLOCK_INSTALLED_2`。
