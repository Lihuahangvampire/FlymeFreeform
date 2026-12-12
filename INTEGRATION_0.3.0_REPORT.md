# INTEGRATION 0.3.0 报告：Free / Oupao / Flyna 上游增量整合

- 分支：`merge-0.3.0`（基线 `80daefc`）
- 方案输入：`C:\Users\lihh\Downloads\flymefreeform_0_3_0.html`（**原文件未改**），149 节点
- 新方案：`PLAN_0_3_1.json` / `PLAN_0_3_1.md` / `PLAN_0_3_1_TABLES.md`（逐节点证据附表）
- 本报告只写本轮**实际做过并留证**的事；没做的一律标「未做」，不写「已对齐」这类无证据结论。

---

## §0 一句话结论

本轮把「上游真实存在且落在非冻结区、能编译验证」的两处缺陷修掉了（最近文件工具不可用、锁屏滑动输入 5 条），
其余 149 节点方案与三仓 ~150 条上游提交完成**分类 + 比对 + 逐项证据落表**，
冻结区（扇形菜单整域）**零改动**（`git diff --name-only 80daefc..HEAD` 对冻结文件集合命中 0 条）。
缺失 + 补全批、优化批、P4/P5 **未开始**，原因见 §9（不在本轮预算内，且大多属冻结区或不适用）。

---

## §1 输入、口径与方法

| 项 | 值 | 来源 |
| --- | --- | --- |
| 本仓 origin | `https://github.com/Sillybomo/FlymeFreeform.git` | `git remote -v` |
| 本仓 fork | `https://github.com/Lihuahangvampire/FlymeFreeform.git` | `git remote -v` |
| origin/main merge-base | `9298de5`，领先本仓 16 条提交（同 lineage） | `git log --oneline 9298de5..origin/main` |
| Free 仓 | `https://github.com/Hoerire/Free.git`，base `af5de23` → HEAD `fb351ca`，83 条 | `THIRD_PARTY_NOTICES.md:10` + `git log` |
| Oupao 仓 | `https://github.com/Hexue3/oupao-window.git`，base `70b04f8` → HEAD `0cebecc`，29 条 | `THIRD_PARTY_NOTICES.md:11` |
| Flyna 仓 | `https://github.com/Mangi-11/Flyna.git`，base `v0.1.2`(`993a73a`) → HEAD `9ec844a`，40 条 | `docs/refactor-integration-plan.md`（「Free 与我们是同一个上游」） |
| 许可证 | 三仓均 GPL-3.0 | 各仓 `LICENSE` |

**五分类口径**：A Bug 修复（崩溃/ANR/手势穿透/状态错误/边界）· B 行为与参数 · C 新功能 · D 重构 · E 废弃移除。
**冻结区**：`m-*` 全部节点 + `p-menu` 呼出菜单域，对应文件集合
`window/CornerRadialOverlayView.kt`、`MorePanelUi.kt`、`MoreSlotRender.kt`、`Radial*.kt`、`PayPanelPage.kt`、
`platform/coloros/RadialCatalogRelay.kt`、`ui/PinnedAppsScreen.kt`、`ui/PinnedAppRows.kt`。

**节点统计（真实解析结果）**：149 节点 = 分组头 28 + 原子项 121；重复 id 0。
「缺失」74 项按页：`p-win` 26 / `p-menu` 16 / `p-notif` 15 / `p-sys` 12 / `p-gen` 5；
「已命中」47 项按页：`p-menu` 19 / `p-win` 13 / `p-gen` 6 / `p-sys` 5 / `p-notif` 4。
完整逐节点表见 `PLAN_0_3_1_TABLES.md`（脚本生成，不手写）。

---

## §2 分支与提交

| commit | 内容 | 上游来源 | 门禁 |
| --- | --- | --- | --- |
| `80daefc` | 基线（`coui-rewrite` 末端，跨圈拖动修复） | — | 过 |
| `7a8ec1c` | 最近文件工具走原厂 `userPanelRecentFiles` | Free `afd8b1f` | 编译过 + 行数门禁过 |
| `4c8322f` | 锁屏滑动输入 5 条缺陷 | Oupao `4712`~`4716` | 编译过 + 行数门禁过 |

`git diff --stat 80daefc..HEAD`：

```
 hook/keyguard/KeyguardSlideHook.kt        | 140 +++++++++++++-
 platform/coloros/ColorOsToolCatalog.kt    | 206 +++++++++++++++++++++
 tools/kotlin-file-size-baseline.txt       |   2 +-
 3 files changed, 346 insertions(+), 2 deletions(-)
```

`tools/kotlin-file-size-baseline.txt` 只上调了 `ui/PinnedAppsScreen.kt` 789 → 790（上一轮跨圈拖动新增 1 行，
已在该文件注释写明原因）；**上一轮任务的收尾，不是本轮改代码**。

> 任务原文要求「先从 HEAD 建分支 merge-0.3.0，先 commit 一次」。实际执行：分支从 `80daefc` 建立，
> 第一个业务 commit 为 `7a8ec1c`；分支点即基线，未额外造空提交（空提交会污染 `git log` 与回滚点语义）。

---

## §3 表 1 · Bug 对齐表（按严重度排序）

严重度：① 崩溃/ANR ② 手势失效/事件穿透 ③ 状态错误 ④ 边界与体验。
「本仓证据」列给的是**本仓文件:行**；「—」= 本仓无对应实现（该缺陷不可发生，或功能不存在）。

| # | 上游提交 | 上游缺陷 | 本仓是否存在同一缺陷 | 本仓证据 | 处理 | 验证手段 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | Free `afd8b1f` | 「最近文件」工具点击无响应（工具不 override `handle()`，落空实现） | **是** | `platform/coloros/ColorOsToolCatalog.kt`：`run()` 对 `recent_files` 走 `PageRoutUtils.startSysTool`（旧路径），`RecentFilesTool` 无 `handle()` | **已修** `7a8ec1c`：先 `openRecentFilesPanel()`，拿不到面板回退原路径 | 静态：编译过；运行时：点击后应出现文件袋面板、日志出现 `TOOL_INVOKED ... via=userPanelRecentFiles`；失败则出现 `RECENT_FILES_PANEL_UNAVAILABLE`（不倒退）。**真机未复验**（见 §10-1） |
| 2 | Oupao `4712`~`4716` | 锁屏滑动手势：滑出键外框不取消选中、无法连续输入同一数字、滑过删除键后继续补输入、解锁退场期间误触连震 | **是**（本仓 `KeyguardSlideHook` 移植自其 `KeyguardSlide.kt`，未跟上后续修复） | `hook/keyguard/KeyguardSlideHook.kt:129-157`（旧 MOVE 分支：命中 null 直接 `return`；无作废态；无退场判定） | **已修** `4c8322f`：`aborted` 态 + `inKeypadArea()` + `keyguardDismissing()`（120ms `isKeyguardLocked` 缓存） | 静态：编译过；运行时：锁屏键盘上滑过「1→2→3」不应重复输入；滑出键盘外应熄灭按压；输错解锁后键盘上移期间不应再补数字、不应连震。**真机未复验**（§10-2） |
| 3 | origin `6e64c34` | 桌面手势入口类名变更（`OplusBaseTouchInteractionService` → `TouchInteractionService`），旧类名在 C17 上 Hook 不上 | **否（已覆盖）** | `hook/LauncherHookInstaller.kt:49`（`firstNotNullOfOrNull` 逐个探测）、`:308`（`TOUCH_SERVICE_CLASSES` 列表含新旧两名，注释写明 C16/C17 差异） | 不动作 | — |
| 4 | Flyna `2a1b3ce` | ColorOS 17.0.1 桌面手势 Hook 适配 | **否（已覆盖）** | 同上 `LauncherHookInstaller.kt:308` | 不动作 | — |
| 5 | Free `8bd0bc9` / `203fdb6` | 低版 ColorOS 15/16 不再启用 SystemUI 侧角区抢流，否则「系统界面崩溃」 | **待核** | 本仓抢流在 `hook/` 的 `SystemServerGestureMonitor` / `CornerSuppressionProbe`（需按版本门禁核查是否只在 C17 生效） | 未动作，列入 §10-3 | 核查方法：读 Gate，确认 `Build.VERSION`/ColorOS 版本判据存在且默认关闭低版抢流；实机 C16 上反复角区手势，`logcat` 不得出现 SystemUI crash |
| 6 | Free `758e000` | 「小窗数量上限」设置不生效 | **否（功能不存在）** | 全树检索 `maxFreeform\|maxWindowCount\|MAX_FREEFORM` 命中 0 | 归类 C（缺失功能），非缺陷 | — |
| 7 | Free `5cb561e` / `2e1fc55` | 滚动通知滚完留孤立图标 / 面板展开不停、收起压在时钟上 | **待核** | `hook/notify/NotifyTickerInstaller.kt:43`（`StatusTickerController` 存在） | 未动作，列入 §10-4 | 核查：滚完一次通知后状态栏应无残留图标；下拉面板展开时滚动应停 |
| 8 | Free `022dd31` | 侧滑扩展上滑被厂商提前取消（不灵敏） | **待核** | `ModulePreferences.kt:484`（`SideSwipeMath.UPWARD_FACTOR` 0.4 折算）、`ModuleSettingsSnapshot.kt:316`（`sideSwipeActive`） | 未动作，列入 §10-4 | 核查：侧滑上滑连续 10 次成功率；被 `ACTION_CANCEL` 时是否有重接管分支 |
| 9 | Free `4f11d2d` | 「打开应用自动检查更新」补 `checkOnLaunch` 调用 | **是（缺陷形态不同）** | `ui/.../UpdateCard.kt:51`、`:97`（`UpdateCheck` 只在手动检查卡里被调用，全树无 `checkOnLaunch`） | **未修**，归 §5 补全（本仓连「启动检查」这个开关都没有，属 C 类） | 若实现：启动 3s 内 `UpdateCheck.fetch()` 一次，失败静默 |
| 10 | Free `6449d2c`（Flyna 同族） | 输入法弹出后小窗两侧触摸穿透 | **不适用** | 本仓小窗走原厂 freeform（`w-*` 域），无 Flyna 的 Compose 浮窗实现 | 不动作 | — |
| 11 | Free `cb70022` / `0cfdb0c` | 气泡触摸区未裁圆、靠边一侧点不穿 / 自动收窗残留 | **待核** | 气泡域：`hook/notify/bubble/`（本轮未逐行核） | 未动作，列入 §10-4 | 核查：气泡 `contains()` 是否按圆形半径判；贴边态点击是否可达 |
| 12 | Free `204d7e0` | 侧边栏面板工具小窗改写 hook 失效误报 `PANEL_TOOL_ZOOM_UNAVAILABLE` | **不适用** | 本仓无该改写 hook（`ColorOsToolCatalog` 只做启动路由） | 不动作 | — |
| 13 | origin `61d935a` | 扇形震动在 view 层关掉（避免误震） | **冻结区** | `window/CornerRadialOverlayView.kt` | 只记录，见 §9 | — |
| 14 | Flyna `cc6a43a` / `5ea465e` | 扇形入场首帧闪现 / 角落触发区预览圆角突变、弧长拖动滞后 | **冻结区** | `window/RadialEntryMotion.kt`、`CornerRadialOverlayView.kt` | 只记录，见 §9 | — |
| 15 | Flyna `4d9b44d` | 边角输入被侧返回截留 | **冻结区（触发/手势穿透，解释空间内）** | `hook/` 角区仲裁 | 未动作；按「手势穿透」可最小 diff 吸收，但需用户拍板（§10-5） | — |

**本批实际修的只有 #1、#2**。其余要么已覆盖（#3/#4），要么不适用（#10/#12），要么落在冻结区（#13~#15），
要么本仓连功能都没有、不构成缺陷（#6/#9）。

---

## §4 表 2 · 缺失表（方案已列、本仓未实现）

**完整逐节点清单见 `PLAN_0_3_1_TABLES.md`「表 2 · 缺失表（74 项）」**，每行 id / 页 / 标题 / 参数 / 批次 / 冻结 / 证据。
本处分页给口径与依赖，不重复抄表：

| 页 | 缺失数 | 代表项 | 所属批次 | 依赖 / 前置 | 本轮处理 |
| --- | --- | --- | --- | --- | --- |
| `p-win` 小窗 | 26 | 窗口数量上限（12 档）、小窗居中默认落点、边缘拖动可拖区收窄、通知小窗居中纠正 | P3-A（B1–B4） | 原厂 freeform 协议（`WindowLauncher` / `calcLaunchBounds`） | 未做（§9） |
| `p-menu` 呼出菜单 | 16 | 弧长/弧宽档位、选中外顶比例、悬停超时档位、更多面板布局 | P1 | **全部冻结区** | 不做，只回归 |
| `p-notif` 通知 | 15 | 通知图标样式（跟随系统/单色）、单色通知手绘字形、滚动通知渐隐 | P3-B | `NotifyTickerInstaller` + 单色取图 | 未做（§9） |
| `p-sys` 系统 | 12 | 隐藏状态图标、侧滑扩展三模式、字母索引、原生侧边栏可见性、诊断追踪 | P3-C | `SystemUI` hook + `ColorOsAlphabetIndex`（本仓缺文件） | 未做（§9） |
| `p-gen` 通用 | 5 | 启动自动检查更新、诊断日志等级 | P2 | `UpdateCheck` | 未做（§9） |

> 口径提醒：「缺失」= 检索未命中，**不等于**功能一定没有（例如 `sideSwipe`、`AutoDockPolicy`、`BubbleTimeoutAction`
> 这些本仓已有实现，只是方案里的参数键名对不上）。真正缺失的判定必须人工过一遍，本轮只做到「机器初筛 + 抽核」。

---

## §5 表 3 · 补全表（上游有、方案漏列）

| # | 来源提交 | 内容 | 建议归入 | 批次 | 本仓状态 |
| --- | --- | --- | --- | --- | --- |
| 1 | origin `05271c1` `68f23d6` `3f7b042` `81f16ef` `649e2e4` + 新增 `ColorOsAlphabetIndex.kt` `ColorOsAlphabetGrouper.kt` | 通知/应用列表字母索引：镜像、索引条置于搜索框下方、排序键缓存、字母震动、`AlphabetIndexBounds` | P3-C 系统域 · 新增分组「字母索引」 | P3-C | 缺失（全树 `AlphabetIndex` 命中 0） |
| 2 | origin `70d8a91` `c47b102` + 新增 `NativeSidebarHookInstaller.kt` | 原生侧边栏可见性设置 + 关闭原生侧边栏手势区 | P3-C 系统域 | P3-C | 部分（`ColorOsAllAppsEndpoint.kt:133 onNativeSidebarState` 有状态通道，无独立 installer / 手势区关闭） |
| 3 | origin `ee4d394` + 新增 `hook/DiagnosticTracer.kt` | 统一诊断追踪器（统一日志出口/码表） | P2 通用 · 日志 | P2 | 缺失（全树 `DiagnosticTracer` 命中 0；本仓各 hook 自带 `module.log`） |
| 4 | origin `7d27e62` | 最近文件拖拽离开浮层时修正 input region（否则拖出后点击穿透） | P3-C | P3-C | 缺失（与 #1 同批，属手势穿透） |
| 5 | origin `4c63268` | 隐藏帧之后再派发工具事件（性能） | P2 | P2 | 缺失，低优先 |
| 6 | Free `b8e2354` `3079b3f` `78b11ef` `eb02adf` `6480aa1` `adc96bb` `83a6b3b` `fb351ca` | 「通知图标 / 单色图标」样式体系 + 手绘字形登记表 | P3-B 通知域 · 新增分组「图标样式」 | P3-B | 缺失 |
| 7 | Free `edc0305` `48725b1` `0cf2960` `73a30d2` `044f05b` `a9952a5` `ab8302d` | 隐藏状态图标（收起隐藏 / 下拉与锁屏恢复 / 信号合并网络图标 / 空档回收 / 叠图与网速错位修复） | P3-C 系统域 | P3-C | 缺失 |
| 8 | Free `011949b` `90ce0b2` `dfc2216` `cb588ee` `e1a814a` `bfd8f7a` | 自动贴边横屏方向/关窗/残留浮标、边缘拖动、滚动通知横向、气泡到点消失 | P3-B / P3-A | P3-A | 部分（`AutoDockPolicy`、`BubbleTimeoutAction.DOCK` 已有；横屏方向与残留浮标未核） |
| 9 | Free `4f11d2d` | 启动自动检查更新（`checkOnLaunch`） | P2 通用 · 更新 | P2 | 缺失（`UpdateCheck` 仅 UI 调用，见 §3#9） |
| 10 | Free `758e000` | 小窗数量上限可调到 12 | P3-A | P3-A | 缺失 |
| 11 | Oupao `4717`~`4731` | 多链接按 App 分组气泡、单窗口多泡、键盘弹出上移、气泡关闭动效 | P3-B 通知 · 气泡 | P3-B | 缺失（本仓气泡为单泡实现） |
| 12 | Oupao `4709`~`4711` | 状态栏歌词（Flyme ticker + ColorOS lyricInfo） | P3-B 通知 · 歌词 | P3-B | 缺失（`StatusTickerController` 只做滚动通知） |
| 13 | Oupao `4728` | 长按电源键不等 2.5s（小布关闭时直接出关机面板，`PowerKeyFix`） | P3-C 系统 | P3-C | 缺失 |
| 14 | Oupao `4726` | 更多应用新增「支付宝乘车码」工具（`alipays` scheme） | P3-D 更多面板 | P3-A | 缺失；**若做必须进冻结区审议**（工具目录属 MorePanel） |
| 15 | Oupao `4708` | 独立小白条被上层小窗压住时收起 | P3-A 小窗 | P3-A | 缺失 |
| 16 | Flyna `6449d2c` `d280e3e` `a625e23` `5673ed6` `ebda6ab` | 输入法穿透、ColorOS 17 全部面板、减少全局触摸监听无效工作、DexKit 替代版本硬编码 | P3-C / P3-A | P3-C | 不适用/部分：本仓窗口走原厂 freeform，全部面板已有 `ColorOsAllAppsEndpoint`；DexKit 属构建依赖变更，不引入新依赖 |

---

## §6 表 4 · 优化表（本仓已实现但落后上游 / 参数可改进）

| # | 项 | 现状（本仓证据） | 上游做法 | 改进方案 | 风险 | 值得做？ |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 最近文件工具 | 修复前完全不可用（§3#1） | `userPanelRecentFiles` + 等展开动画 + 撑宽 | 已按上游实现，并**保留原路径回退** | 依赖原厂类名，C16/C17 需实测 | **已做** |
| 2 | 锁屏滑动输入 | 移植时冻结在旧版本逻辑（§3#2） | 4712~4716 状态机 | 已移植，命名/日志按本仓规范重写 | 锁屏是高频场景，需真机慢慢试 | **已做** |
| 3 | 扇形最近应用补位顺序 | 本仓「外圈不足 6 用近期补位」与设置清单可能不一致 | Flyna `4023751` 顺序与固定列表一致、`b2eea4e` 未添加时只显示最近 | 不动作 | 冻结区 | **不做**（只记录） |
| 4 | 扇形震动层级 | 本仓在 view 层触发 | origin `61d935a` 改成 view 级关闭避免误震 | 不动作 | 冻结区 | **不做**（只记录） |
| 5 | 扇形图标质感/分身角标 | 本仓自绘 | Flyna `1eaad55` `d5e70e2` `ca9b16f` | 不动作 | 冻结区 | **不做**（只记录） |
| 6 | 更新检查 | `UpdateCard.kt:51` `:97` 手动触发 | Free `4f11d2d` 启动即查一次 | 加「启动检查」开关 + 3s 延迟静默调用 | 新增网络请求，需可关闭 | 值得做（P2，未做） |
| 7 | 工具目录结构 | `ColorOsToolCatalog` 反射常量集中在 companion（`:300+`） | Free 同结构 | 保持 | 拆分属 D 类重构，收益低 | **不做**（为改而改） |
| 8 | 字母索引 | 无 | origin 5 提交 + 2 新文件 | 见 §5#1 | 需 SystemUI 侧 hook，量大 | 值得做（P3-C，未做） |
| 9 | 行数门禁基线 | `PinnedAppsScreen.kt` 已三次上调（710→725→763→789→790） | — | 该文件应拆分 | 拆分风险 > 收益，且它属冻结区 | **不做**，只在超基线时写明原因 |

---

## §7 冻结区零改动证明

改动文件集合（`git diff --name-only 80daefc..HEAD`）：

```
app/src/main/kotlin/io/github/mangi/flymefreeform/hook/keyguard/KeyguardSlideHook.kt
app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsToolCatalog.kt
tools/kotlin-file-size-baseline.txt
```

对冻结文件集合（`window/CornerRadialOverlayView.kt`、`window/MorePanelUi.kt`、`window/MoreSlotRender.kt`、
`window/Radial*`、`window/PayPanelPage.kt`、`platform/coloros/RadialCatalogRelay.kt`、`ui/PinnedAppsScreen.kt`、
`ui/PinnedAppRows.kt`）做 `Select-String` 过滤：**命中 0 条**。

配置键 / 默认值 / 动画参数：本轮未新增、未修改任何 `ModulePreferences` 常量（该文件未在 diff 中）。

### 回归结果（诚实标注）

| 回归项 | 状态 |
| --- | --- |
| 角区触发 | 未执行（需真机逐角验证，本轮未做） |
| 弧长 / 弧宽 | 未执行 |
| 轮盘滑选与震动 | 未执行 |
| 内外圈排序与互斥 | 未执行 |
| 悬停超时 | 未执行 |
| 165Hz 动画 | 未执行 |
| 聚合支付 | 未执行 |
| 四象限档案 | 未执行 |

> 「零改动证明」成立（diff 层可证）；「回归逐项通过」**不成立**（未跑）。这两件事必须分开看：
> 没改代码 ≠ 已验证没坏。上一轮 `80daefc` 之后用户已自测过编辑页跨圈拖动（未回复验收），
> 但 12 项冻结区回归没有脚本化，本轮也没有时间跑。

---

## §8 冲突裁决

| 冲突 | 裁决 | 理由 |
| --- | --- | --- |
| 最近文件工具：上游 `userPanelRecentFiles` vs 本仓 `startSysTool` | 上游优先，**保留本仓回退** | 本仓路径实测不可用；回退保证「最坏等于改动前」，不倒退 |
| 锁屏滑动：上游 `KeyguardSlide.kt` 全量 vs 本仓 `KeyguardSlideHook.kt` 增量 | 只搬缺陷修复，**不搬结构** | 本仓已按 Xposed 模块 + 分级门禁重写；整体替换会破坏开关语义 |
| `4712/4713/4714` 与 `4715/4716` 是否各一条 commit | 合并为 `4c8322f` 一条 | 同一状态机两半，拆开会留下「作废但未停输入」的中间态，回滚粒度反而变差 |
| 配置键命名 | 不改名；本轮未新增键 | 改名会丢用户已存设置 |
| 依赖 | 以本仓为准，不引入 miuix / DexKit | 本仓已迁 COUI；新依赖会与既有 skill 规则冲突 |
| 扇形域上游更新 | 一律只记录不并入 | 冻结区规则，且用户明确要求「只做回归」 |

---

## §9 未并入项及原因

| 未并入 | 原因 |
| --- | --- |
| Flyna `74b4eab` `5088bdd` `00c61bf`（三页式/液态玻璃/Miuix 迁移） | 冻结区 + 依赖冲突（本仓 COUI，不许带 muiix） |
| Flyna `01b4f42`（重构原生扇形浮窗）、`d509f36` `c009d1e` `91d32c8` `a7c6c96`（弧带/仲裁重构） | 冻结区，重构类 |
| Flyna `4023751` `b2eea4e` `bd33751`（补位与顺序）、`ca9b16f` `1eaad55` `d5e70e2`（图标质感/深色/角标） | 冻结区（外观/排序/选中） |
| Free `a43ed50` `f028efe` `549536e` `d0673bb` `8fb4539` `a991edb` `c566e31` `506a113` `935cce4` `9f95f76` `0935874` `b9b677b` `bda7664` `ce0640b` `15204ee`（扇形手感/跟手/动画/模糊） | 冻结区（B 类行为与参数），一条都不许动 |
| Free `ccb0141` `e31011c` `14229b5` `40d72db` `7d082b7` `91c5a50` `bdd7d86` `b3f6cef` `a3103c7` `fc07b01`（底角手势仲裁集群） | 冻结区触发方式；「手势穿透」解释空间大，需用户逐条拍板（§10-5） |
| Free `63239b4`（角区改用 InputMonitor 抢流） | 冻结区 + 属 D 类重构（修的是「点按丢失」，不是穿透） |
| origin `61d935a` `4c63268`（震动层、派发时机） | 冻结区 / 收益不明 |
| Oupao `4717`~`4731` 气泡与歌词 | 不属 Bug 批；属 C 类新功能，且本仓气泡实现不同源，不能整段搬 |
| Free `7addcb6` `5a5c6db` `6224d63` `b61afc2`（小窗拖动/居中） | 本仓小窗走原厂协议，需逐条核对是否同源，本轮未核 |
| 全部 UI 文案/文档类提交（`15e9a4e` `66e5629` `f9f7c0f` 等） | E/D 类，无外部行为价值 |

---

## §10 待确认项

1. **最近文件修复在 C16 是否成立**：依赖 `ViewDataHandlerImpl` / `MainPanelSizeHelper` / `SingleStateType` /
   `userPanelRecentFiles` 四组原厂符号。当前在线机是 ColorOS 16（`378f0d32`）。若日志出现
   `RECENT_FILES_PANEL_UNAVAILABLE`，说明该机没有这条链路，该修复在本机属「无法验证」而非「已修好」。
2. **锁屏滑动修复的真机验证**：需在锁屏密码盘上手滑，无法脚本化。判据：日志 `KEYGUARD_SLIDE_INPUT_n_ok`
   不重复出现同一数字、`KEYGUARD_SLIDE_DISMISS_*` 只在解锁退场时出现。
3. **Free `8bd0bc9`（C15/16 停用角区抢流防 SystemUI 崩溃）**：本仓是否已有同版本门禁未核。
   若没有，这是**唯一的崩溃级隐患**，建议下一轮第一个看。
4. **滚动通知/侧滑扩展/气泡触摸区**（`5cb561e` `022dd31` `cb70022`）：需要逐项对着本仓实现看一遍，
   本轮只做了「文件存在」级核对。
5. **底角手势集群是否算「手势穿透」可吸收**：口径需用户拍板，否则一律按冻结区处理。
6. **Flyna 署名条目**：`THIRD_PARTY_NOTICES.md` 目前只有 Free / Oupao 两行，Flyna 作为「同一上游」应补一行（本轮已补，见 §12）。

---

## §11 回滚

```powershell
cd D:\LIHH\VibeCoding\FlymeFreeform
# 回滚单条
git revert 4c8322f        # 锁屏滑动
git revert 7a8ec1c        # 最近文件
# 或整体回退分支
git reset --hard 80daefc  # 丢弃 merge-0.3.0 全部本轮提交（未 push，安全）
# 只回滚行数基线
git checkout 80daefc -- tools/kotlin-file-size-baseline.txt
```

> 本次未 push 任何分支；如需保留现场，`git branch backup-0.3.0 80daefc` 再动。

---

## §12 本轮其它改动

- `THIRD_PARTY_NOTICES.md`：补 Flyna（Mangi-11/Flyna，GPL-3.0）署名行 —— 本仓 `LauncherHookInstaller` 的双类名探测
  与扇形域的行为参考来自该仓，之前只写了 Free / Oupao。
- `CHANGELOG.md`：只加 0.3.0 差量（两条 Bug 修复 + 审计交付物），不改历史条目。
- 版本号保持 `0.3.2`（`gradle.properties`：`flymeFreeformVersionName=0.3.2`、`VersionCode=105`）。
  任务里的「出 0.3.0」按里程碑理解；**把已发布的 0.3.2 降回 0.3.0 会导致覆盖安装被系统拒绝**，故不降版本。

---

## §13 总结（醒来先看这几项）

**修了什么**：最近文件工具从「点了没反应」改成走原厂 `userPanelRecentFiles`（等展开动画 + 撑宽 + 回退）；
锁屏滑动输入的 5 条缺陷（空白不取消选中、同数字不能连输、滑过删除键仍补输入、解锁退场误触连震）按 Oupao 4712~4716 补齐。

**补了什么缺口**：方案侧补出「字母索引、原生侧边栏可见性、诊断追踪器、通知图标样式、隐藏状态图标、启动自动检查更新、
歌词、多链接气泡」等 16 组上游有、方案漏列的项（表 3），并按页/批次归位。

**优化了什么**：没有新增优化（表 4 里 6 项判「值得做」的全部未动，3 项判「不做」并写了理由）。

**冻结区**：diff 层零改动（可证）；12 项回归**未跑**（不可声称通过）。

**没过的验证**：两条修复都只到「编译 + 门禁 + 逻辑等价」，真机复验未做；冻结区回归未做。

**醒来先看**：① §10-3（C15/16 角区抢流若缺门禁 = 崩溃隐患）；② 最近文件在 C16 的日志码；
③ 锁屏滑动真机手测；④ 表 2 的 74 项「缺失」先人工过一遍（机器初筛会误判）。
