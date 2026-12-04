# 重构整合方案（ColorOS 17）

> 编写日期：2026-12-01
> 现状基线：FlymeFreeform（本仓库衍生版）v0.2.5 / versionCode 29 / Miuix + navigation3 / 4 底栏
> 参考基线：Free `af5de23`（4.1.5，2026-11-30，GPL-3.0）、Oupao Window `70b04f8`（4.5.3x，2026-12-01，GPL-3.0）
> 结论先行：**先修手势仲裁（P0），再搬骨架（P1），再换 UI（P2），最后按底栏分类逐批并功能（P3/P4）**。不采用"两个仓库整体合并"的做法。

---

## 0. 一句话结论

三件事必须分开做，混着做一定会返工：

1. **手势冲突是架构问题，不是参数问题**。我们现在只有 SystemUI 的 SPY 窗口抢流，没有 WMS 侧抑制；ColorOS 17 上 SPY 窗口抢不到 `SystemGesturesPointerEventListener`，所以「斜向内上滑」和「角落上滑进最近任务」会同时进行。Free 的三角色分工（system_server monitor / system_server 抑制 / SystemUI 兜底）是唯一能真正止血的方案。
2. **不要"把两个仓库合进来"，而是以 Free 的骨架为基线，把我们的独有能力搬上去**。Free 与我们是同一个上游（Mangi-11/Flyna），它的进程分层、钩子注册、配置推送、COUI 界面已经跑过 5 个大版本；我们这一支的价值在双环 + 悬停惯性 + 自绘「更多」面板 + 三角形热区这套交互。
3. **Oupao 只做行为参考，不复制代码**。它是反编译产物（`MA$PG`、`Sug$Torch`、`Ui$C1` 这类类名），单个文件动辄 10 万行字符，直接搬进来既不可维护也没法 review；它的价值是"还有哪些功能值得做"的清单。

---

## 1. 现状诊断：为什么呼出扇形会同时进最近任务

### 1.1 当前链路（我们）

| 进程 | 现有实现 | 关键文件 |
|---|---|---|
| SystemUI | 两个 SPY 窗口（`type=2024`、`INPUT_FEATURE_SPY`）盖在底角，靠 `ViewRootImpl.getInputToken()` + `InputManager.pilferPointers()` 抢流 | `hook/SystemUiCornerInputMonitor.kt` |
| system_server | 只有自由窗协调器与「窗外点击关闭」「上滑转迷你」等钩子；**没有任何系统手势抑制** | `hook/SystemServerHookInstaller.kt` |
| Launcher | 桌面底角另有一套接管（`forcePilferPointers` / `pilferPointers`） | `hook/LauncherHookInstaller.kt` |

### 1.2 三个断点（按证据强度排序）

**断点 A（确定）：WMS 的系统手势监听器从来没被处理过。**
系统「上滑回桌面 / 上滑停住进最近任务」的入口是 `com.android.server.wm.SystemGesturesPointerEventListener`。它是 WMS 的指针监听器：

- 不受 `pilferPointers()` 影响（抢的是应用窗口那条流）；
- 也不吃 `updateInvalidRegion` 挖出来的那块洞（我们这版把这步注释掉了，注释里写的"漏手势"就是它）。

我们只做了"抢应用窗口的流"，等于只堵了一半。角区斜滑时：模块抢到流 → 扇形展开；系统照样收到 DOWN → 判定为上滑 → 同时进最近任务。这就是"同步进行"。

**断点 B（高概率）：SPY 窗口在 ColorOS 17 上的语义已经变了。**
Free 的注释给了两条实测结论：SPY 窗口会盖住应用底部按钮（语音、加号），`INPUT_FEATURE_SPY` 在 ColorOS 上做不到"只旁听不消费"；且 17 上 SystemUI 侧的输入 monitor 通道**整场收不到事件**（日志里 `CORNER_TRACK` 一直是 0）。如果我们的 SPY 窗口在 17 上同样收不到 DOWN，`tracking` 永远不成立，`pilfer` 也永远不触发——但窗口本身仍在热区里吃点击。表现就是：扇形偶尔能出（Launcher 那条链路），系统手势也照常出，点按还会被吃掉。

**断点 C（待验证）：Launcher 侧接管与 system_server 侧判定各判一次。**
两边各有一套 `CornerGestureEngine` 与热区判定，参数同源（远端配置）但时机不同。桌面上一次斜滑可能被两边同时认领。

### 1.3 15 分钟验证清单（改代码前先跑，别猜）

```bash
# 1) 我们的 SPY 通道到底有没有收到事件
adb logcat -s FlymeFreeform | findstr /C:"CORNER" 

# 2) 有没有 pilfer 成功过
adb logcat -s FlymeFreeform | findstr /C:"PILFER"

# 3) 系统手势监听器是否存在于本 ROM（类名/方法名对不对）
adb shell "pm path com.android.systemui"     # 取 APK 后用 DexKit 或 jadx 搜类名
```

判定标准：

- 有 `CORNER_TRACK_DOWN` 但无 `PILFER_OK` → 断点 B 成立，SPY 方案在 17 上已死，直接换 monitor。
- 连 `CORNER_TRACK_DOWN` 都没有 → 窗口没收到触摸（被系统手势或更高层窗口先吃掉），同样是断点 B。
- 有 `PILFER_OK` 但仍进最近任务 → 断点 A 确认为主因。

### 1.4 修复方案：三角色分工（采纳 Free 已验证的分工）

| 角色 | 位置 | 职责 | 依据 |
|---|---|---|---|
| **A. 手势 monitor** | system_server | `InputManager.monitorGestureInput("...corner", DEFAULT_DISPLAY)` 拿通道 + `pilferPointers()`；整条指针流喂给 `CornerGestureEngine` | `platform/coloros/SystemServerGestureMonitor.kt` |
| **B. 系统手势抑制** | system_server | hook `SystemGesturesPointerEventListener.onPointerEvent`，角区内 DOWN/MOVE/UP 直接返回 `null`，系统拿不到起点就不会触发任何手势 | `hook/SystemGestureSuppressor.kt` |
| **C. SystemUI 兜底** | SystemUI | 仅在 A 建立失败时启用 `CornerInputPilferMonitor`（InputMonitor + pilfer），**不再用 SPY 窗口** | `hook/CornerInputPilferMonitor.kt` |
| ~~D. Launcher~~ | Launcher | 保留"桌面底角上滑不拉起多任务"，但只保留**一套**判定，避免与 A/B 重复认领 | `hook/LauncherHookInstaller.kt` |

**为什么 monitor 必须建在 system_server**：`pilferPointers()` 抢下的只是"这一个 monitor 通道"，事件继续投递给**本进程**。monitor 建在 SystemUI，抢完的 MOVE 全落到另一个进程，system_server 里的协调器只收到 DOWN，引擎停在 Armed，扇形永远不激活。这是 Free 用真实故障换来的结论，我们直接继承。

**必须保留的两条判据（否则会毁掉正常操作）**：

- **纯垂直上滑不抢流**：`upward > inward × 3` 判定为系统手势，不 pilfer。用户在角区上下滑列表不会被吞。
- **近乎水平的内向拖动不抢流**：`upward < inward × MIN_UPWARD_RATIO` 只跳这一帧、不放弃整条手势；转成斜向仍会正常抢。视频进度条、横滑列表不被吞。

**必须接受的代价**：抑制发生在 DOWN，所以**角区热区内**的"上滑回桌面"会让给模块。这是有意的取舍，用"热区半径可调（24–160dp）+ 只在手势导航下启用（三键导航关闭）"把影响面压到一个小角块。

**窗口层要顺手清掉**：`type=2024` 的 SPY 窗口在 17 上是负资产（吃点击、盖按钮、抢不到流）。移除后点按穿透天然恢复，不再需要"SPY 只旁听"这种脆弱假设。

---

## 2. 三方能力矩阵与择优决策

记号：`●` 有且成熟 / `○` 有但受限或半成品 / `—` 没有。**决策**列写明保谁、为什么。

### 2.1 扇形菜单与呼出

| 能力 | 我们 v0.2.5 | Free 4.1.5 | Oupao 4.5.x | 决策 |
|---|---|---|---|---|
| 角区斜滑呼出 | ○ SPY 抢流，17 失效 | ● monitor + 抑制 + 兜底 | ○ CornerGesture + CornerPilfer | **保 Free 链路**（P0） |
| 内外双环 | ● 外圈固定 + 内圈滚动 | — 单环 7 格 | ● 外环/内环显示内容 + 间距 | **保我们**：双环是本项目核心交互 |
| 悬停持久态 / 内圈惯性吸附 | ● 阻尼 + 立体感 + 悬停消失超时 | — | ○ 松手自动收起 | **保我们**：独有手感，无替代 |
| 第二组内容（左右不同） | ○ 只有内外两圈 | ● 左右两侧第二组 | ● 多套独立配置 | **合并成"配置档案"**：左/右 × 内/外 四象限（见 2.2） |
| 扇形张角 / 展开朝向 | — 固定 84° | — 固定弧 | ● 张角 + 朝向 | **移植 Oupao**：几何参数化，补我们的硬约束 |
| 图标尺寸 / 容器半径 | ● 半径缩放 + 选中圈厚度/HSV 色 | ● 图标 32–56dp + 扇形 70–140% + 上限算法 | ● 图标大小 + 扇区大小 | **合并**：取 Free 的范围与上限算法，保我们的选中圈参数 |
| 背景压暗 / 实时模糊 | — | ● 单滑条，压暗↔系统实时模糊，跟随展开/收回时长 | — | **移植 Free** |
| 选中特效 | ● 蓝圈放大 + 跟手滑选 | ● 流光/呼吸/选中放大/外顶，各自可调 | — | **合并**：保我们的跟手逻辑，加 Free 的特效层 |
| 触发区形状 | ● 扇形 / 三角形（横纵独立 dp） | ○ 只有扇形半径 | ○ 触发范围 | **保我们**：三角形是独有，且比 Free 更细 |
| 暂停策略 | ● 横屏 / 游戏模式 | ● 横屏 / 游戏 / 键盘弹出 | ● 游戏模式另有一套 | **并集**：+键盘弹出暂停（Free） |
| 刷新率 | ○ 默认 | ● 按 165Hz 申请 | — | **移植 Free** |

### 2.2 应用组织与「更多」

| 能力 | 我们 | Free | Oupao | 决策 |
|---|---|---|---|---|
| 固定应用 | ● 最多 6 + 内圈无限 | ● 7 格 + 拖动排序 | ● 多套配置 | **合并为 Profile**：`{side: L/R, ring: outer/inner}` 四象限，各 6 格 + 内圈不限 |
| 外圈补齐最近使用 | ● 开关 | ○ 不覆盖已固定 | — | **保我们** |
| 分身角标 | — | ● 分身独立成键 + 角标 | ● CloneR | **移植 Free**（含深链进具体聊天页） |
| 侧边栏工具/快捷方式混排 | ○ 有工具目录 | ● 混排 + 原生路由 | ● 聚合支付二级页 | **保 Free 路由**（工具不进小窗） |
| 「更多」面板 | ● 自绘：宽/高/圆角/偏移可调 + A-Z + 拼音全库（GB2312）+ 搜索 + 分组 | ● 复用侧边栏原生「全部」：1:1 玻璃、收藏/最近/搜索、隐藏应用 | ● MorePanel + 全局字母索引条 | **双模式开关**：默认自绘（可控 + A-Z + 拼音），原生模式可选（1:1 观感、维护成本低）；玻璃观感移植 Free 的 `SidebarPlatformBlurHelper` 方案 |
| 全局字母索引条 | — | — | ● 左右侧滑、拼音排序、固定应用分组 | **移植 Oupao**（重写，不复制代码） |
| 隐藏应用 | — | ● 面板内隐藏 | ● AppVis | **移植 Free**（只影响展示） |

### 2.3 小窗与贴边

| 能力 | 我们 | Free | Oupao | 决策 |
|---|---|---|---|---|
| 窗外关闭（单击/双击） | ● | ● | ● | **保我们**（已有 3 档模式） |
| 小窗数量上限 | — | ● 1–12，迷你窗不计入 | ● 1–10，上限=1 时串行 | **保 Free**（额度模型更完整） |
| 状态机分流（全屏↔小窗↔迷你↔贴边） | ○ 只有上滑转迷你 | ● 完整三态 + 贴边 | ● 双模式（便捷/自由） | **保 Free** |
| 横条沉浸 | — | ● 不占位、不撤 inset | ● 独立小白条 + 隐藏三点/手柄 | **保 Free**（不引起应用下沉），补 Oupao 的隐藏项 |
| 边缘拖动变全屏 | — | ● | ● | **保 Free** |
| 自动贴边（回桌面收浮标） | — | ● 名单 | ● Dock/SideDock | **保 Free**，Dock 停靠作为可选增强 |
| 贴边挂机（不暂停） | — | ● 含后台豁免 | ○ 贴边继续播放 | **保 Free**，补 Oupao"上滑不暂停"细分 |
| 长按静音 | — | ● 0.5s + 40px 容差 | ● 长按迷你窗放大与静音 | **保 Free** 判定，补 Oupao 的"长按放大" |
| 禁用浮窗（名单） | — | ● | — | **移植 Free** |
| 轻量打开（5 场景 + 场景排除） | — | ● 通知/横幅/控制中心/应用跳转/剪贴板 | ● 轻量打开页 | **保 Free**（场景排除粒度更细） |
| 平行小窗（二级页保留） | — | — | ● | **移植 Oupao**（重写） |
| 小窗叠放自动错开 | — | — | ● | **移植 Oupao** |
| 横屏小窗位置 | — | ● 跟随/靠左/靠右 | ● 横屏关闭恢复默认大小 | **保 Free** |
| 侧滑扩展（边缘内滑后上/下拉） | — | ● 角度 ±20° 约束 | ● BackGate | **保 Free**（防误触做得最细） |

### 2.4 通知

| 能力 | 我们 | Free | Oupao | 决策 |
|---|---|---|---|---|
| 气泡通知（可拖动、队列、展开、贴边） | — | ● 完整子系统，仅 17 适配 | ● 头像气泡 | **保 Free**（17 适配最好），视觉细节可借 Oupao 联系人头像 |
| 内容浮层 / 到点三种处理 | — | ● | ● 信息显示时间 | **保 Free** |
| 状态栏滚动通知 + 过滤 | — | ● | — | **移植 Free** |
| 即时建议（手电筒/音乐/新装/剪贴板/常亮） | — | ● 全部本机完成 | ● Aicy 建议（含口令/网页原应用） | **保 Free 骨架 + Oupao 建议项** |
| 通知收纳箱 | — | — | ● 长按收纳、自动收纳静默 | **移植 Oupao**（重写，挂通知管理器） |
| 小窗底部联系人头像 | ● p4.17 已落地（跨应用聚合、数量/外观/应用范围可配） | — | ● ContactBar | **已移植**（`docs/p4-17-contact-bar.md`，跨应用点击目前全屏直达） |
| 屏蔽悬浮通知（指定/全部） | — | ○ 免打扰三项 | ● | **并集** |

### 2.5 系统与桌面

| 能力 | 我们 | Free | Oupao | 决策 |
|---|---|---|---|---|
| 多任务隐藏迷你窗 / 隐藏小窗卡片 | — | ● 隐藏卡片（`RecentsFilterQuery` + DexKit） | ● 隐藏迷你窗应用 | **保 Free** 实现，补 Oupao 的"只隐藏迷你窗"粒度 |
| 重启后清空最近任务 | — | — | ● | **移植 Oupao**（可选，默认关） |
| 内容拖拽白名单 | — | ● 按应用开启 | — | **移植 Free** |
| 游戏模式 | ○ 只暂停呼出 | ● 暂停呼出 | ● 屏蔽角区/索引条/Aicy 气泡 | **并集** |
| 锁屏数字键盘滑动输入 | ● p4.16 已落地（默认关） | — | ● KeyguardSlide | **已移植**（`docs/p4h-keyguard-slide.md`，真机验证通过） |
| 电源菜单软重启 | — | — | ● | **移植 Oupao**（低风险，纯 Inject） |
| 聚合支付二级页 | — | — | ● 最多 4 项 | **移植 Oupao**（价值高、隔离好） |
| 排除/黑名单 | — | ● 前台黑名单 + 锁定息屏暂停 | ● AppVis | **保 Free** |
| 日志中心（上限 + 一键导出） | ○ 只有 logcat | ● 详细日志开关 | ● 8MB 上限、打包导出 | **保 Oupao 形态**（导出体验最好），挂到「通用」 |
| 配置备份/恢复 | — | — | ● | **移植 Oupao** |
| 更新检查 | — | ● | ● | **移植 Free** |

### 2.6 明确不做

- `updateInvalidRegion` 挖角方案（Free 已证伪：经常漏到下层，表现为穿透）。
- ColorOS 15/16 的新功能适配（保持"老系统可用旧路径"，不为低版本引入崩溃风险）。
- 三键导航下的角区手势（与返回键冲突，直接关闭并提示）。
- 需要回传结果的跨应用启动（登录/授权/选图/分享）——交给官方。

---

## 3. 目标架构

### 3.1 分层（按进程边界切，不按功能切）

```
io.github.mangi.flymefreeform
├── core/                       # 无 Android UI 依赖，可单测，跨进程共享
│   ├── config/                 SettingsSnapshot / Codec / Migration / Bridge / Preferences
│   ├── gesture/                CornerTriggerRegion / CornerGestureEngine / RadialGeometry / PointerStreamGate
│   ├── geometry/               AdaptiveOverlayGeometry / RadialIconGeometry / AllAppsPanelGeometry
│   ├── policy/                 AppSelectionPolicy / FanLaunchPolicy / PanelListPolicy / AutoDockPolicy / ClosePolicy
│   └── log/                    ModuleLog / InstallReport / LogRing
├── host/                       # system_server
│   ├── FreeformCoordinator     （唯一长期所有者：monitor + overlay + 目录缓存 + 启动适配）
│   ├── GestureMonitor          （SystemServerGestureMonitor）
│   ├── overlay/                CornerRadialOverlayView / MorePanelOverlay / BubbleHost
│   └── hooks/                  GestureSuppress, OutsideTap, HandleSwipeUp, FloatLimit, ExternalHandle,
│                               EdgeDrag, CenterZoom, AutoDock, Foreground, FloatKeepAlive, WindowMute
├── sysui/                      # com.android.systemui
│   ├── hooks/                  NotifBundle, NavHandleImmersive, PredictiveBackSwipe, SettingsObserver
│   ├── CornerPilferFallback    （A 失败时才起）
│   └── bubble/                 气泡通知子系统（Queue / Pipeline / SurfaceView / Gate）
├── launcher/                   # com.android.launcher
│   └── corner owner + RecentsFilter
├── sidebar/                    # com.coloros.smartsidebar
│   └── 原生「全部」面板 / 工具入口 / 原生玻璃
├── platform/coloros/           # 厂商反射与 dex 定位（DexKit），全部集中在这里
└── app/                        # 设置界面（Compose + COUI）
    ├── AppNavHost / PageStackHost
    ├── pages/                  5 个底栏页 + 子页
    └── uiKit/                  COUI 封装：PageScaffold / PreferenceCard / SectionHeader / SearchRow
```

**硬约束（写进 review checklist）**：

- `core/` 不允许 `import android.app.*`、`import androidx.compose.*`；只允许纯 JVM + 极少 Android 值类型。这样几何/策略能被 26 个现有单测直接锁住。
- `platform/coloros/` 之外不允许出现 `Class.forName` / 反射字符串；厂商接口变更只改一处。
- 单个文件 ≤ 700 行。`CornerRadialOverlayView.kt`（139KB）必须拆成 renderer / input / state / config 四个文件——这是当前最大的可维护性债务。

### 3.2 钩子注册：从"散装 Installer"改成声明式 Feature

现在每加一个功能要动 `ModuleMain` + 对应 Installer + 配置快照 + 设置页 + 字符串，五处。改成注册表：

```kotlin
Feature(
    id = "corner.gesture",
    process = Process.SYSTEM_SERVER,
    dependsOn = listOf("config.ready"),
    gate = { it.cornerInteractionActive },
    install = { ctx -> GestureMonitor(ctx).start() },
    fallback = { ctx -> ctx.log("CORNER_MONITOR_FALLBACK") },
)
```

收益：`InstallReport` 能一行输出"装了几项、哪项失败、失败原因码"；设置页的开关与功能项一一对应，不再靠人肉对照；新增功能只加一个文件。

### 3.3 配置：只增不改

- 现有键全部保留原名（`corner_trigger_range_dp`、`more_panel_width_percent_v1` …），**不重命名**——重命名等于让所有用户丢设置。
- 新增键统一 `_v1` 后缀，命名规则 `域_项_v1`（如 `window_max_count_v1`、`bubble_preview_edge_only_v1`）。
- `SettingsSnapshot` 加 `schemaVersion`，`Migration` 只做"缺省补齐"，不做"改名搬迁"。
- 跨进程仍走现有"远端偏好 + 广播整份快照覆盖"（`SharedStateProtocol` / `SettingsBridge`），补一条：**快照必须带 revision**，旧 revision 不回退（避免广播乱序把开关打回去）。

### 3.4 事件与状态流

```
设置页写 → SharedPreferences(remote) → 广播(整份快照, revision)
   → 各进程 ProcessConfiguration.override(snapshot)
       → Feature.gate 重新求值 → 该装就装、该卸就卸
```

铁律沿用 Oupao 的教训：**只写文件不 push，system_server 永远收不到，界面会"看着开了其实没生效"**。任何新开关必须有对应的 push。

### 3.5 三级门禁：模块总闸 → 大类总闸 → 功能开关

110 个开关平铺是灾难。改成三层，每层只有一个开关：

| 层级 | 键 | 关掉之后的语义 |
|---|---|---|
| **模块总闸** | `enabled`（已存在） | 所有进程不装任何钩子，detach；设置页只读 |
| **大类总闸** | `radial_enabled` / `zoom_enabled` / `notify_enabled` / `system_enabled` | 该大类的钩子**撤掉**，行为回到系统原生 |
| **功能开关** | `xxx_v1`（逐个） | 只影响这一项，其余照常 |

四个功能大类（与底栏的对应关系见 4.3）：

| 大类 | 内含 | 关掉后的系统行为 |
|---|---|---|
| **呼出菜单** | 热区、扇形、内外圈、更多面板、配置档案 | 不建 monitor、不装系统手势抑制、不建 overlay → 底角完全回到原生：角区上滑照常回桌面/最近任务 |
| **小窗** | 开窗策略、窗口手势、贴边浮标、轻量打开 | 不改写任何启动参数、不干预数量与形态 → 完全原生自由窗 |
| **通知** | 气泡、状态栏滚动、收纳箱、即时建议 | 不拦截、不改写通知 → 横幅与状态栏原样 |
| **系统增强** | 多任务、侧滑扩展、索引、游戏、锁屏、电源、聚合支付、内容拖拽 | 各子项全停 → 桌面与多任务保持原厂 |

**「通用」页没有大类总闸**：它是模块自身（连接状态、作用域、名单、备份、日志、更新、关于），没有"行为"可关，只受模块总闸约束。模块总闸就放在这一页顶部，是全局唯一开关。

**硬性规则：大类关掉必须"撤钩"，不能只把判定求值成 false。** 三条都是真实的坑：

1. `SystemGestureSuppressor` 若只是 `active=false` 但仍挂在 `onPointerEvent` 上，角区触摸照样被吞——用户看到的是"关掉了还是点不动"；
2. monitor 通道建了不销毁，会持续消耗输入事件（`finishInputEvent` 之外还有通道本身）；
3. 覆盖窗口不撤，屏幕上会留一层透明但吃触摸的窗口。

实现上落在 `FeatureRegistry`：每个 `Feature` 声明 `master: MasterKey`，`apply(snapshot)` 求 `enabled = module && master && gate`；true→false 调 `uninstall()`，false→true 调 `install()`；**两者必须幂等且成对**，`uninstall` 失败要能重试（覆盖窗口的 `removeViewImmediate` 抛 `IllegalArgumentException` 时视为已撤）。

**升级迁移**：现有三个"总闸"（`cornerInteractionActive` 的交互总闸、`zoomInteractionActive` 的小窗交互总闸、`bubbleActive` 的气泡总闸）映射为三个新大类总闸，`system_enabled` 为新增。首次升级按"该大类下任一子项为开 → 大类为开"推导初值，避免用户升级后发现功能全没了。

---

## 4. UI 重构

### 4.1 组件库选型（用户指定 `github.com/topics/coloros-ui`，该 topic 下只有 1 个仓库）

| 方案 | 事实 | 优 | 劣 | 结论 |
|---|---|---|---|---|
| **Iris UI Kit**（`Markus-Q/ColorOS-17-Jetpack-Compose`，topic 内唯一） | Apache-2.0；11 个模块（core/ui/buttons/inputs/navigation/popups/content/effects）；带 catalog App 与全量文档；26 commits、2 star；无 Maven 发布 | 组件面最全，按压/拖拽/弹簧/玻璃都有专门实现与录屏对照 | 需源码内嵌（`includeBuild`），API 未稳定，无人验证过 LSPosed 场景 | **作为视觉标定与动效参考**，按需内嵌 `iris-effects` / `iris-core` 少量文件 |
| **COUI**（`suqi8/coui`） | Apache-2.0；Maven Central 有 `io.github.suqi8.coui.kmp:*`（2.0.0 / 2.1.0）；134 star / 1494 commits；模块：`coui-ui` `coui-preference` `coui-icons` `coui-blur` `coui-navigation3-ui`；按 ColorOS 17 真实实现转录颜色/度量/曲线 | 有 `coui-preference`（Switch/Slider/List/ArrowPreference + PreferenceCategory）——设置页刚需；Free 4.x 与 Oupao 都已在用，踩过坑；有自带 agent skill `coui-app` 可直接约束 AI 产出一致风格 | 实验性 API 会变（需锁版本） | **主用**，锁 `2.1.0`，并把它的 `coui-app` skill 收进仓库 |

**一句话**：topic 里那个库是"最像 ColorOS 的组件"，COUI 是"已经有人在 LSPosed 模块里跑通的组件 + 现成的设置页体系"。重构要的是后者，前者的动效参数抄过来。

### 4.2 导航：不用 navigation3

Free 在 `FreeNavHost.kt` 顶部留了一段血书：导航组件的过场会给每条 entry 挂全屏 `pointerInput` 阻断层，条件依赖 `SeekableTransitionState` 的动画协程；从二级页返回时协程没走完，退出的页面永远留在组合树里，视觉透明但仍然吞掉所有点击——表现为"返回后界面卡死、只有输入事件、路由不变"。

我们现在只有 2 个路由（`Settings` / `PinnedApps`），重构后是 20+ 页面 + 频繁返回，必然踩。**采纳 Free 的 `PageStackHost`**：返回栈自己维护，转场只用 `graphicsLayer` 平移，无测量、无布局、无输入阻断。

### 4.3 底栏：4 → 5

| 底栏 | 页面 | 装什么（含新并进来的功能） |
|---|---|---|
| **菜单** | 呼出与热区 / 扇形外观 / 内外圈内容 / 「更多」面板 / 配置档案 | 左右入口、触发范围、热区形状（扇形/三角+横纵 dp）、命中范围、图标大小、扇形大小与张角、展开/收回时长、背景压暗↔模糊、流光/呼吸/选中特效、选中圈厚度与颜色、悬停超时/消失超时/阻尼/立体感、内外圈固定应用、外圈补齐最近、隐藏应用、A-Z 索引、分身角标、更多面板双模式与几何 |
| **小窗** | 开窗策略 / 窗口手势 / 贴边与浮标 / 轻量打开 | 启用总闸、小窗数量上限、状态机分流、窗外关闭三档、上滑转迷你、长按静音、边缘拖动、横条沉浸、隐藏卡片、自动贴边名单、贴边挂机、浮标个数、禁用浮窗名单、5 个场景开关 + 场景排除、平行小窗、叠放错开、横屏位置 |
| **通知** | 气泡 / 滚动通知 / 收纳箱 / 即时建议 | 气泡总闸与白名单（含分身）、外观尺寸、停留与到点处理、内容浮层、队列展开、拖动贴边、免打扰三项、状态栏滚动（轮数/速度/过滤）、收纳箱规则、即时建议 6 项 |
| **系统** | 多任务与桌面 / 手势增强 / 索引与建议 / 游戏与锁屏 | 多任务隐藏（小窗/迷你窗粒度）、重启清空最近任务、侧滑扩展（开关/模式/距离）、内容拖拽名单、全局字母索引条、Aicy 建议、游戏模式屏蔽项、锁屏滑动输入、电源菜单软重启、聚合支付 |
| **通用** | 运行状态 / 环境门禁 / 名单 / 备份 / 日志 / 关于 | 框架连接、作用域申请、横屏/游戏/键盘/锁屏暂停、前台黑名单、配置备份与恢复、日志等级与一键导出、更新检查、版本与致谢 |

**大类总闸的落点**（每页第一张卡片，标题即大类名）：

| 底栏页 | 顶部总闸 | 说明 |
|---|---|---|
| 菜单 | 呼出菜单总闸 | 关掉 → 提示"已恢复系统原生角区手势" |
| 小窗 | 小窗总闸 | 关掉 → 提示"已恢复原生自由窗行为" |
| 通知 | 通知总闸 | 关掉 → 提示"通知横幅与状态栏已交还系统" |
| 系统 | 系统增强总闸 | 关掉 → 各子项一并停用 |
| 通用 | **模块总闸**（全局唯一） | 关掉 → 全部钩子卸载，本页只读 |

UI 行为三条：

- **置灰而不隐藏 → 0.3.0 改为隐藏**：原设计是"大类关掉后本页其余卡片整体禁用 + 顶部一行已关闭"，理由是怕用户以为功能被删。真机上置灰读起来更像"开了但点不动"，0.3.0 起改成整块不摆出来，只留总闸 + 一张说明卡（详见 `docs/p5-acceptance-checklist.md` 第三节）。
- **总闸在滚动区第一张卡**：不放进顶栏，避免"顶栏开关看不懂在关什么"。
- **总闸有即时反馈**：切换后 Toast 说明"系统哪部分行为被交还了"，不用用户去猜。

**为什么是 5 而不是 4**：合并后条目数会从 ~35 涨到 ~110。4 栏会逼出"通用里有 60 项"的深坑。5 栏按"用户要做的事"切，每栏 20 项上下，且与代码分层（host/sysui/launcher）大致对齐，便于定位。

**每栏统一的页面骨架**（COUI）：

```
PageScaffold(
  topBar = SmallTopAppBar(title, back),
  content = [ 总闸卡片, 分组卡片×N, 说明 footer ]
)
```

- 每个功能页第一张卡片是**总闸**（关掉整页行为与子项一起停用）；
- 危险项（重启清空最近任务、隐藏卡片、软重启）用 `OverlayDialog` 二次确认；
- 名单类页面统一"列表 + 添加按钮 + 搜索"，抽一个 `AppPickerScreen` 复用（当前 `PinnedAppsScreen` 41KB 里有一半是可复用的选择器逻辑）。

### 4.4 迁移方式

Miuix → COUI 不是换 import 那么简单（`Card`/`SwitchPreference`/`SliderPreference` 语义不同）。做法：

1. 先建 `app/uiKit/`：`PageScaffold`、`PreferenceCard`（不画行间分割线）、`SectionFooter`、`ListItem` 四个封装，内部全用 COUI，页面只依赖这四件。
2. 逐页搬迁：一页一提交，改完立刻出 APK 自查；`ControlScreen.kt`（72KB）拆成 5 个底栏页 + N 个卡片文件，不再有单文件大页。
3. 现有 10984 字节的 `strings.xml` 保留，新增文案中英双语（COUI 的 skill 要求双语）。

---

## 5. 分阶段实施

| 阶段 | 内容 | 产出 | 验收标准 | 预估 |
|---|---|---|---|---|
| **P0 止血** | 三角色分工；移除 SPY 窗口；保留垂直/水平两条不抢流判据；Launcher 收敛为一套 | 一个只改手势的 commit | ① 角区斜滑呼出，**不出现**最近任务；② 热区外上滑照常回桌面；③ 点按穿透正常，应用底部按钮可点；④ 连续 50 次呼出无失败；⑤ SystemUI 无重启；⑥ 三键导航自动禁用 | 1–2 天 |
| **P1 骨架** | 分层搬迁（core/host/sysui/launcher/platform）；FeatureRegistry；InstallReport；快照 revision | 纯搬迁 commit，功能 0 变化 | ① 26 个现有单测全绿；② 行为与 P0 完全一致（对照录屏）；③ 安装汇总一行可读；④ 无新增反射字符串在 `platform/` 之外 | 2–3 天 |
| **P2 UI** | COUI 2.1.0 + PageStackHost + 5 底栏 + 全部既有设置项迁入 | 可截图的设置界面 | ① 逐页对照清单全部勾完；② 返回不卡输入；③ 暗色/亮色都过；④ 改设置即刻生效（不重启） | 2–3 天 |
| **P3 Free 能力** | 按栏推进：小窗域 → 通知域 → 系统域 | 三个独立可回滚的 commit | 每个功能有独立开关 + 关闭后行为与 P2 一致 | 5–7 天 |
| **P4 Oupao 差异化** | 字母索引条 / 收纳箱 / 聚合支付 / 平行小窗 / 软重启 / 锁屏滑动 / 联系人条 | 每项单独 commit | 每项都能单独关；崩溃可定位到功能 id | 5–7 天 |
| **P5 收口** | README/CHANGELOG/docs/THIRD_PARTY_NOTICES、版本号、回归清单、出包 | 0.3.0 | 全新安装 + 覆盖安装（保留设置）都通过 | 1 天 |

**顺序不可交换的理由**：P0 不做完，P3 的小窗/通知功能会在"手势穿透"的噪声里无法判断是哪个坏了；P1 不做完，P3 每加一个功能都要动 5 处；P2 不做完，110 个设置项会挤在 4 个长页里，自己都找不到开关。

---

## 6. 风险与回滚

| 风险 | 影响 | 缓解 |
|---|---|---|
| system_server 钩子抛异常 | 系统软重启/卡开机 | 全部 `ExceptionMode.PROTECTIVE` + 每个 Feature 内部 `runCatching` + **绝不让异常越过钩子边界**；`SystemGesturesPointerEventListener` 类名/方法名缺失时打 `TARGET_MISSING` 并静默跳过 |
| monitor 通道泄漏 | 输入事件被持续消耗、卡顿 | 建通道与销毁必须成对；每个事件分支必须 `finishInputEvent`；失败时 `dispose` 掉系统侧通道 |
| 热区内系统手势被吃掉 | 角区不能上滑回桌面 | 热区半径可调 + 仅手势导航 + 提供"仅左下/仅右下/关闭" |
| 配置爆炸（110 项） | 找不到开关 | 每栏顶部加搜索（复用现有拼音/首字母检索能力）；首页只放总闸与 5 个入口 |
| COUI API 变动 | 编译失败 | 锁 `2.1.0`，不跟 SNAPSHOT |
| 许可证 | 合规问题 | 三方均 GPL-3.0，可合并；必须保留版权、标注修改日期、更新 `THIRD_PARTY_NOTICES.md`（新增 COUI Apache-2.0、DexKit Apache-2.0/LGPL-3.0；Oupao 仅作行为参考，不复制其代码） |
| 覆盖安装丢设置 | 用户炸毛 | 键名不改；`schemaVersion` 只做缺省补齐；出包前跑一次"旧版→新版"覆盖安装验证 |

**回滚**：P0–P2 每阶段打 tag（`v0.3.0-p0`…），任一阶段出问题直接回退到上一个 tag，不需要 revert 单个 commit。

---

## 7. 待确认（需要你拍板的三件事）

1. **P3/P4 的取舍**：通知域（气泡 + 滚动 + 收纳箱）与小窗域（数量上限 + 贴边 + 轻量打开）体量都很大，二者都能独立交付。建议先小窗后通知——小窗域直接影响你现在每天用的呼出体验。
2. **锁屏滑动输入密码、电源菜单软重启**：属于"侵入系统关键路径"的功能，风险高于收益。建议放最后一批且默认关闭；不同意就整条砍掉。
3. **是否保留"原生「更多」面板"模式**：保留意味着结构化面板要维护两套入口（自绘 + 侧边栏），不保留则少一半兼容面。建议保留但默认自绘。

---

## 8. 参考证据索引

| 结论 | 证据位置 |
|---|---|
| monitor 必须在 system_server | `Free/platform/coloros/SystemServerGestureMonitor.kt` 类注释；`ColorOsFreeformCoordinator.kt` 类注释 |
| 系统手势监听器不受 pilfer/挖角影响 | `Free/hook/SystemGestureSuppressor.kt` 类注释 |
| SPY 窗口在 ColorOS 上吃点击、17 上 SystemUI 通道收不到事件 | `Free/hook/CornerInputPilferMonitor.kt` 类注释；`Free/hook/SystemUiHookInstaller.kt` 第 75–97 行注释 |
| 垂直 3× / 水平比例两条不抢流判据 | `Free/hook/CornerInputPilferMonitor.kt` 第 200–220 行；`CornerGestureEngine.MIN_UPWARD_RATIO` |
| 导航组件过场输入阻断 | `Free/ui/FreeNavHost.kt` 第 88–99 行注释 |
| 侧滑扩展 ±20° 角度约束 | `Free/README.md`「侧滑扩展」 |
| 只写文件不 push 会"看着开了其实没生效" | `Oupao/Pages.kt` 第 95–106 行注释 |
| 内外环 / 张角 / 朝向参数 | `Oupao/Pages.kt` 第 852–926 行（Flyme 菜单页） |
| 字母索引 / 收纳箱 / 聚合支付 / 锁屏滑动 / 软重启 | `Oupao/CouiShell.kt` FeatureDirectory（第 817–833 行）；同名源文件 `IdxBar.kt` `NotifBox.kt` `Pay.kt` `KeyguardSlide.kt` `SoftReboot.kt` |
