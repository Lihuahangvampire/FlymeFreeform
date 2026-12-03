# P4-E 小窗叠放自动错开

## 问题

把「同时最多小窗数」调到 3 个以上之后，新开的小窗和已有小窗几乎落在同一个高度上，
看上去就是「全叠在一处」，只能手拖。ColorOS 只错开一点点（实测相邻两窗只差 96px），
而且它错开是为了横向让位，纵向没有可配置的步长。

## 落点：`avoidOverlappingAreas(Rect, ArrayList<Rect>, int, float, int)`

反编译 `/system/framework/oplus-services.jar` 的 `com.android.server.wm.OplusFlexibleTaskLayoutPolicy`
逐个排除后的结论：

| 方法 | 真机实测 | 结论 |
| --- | --- | --- |
| `calcLaunchBounds(Rect, ArrayList, boolean, FlexibleTaskInfo, int)` | 每次开窗都进 | 第二个参数是 **`displayBoundsList`**（元素是 `Rect`，屏幕可用账），`FlexibleTaskInfo` 才是这一扇窗的信息 |
| `calcRectAfterAvoidance(...)` | 只在拖拽分享、动画里被调 | 开窗路径不走 |
| `avoidOverlappingAreas(Rect, ArrayList, int, float, int)` | 开窗时进，第 2 个窗时 list size=1 | **可用**：list 就是已有小窗的落点矩形，第 4 个参数是本次布局的 scale |

判据是探针日志的 size 变化：第 1 个窗 `l0[]`、第 2 个窗 `l1[Rect]` —— 屏幕账不会随开窗数变化，
所以这个 list 只可能是「已有小窗」。

```
ZOOM_PROBE_avoidOverlappingAreas_pc5_tRect/ArrayList/Integer/Float/Integer_l1[Rect]_f0.80833334_r234,462,1674,3022
```

## 坐标：左上角锚点，可见高 = 高 × scale

真机量过（截图逐行取跳变）：

- launch 矩形 `[234,462][1674,3022]`、scale `0.80833334`；
- 截图里窗口可见上沿 **正好 462**、下沿 **2771 = 702 + 2560×0.8083**（错开后）。

也就是说 **`rect.top` 本身就是可见上沿**，只有宽和高要乘 scale。所以错开一步只需要改 `rect.top`：
宽、高、缩放、圆角、动画一个都不碰。

## 算法

```
step = 可见高度 × 12%（夹在 60~240 px）
可见坐标下的已有小窗 = (left, top, left + w×scale, top + h×scale)
从系统给的 top 开始往下试，最多 12 次：
    横向与本窗重叠、且 top 差 < step/2 → 再往下挪一格
    否则停
往下放不下（越过 topMax）→ 改成往上试，规则一样
上下一格都放不下（余量 < 60px）→ 保持原样，宁可叠着也不挪进状态栏/导航栏
```

- 可用范围不靠猜：`mWindowBounds` / `mStatusBarFrame` / `mNaviBarFrame` 都从策略对象自己读；
  底部导航栏占满一行时，下限抬到导航栏之上；
- `topMax = bottom - 可见高度` —— p4.10 的错就在这儿：scale 读成 1.0，`visibleHeight` 按 2560 算，
  `topMax` 被压到 432，明明还有 600 多像素余量却判定「放不下」。现在 scale 取第 4 个参数
  （实测 `0.80833334`），`topMax` 回到 923；
- 只跟「横向重叠」的窗比：左右分开摆的两个窗同高完全正常，不该被推开。

## 真机验收（PKJ110 / 17.0.1）

开两个小窗后的日志与结果：

```
ZOOM_CASCADE_applied_from462_next702_o1_s0.80833334_h2069_max923_b2992
任务 bounds： [138,366][1578,2926] 与 [234,702][1674,3262]
```

- 第 1 窗可见上沿 366、第 2 窗 702，错开 336px（原厂只有 96px）；
- 第 2 窗可见下沿 2771 < 2992，完整落在可用区域内（launch 底 3262 超出屏幕不影响显示，
  因为缩放是左上角锚点、只取可见部分）；
- 首窗无其它小窗时不进入逻辑（`ZOOM_CASCADE_NO_OTHERS`），落点与原来一致。

## 怎么验

1. 小窗页把「同时最多小窗数」调到 3 个以上（选「跟随系统」不生效）；
2. 开第一个小窗 → 看 `ZOOM_CASCADE_NO_OTHERS`，位置应与原厂一致；
3. 开第二个小窗 → 看 `ZOOM_CASCADE_applied_from<旧top>_next<新top>_o1_s<scale>_h<可见高>_max<上限>`，
   截图确认两窗可见上沿相差接近 240px 以上且都没被底栏压住。

注意：扇形选图标那一步必须用手指，`adb shell input` 注入的滑动会被 `pilfer()` 截断成
「按下即抬起」，`sendevent` 直接打 `/dev/input/event8` 也不触发系统手势。

## 可调幅度（p4.13）

p4.12 的 336px 是按「可见高 12%」算出来的固定值，换个屏幕或把数量调到 6 个以上就不合适：
纵向能拿来错开的余量 = 可用底边 − 首窗顶边，本机只有 **140dp**，数量越多每档分得越少。

### 单位与口径

- **单位 dp**（括号里标 px）。设置页与钩子都用 dp 算，避免「设置页写 62dp、钩子当 62px」。
- 设置页屏高取 `Resources.getSystem().displayMetrics.heightPixels / density`；本机 3168 / 4.0 = **792dp**。
  小窗几何按本机实测比例估（可见高 0.653×屏高 = 517dp、首窗顶边 0.1155×屏高 = 91dp、
  可用底边 0.9445×屏高 → 748dp）。钩子侧有真实测量值（2069px / 366px / 923px），除 density 后用同一个函数。
- 公式：`stepMax = clamp(余量/(数量-1), 24dp, 可见高×25%)`；
  `推荐 = clamp(可见高×12%, 24dp, stepMax)`；存 `0` = 跟随推荐；越界夹取；距推荐 ≤ 量程 3% 吸附。

### 本机分档（屏 792dp / 可见 517dp / 余量 140dp）

| 数量 | 量程 | 推荐 |
|---|---|---|
| 2 | 24–129dp | 62dp（248px） |
| 3 | 24–70dp | 62dp |
| 4 | 24–46dp | 46dp（184px） |
| 5 | 24–35dp | 35dp（140px） |
| 6 | 24–28dp | 28dp |
| ≥7 | 24dp | 24dp（贴到下限，余量已不够） |

推荐数量 = 推荐步长还放得下的最大个数 = `余量/62 + 1 = 3`，所以设置页「同时最多小窗数」下面
直接写「本机屏高 792dp，推荐 3 个（此时错开 62dp 最舒服）」，不再单列一行「11 扇放不下」的提示。

### UI

- 「小窗」页第二张卡里，数量 spinner 下面多一条无级滑条「叠放错开幅度」；
- 滑轨上只画一个圆点（推荐值），靠 COUI `SliderPreference` 的 `keyPoints` + 磁吸实现，
  不做步进圆点；拖到推荐点 ±3% 自动吸附；
- 数量 < 2（含「跟随系统」）时置灰不隐藏，避免用户以为功能消失。

### 钩子

`FloatCascadeHook` 在 `avoidOverlappingAreas` 里：

1. 首窗（list 为空）时把 `rect.top` 记为基准顶边（`firstTop`，px）；
2. 进 `CascadeStepRange.of(可见高/density, 基准顶边/density, topMax/density, 数量)` 得量程；
3. `resolve(设置里的 dp)` 得实际 dp，乘 density 回 px 传给 `cascadedTop(stepPx = …)`；
4. 日志尾部多一段 `_st<步长px>`，例：`..._h2069_max923_b2992_st184`。

### 验收

- 单测 `CascadeStepRangeTest`（10 例）覆盖分档表、推荐数量、吸附、夹取、`of()` 与 `estimate()` 口径一致；
- 真机：设置页显示「46dp（184px）/ 推荐 3 个（62dp）」，拖动 → 38dp（152px）落盘后切页仍在；
- ~~待用户手指开两窗确认实际偏移~~ → 见下节，首版不通过。

## 锚点：为什么是邻居的 top，不是系统给的 top（p4.15）

p4.13 装机后实测四扇顶边 369/476/583/681（≈原厂 96px 间距），错开等于没生效。日志：

```
applied_from462_next646_o1 ... _st184_n4_ot366
applied_from742_next923_o1 ... _st184_n4_ot646
applied_from1019_next651_o1 ... _st184_n4_ot923
```

两条硬事实：

1. **`others` 里永远只有一扇窗**（`_o1`，`_ot` 只有一个 top）。它是这次要避让的那个邻居，
   不是全部小窗；所以链式下挪只能相对一个邻居做，靠「数个数」推序号的路子走不通。
2. **系统给的 `top` = 邻居 top + 96**（原厂自己的级联间距）。从 `top` 再加一整档，每扇多偏 96，
   链式累积成 462→646→923（被 topMax 夹住）→1019 越界，最后一扇往回找空位落到 651，
   正好压回第二扇身上。

修法（`CascadePlacement`）：

- 锚点 = `others` 里最靠下的 `top`（多邻居时取 max，天然就是链尾）；
- 第一个候选 = `anchor + step`，不再从 `top` 起算；
- 容差保持一整档：`|邻居 top − 候选| < step` 就算没分开，继续往下补到整档。

副产品（`FloatCascadeHook`）：首窗基准兜底改成 `windowBounds.height() × WINDOW_TOP_RATIO`（≈366px），
不再拿当前 top 当基准；日志尾部加 `_n<数量>`、`_ot<邻居 top>`。

真机结果（1440×3168、step 184px、topMax 923、底栏 2992）：

| 第几扇 | 系统给的 top | 应用后 |
| --- | --- | --- |
| 1 | 366 | 不动（基准） |
| 2 | 462 | 550 |
| 3 | 646 | 734 |
| 4 | 830 | 918（下沿 2987，未碰底栏） |

截图逐行量暗带起始行，正好 366 / 550 / 734 / 918，每档 184px。
