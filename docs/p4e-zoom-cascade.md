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
