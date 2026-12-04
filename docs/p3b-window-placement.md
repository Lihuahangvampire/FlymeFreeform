# P3-B：横屏落点 + 贴边浮标数量

> 状态：已实现、已真机验证，随 `0.3.0-p3.4` 一并交付。
> 参考实现：`Hoerire/Free` 的 `LandscapeZoomSideHook.kt`、`launch/FloatHandleLimitHook.kt`。
> 取舍：两项都是「系统算完再改」的轻改，不接管创建、不接管动画，撤钩即回原样。

## 1. 为什么先做这两项

P3-A 系列解决的是「怎么把应用变成小窗」（数量上限、边缘拖动、轻量打开）。窗口真出来以后，
用户第一眼看到的是**位置**：横过来用的时候小窗永远压在某一侧，想换边只能手拖；而小窗贴边收起后
原厂手机只留 2 个浮标，第 3 个会把最早那个挤掉。两件事都不涉及窗口生命周期，风险最低、收益直接，
所以排在 P3-B 最前面。

## 2. 横屏小窗位置（P3-B1）

### 2.1 落点是谁算的

`com.android.server.wm.OplusFlexibleTaskLayoutPolicy` 的三个方法：

| 方法 | 时机 |
| --- | --- |
| `calcLaunchBounds` | 新开小窗时算初始位置 |
| `layoutLaunchBounds` | 已有窗口重新布局 |
| `layoutLaunchBoundsWhenDisplayChanged` | 转屏 / 换分辨率 |

三者都有 `Rect` 参数，都是「算完把结果写进这个 Rect」。做法统一：`chain.proceed()` 之后，
把 Rect 的 x 改掉，y / 宽 / 高 / 层级 / 动画一律不碰。

### 2.2 两个必须绕开的坑

1. **不能靠候选区列表判屏幕范围**。Screen 上只有一个小窗、没有其他候选时，候选区列表是空的，
   系统直接走默认落点。所以横竖屏判断读策略对象自己的 `mScreenWidth` / `mScreenHeight`，
   边界用 `mWindowBounds`。
2. **Rect 是布局尺寸，不等于看得见的宽度**。窗口还会按 task scale 缩小显示，右侧落点必须用
   `width × scale`，否则按布局宽度推会离屏幕边差 500+ 像素（Free 原始实现的注释里也是这个结论）。
   scale 的取法：先试参数对象的 `getScale()`，再试 `getWrapper().getExtImpl().getScale()`，
   都取不到按 1 处理。

### 2.3 参数

| 项 | 值 | 说明 |
| --- | --- | --- |
| 选项 | 跟随系统 / 靠左 / 靠右 | `zoom_landscape_side_v1`（0/1/2） |
| 生效条件 | 横屏（宽 > 高）且非「跟随系统」 | 竖屏落点是 ROM 按触发热区算好的，动它反而别扭 |
| 贴边留缝 | `SIDE_MARGIN_DP = 36f` | 贴物理边缘会被屏幕圆角与阴影裁掉 |

### 2.4 真机验证

```
ZOOM_SIDE_ENTER_calcLaunchBounds
ZOOM_SIDE_SKIP_PORTRAIT_1440x3168      ← 竖屏不接管
ZOOM_SIDE_APPLIED_1_x144_3168x1440     ← 靠左：x = 36dp × 4 = 144px
ZOOM_SIDE_APPLIED_2_x2160_3168x1440    ← 靠右：3168 − 可见宽 − 144 = 2160
```

同一台机器、同一个应用（LSPosed 管理器，通知栏点开）：系统默认落在右侧，选「靠左」后落到左侧，
选「靠右」回到右侧且留 144px 缝。证据：`docs/evidence/p3.4-landscape-left.png`、
`docs/evidence/p3.4-landscape-right.png`。

> 注意：`ZOOM_SIDE_ENTER_*` 是刻意留的入口诊断。改这一块最容易踩的坑不是算错，而是
> 「方法压根没被调」——比如复用已有 task 就不再走 `calcLaunchBounds`。没有这行日志，
> 分不清是算错还是没进来。

## 3. 贴边浮标数量（P3-B2）

### 3.1 上限从哪来

`com.android.server.wm.FloatHandleController#getLimitMaxFloatNum()` 返回字段
`mLimitMaxFloatNum`，该字段在 `loadResource()` 里按机型写死（手机 2 个）。

### 3.2 为什么挂两处

这个 getter 很可能被内联（OEM 编译期优化），改返回值不一定生效。所以在加浮标的入口
`updateInfoMapForAdd` 里也把缓存字段先改成设置值 —— 两条路任一生效即可：

- `getLimitMaxFloatNum()`：返回值改成设置值；
- `updateInfoMapForAdd(...)`：进去之前把 `mLimitMaxFloatNum` 从 2 改成设置值。

字段查找按名精确匹配 `mLimitMaxFloatNum`，找不到再按「含 limit/max/float」的 int 非静态字段兜底。

### 3.3 参数

| 项 | 值 | 说明 |
| --- | --- | --- |
| 选项 | 跟随系统 / 1 / 2 / 3 / 4 / 5 / 6 | `float_handle_max_v1`（0..6） |
| 生效条件 | 非 0 且小窗大类总闸开启 | 0 = 跟随系统，两条路都不插手 |

### 3.4 真机验证

把 LSPosed 小窗拖到左边缘收起（浮标出现在屏幕左边），日志出现：

```
FLOAT_HANDLE_INSTALLED_g1a1
FLOAT_HANDLE_LIMIT_PATCH_2_TO_4
```

即加浮标时系统缓存值从 2 被改成 4。`g1a1` 表示 getter 与 add 入口两条路都挂上了。

## 4. 接入方式

两个 Hook 都在 `SystemServerHookInstaller.install()` 里安装，位置在 `ActivityStarterZoomInjector`
之后 —— 它们只改布局与计数，与启动链路无耦合：

```kotlin
ZoomLandscapeSideHook(module, configuration).install(classLoader)
FloatHandleLimitHook(module, configuration).install(classLoader)
```

配置层新增两个键 + 两个派生属性（都受 `category_zoom_enabled_v1` 约束）：

```kotlin
val zoomLandscapeSideActive: Boolean
    get() = categoryZoomEnabled && zoomLandscapeSide != DEFAULT_ZOOM_LANDSCAPE_SIDE
val floatHandleMaxActive: Boolean
    get() = categoryZoomEnabled && floatHandleMax > 0
```

UI 侧是小窗页的一张卡「小窗位置与数量」（`ZoomPlacementCard`），两个 COUI spinner：
「横屏小窗位置」与「贴边浮标数量」，页首小窗大类总闸关闭时整卡不摆出来（0.3.0 起）。

## 5. 回滚

两项都是纯被动改写：关掉对应开关 → 派生属性为 false → 钩子直接 `proceed()` 原值；
把小窗大类总闸关掉 → 连配置都不读。不需要重启 zygote，也不需要回滚安装。
