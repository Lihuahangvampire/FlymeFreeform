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

## 6. 下一段（P1-b）

1. 分层骨架落地：`core / host / sysui / launcher / sidebar / platform`，`core` 禁止 import
   `android.app` 与 compose，单文件 ≤ 700 行；先把 139 KB 的 `CornerRadialOverlayView.kt` 拆开。
2. 大类总闸与"撤钩"接到 App 侧作用域状态：目前只在 system_server 侧生效，
   UI 上应显示「该大类已关闭，相关 Hook 未安装」。
3. `notify` 大类目前没有任何子功能可挂——要么先隐藏入口，要么等 P3-B 再露出来（待你拍板）。
