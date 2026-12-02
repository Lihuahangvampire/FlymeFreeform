# P4-E 小窗叠放自动错开

## 问题

把「同时最多小窗数」调到 3 个以上之后，新开的小窗顶边经常和已有小窗落在同一个高度上，
看上去就是「全叠在一处」，只能靠手拖。ColorOS 自己的布局策略只做**横向**让位
（`calcLaunchBounds` 里按已有小窗的左右位置挪），纵向没人管。

## 做法

挂 `com.android.server.wm.OplusFlexibleTaskLayoutPolicy` 里**真正被调用**的那批落点方法
（`calcLaunchBounds` / `layoutLaunchBounds` / `layoutLaunchBoundsWhenDisplayChanged`，
和横屏落点是同一批），**系统算完之后**只改那个 Rect 的 `top`：

```
step = 可见高度 × 12%（夹在 60~240 px）
从系统给的 top 开始，最多往下试 12 次：
    有「横向与本窗重叠」的小窗，其 top 与当前 top 差 < step/2 → 再往下挪一格
    否则停
挪出可用范围 → 整体放弃，保持原样
```

- **只挪 y**：宽高、缩放、动画都不碰，和横屏落点（`ZoomLandscapeSideHook` 只改 x）是同一处、同一套路；
- **可用范围不靠猜**：从策略对象自己的 `mWindowBounds` / `mStatusBarFrame` / `mNaviBarFrame` 读，
  底部导航栏占满一行时还会把下限抬到导航栏之上；
- **只跟横向重叠的窗比**：左右分开摆的两个窗在同一高度完全正常，不该被推开。

## 为什么不再挂 `avoidOverlappingAreas`

最初挂的是 `avoidOverlappingAreas(Rect, List, int, float, int)`。真机（17.0.1）验证：

- 钩子装上了（`ZOOM_CASCADE_INSTALLED`），但**一次入口日志都没有** —— 这个方法在本 ROM 的
  小窗开窗路径里根本没被调用；
- 同时 `calcLaunchBounds(Rect, ArrayList<FlexibleTaskInfo>, Boolean, FlexibleTaskInfo, Integer)`
  每次开小窗都会被调进来（`ZOOM_SIDE_ARGS_calcLaunchBounds_pc5_Rect-ArrayList-Boolean-FlexibleTaskInfo-Integer`）。

所以改成挂这批落点方法。第二个参数就是「已有小窗」列表（`FlexibleTaskInfo` 包装类），
矩形按 `getBounds` / `getLastBounds` / `getWindowBounds` / `mBounds` 依次反射取；
取不到就跳过该项，不猜。

## 为什么没有单独开关

错开只对「同时存在多个小窗」有意义。上限是 1（一次一个小窗）或 0（跟随系统、原厂几格就几格）时，
它本来就不该介入。所以生效条件是：

```
小窗大类总闸开  &&  同时最多小窗数 ≥ 2
```

想关掉错开，把上限调回 1 即可 —— 少一个开关，也少一处「开关关了但行为还在」的可能。

## 安全阀

| 情况 | 行为 |
|---|---|
| 类或方法找不到（换 ROM） | 打 `ZOOM_CASCADE_NO_METHOD` 后不装，等于原厂 |
| 一个小窗信息都读不到矩形 | `ZOOM_CASCADE_NO_SPANS_<方法>`，不动矩形 |
| 读不到 `mWindowBounds` | 直接返回，不动矩形 |
| 算出越界 / 上下限倒挂 / 尺寸为 0 | 返回 null，不动矩形 |
| 钩子内部抛异常 | `ExceptionMode.PROTECTIVE`，异常不越过钩子边界 |

日志（每种结果只报一次）：`ZOOM_CASCADE_INSTALLED_n<方法数>`、
`ZOOM_CASCADE_applied_n<个数>_<新top>`、`ZOOM_CASCADE_NO_CONFLICT_t<top>_o<个数>`、
`ZOOM_CASCADE_SKIP_RANGE_t<top>_o<个数>`、`ZOOM_CASCADE_GATE_inactive`。

## 真机怎么验

1. 小窗数上限设 4，连续开 4 个不同应用的小窗；
2. 头两个应该还是一上一下错开至少 `step`，而不是四条顶边齐平；
3. 上限调回「跟随系统」，同样的操作应该回到「叠在一处」的原厂样子（证明开关真的在起作用）。

> 注意：用 `adb shell input` 注入的滑动**到不了**扇形图标 —— 角区手势一旦 `pilfer()`
> 接管指针，注入的事件流就被截断成「按下即抬起」，扇形刚呼出就收。所以这一步必须用手指做，
> 自动化只能验到「钩子挂上、参数对得上」。
