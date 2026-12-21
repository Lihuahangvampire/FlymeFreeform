# P3-A2 窗口手势：边缘拖动变全屏 + 横条沉浸

> 移植来源：Free 4.1.5 `hook/EdgeDragFullScreenHook.kt`、`hook/NavigationHandleImmersiveHook.kt`
> （GPL-3.0）。判定改为受本项目「小窗 / 系统」大类总闸约束，日志与反射工具统一走本仓库约定。

## 1. 边缘拖动变全屏（小窗页）

系统只在小窗**底部**注册了缩放区与「最大化区域」，左右两侧的缩放区只在全景工作台 /
小屏多比例机型上生成。所以「左右拖不动」不是手感问题，是那条触摸区根本没注册。

用户可见口径（文案已按此改写，别再写成"拖到屏幕边缘"）：

> 手指按在小窗的**左边缘或右边缘**，往外（朝屏幕外侧）拉一小段再松手，这个窗口就变成全屏 ——
> 不用拖到屏幕边上。系统原本只认窗口底部那块区域，左右两侧按了没反应。

实现上「拉开一小段」= 12dp（`OUTWARD_DP`），判定的是「被拖在手里的那条边有没有朝屏幕外移动」，
不是「窗口有没有贴到屏幕边界」。

补三处，缺一不可：

1. `FlexibleCaptionViewTouchRegionMgr#updateTouchRegion`：**只有系统原生左右缩放热区完整覆盖
   本轮几何时才不叠加**（不能只看“非空”：全景工作台 / 小屏多比例机型会填充
   `mLeftEdgeScaleBoundRegion` / `mRightEdgeScaleBoundRegion`，但实测内侧仅约 5dp）；覆盖
   不足时按当前窗口几何把左右两条并进 caption 的
   `mRegion`（不并进去，触摸到不了 caption，后面改判也没机会执行）：
   - 侧边带宽 = 窗口宽度 4%，夹在物理 8~16dp（按窗口缩放折算回本地 px）；
   - 顶部 = `max(系统工具栏实际底部 + 本地 56dp, 窗口高度 12%)`；
   - 底部让位 = `max(剩余高度 20%, 本地 64dp)`，与 ColorOS 各屏幕参数类自身的规则一致；
2. `getFlexibleTaskActionFlag`：原始返回 0（不在任何缩放区）且落在本次注入的同一份几何里时
   改判为 5 / 7；
3. `FlexibleTaskScaleManager#isInMaxingRegion`：只看「被拖的那一侧是否朝屏幕外走」，
   超过 12dp 即判定最大化，松手由系统自己的 `fullScreenByScale` 全屏。

口径细节（都是 Free 实测踩出来的，别自行"优化"）：

- **纯函数 `EdgeDragGeometry` 独立计算几何并有单测**：竖屏、横屏、不同 density/缩放下
  自动跟随，不再写死 12/72/96dp 这类只在 PKJ110 上验证过的数值；
- **侧边宽度与物理 dp 夹取都除以窗口缩放**，顶部应用栏预留、底部最小让位用应用本地 dp
  （只乘 density），两者不能混；系统工具栏底部优先取 `getToolbarModeFrame().height`，
  取不到时退回 `mTopHandleMoveRegion.bottom` / 40dp；
- **原生热区优先但不盲信非空**：先让 `chain.proceed()` 算完；只有系统原生左右 Rect 的
  内侧带宽、顶部和底部范围都完整覆盖本轮自适应几何时才跳过自定义侧带。PKJ110（C17）
  实测原生内侧仅约 5dp（20px），不足以替代所需带宽，因此仍会补上自适应侧带，避免边缘拖动
  退化成极窄热区；其他原生热区更完整的机型则不会重复叠加；
- **按任务记「这次拖的是哪一侧」**：横屏窗口小，实际抓到的是角上的 4/6 而不是侧边 5/7，
  不记的话只能退回「离屏幕中心」，横屏就迟钝；
- 一次拖动 = 连续一串询问，间隔 > 400ms 视为重新起手，否则起点永远是第一次触碰的位置。

不改窗口尺寸、不自己执行全屏 —— 动作仍由系统完成，所以关掉开关不会留中间态。

## 2. 横条沉浸（系统页）

系统自带的「隐藏手势指示条」是把整条导航栏连同 inset 一起撤掉，应用会重新布局、内容下沉。
这里不动 inset、不动布局，只让 `OplusNavigationHandle` **空闲时不绘制**：

- `onDraw(Canvas)`：空闲时拦截返回 null = 跳过这一次绘制，View 自身透明；
- `handleValidTouchEvent(MotionEvent)`：ColorOS 自己把底部手势区的触摸喂给这里，
  收到就 `invalidate()` 显示，抬手 1200ms 后收回空闲态。

不改 `setAlpha` / 可见性：`setAlpha` 被厂商重写、与长按动画共用同一条属性，外部改会被
下一帧动画采样覆盖；`onDraw` 每帧都被问一次，判定永远最新。

官方开关开着时这条 View 通常根本不创建或绘制，钩子自然不生效，不会有「又隐藏一次」的副作用。

## 3. 新增公共件

`hook/OemReflect.kt`：按「方法名 + 参数个数」找方法、按字段名读字段（沿父类链），
结果带缓存、异常一律返回 null。移植 Free 的三个 Hook 都要这套东西，之前每个 Hook 各写一份
`declaredMethods.firstOrNull {...}`，这次统一收口。

## 4. 验收

| 项 | 状态 |
| --- | --- |
| system_server 侧三个方法全部挂上 | ✅ 日志 `EDGE_DRAG_INSTALLED_n3` |
| SystemUI 侧 onDraw + touch 都挂上 | ✅ 日志 `NAV_HANDLE_IMMERSIVE_INSTALLED_draw=true_touch=true` |
| 横条沉浸：回桌面空闲时横条不绘制 | ✅ `docs/evidence/p3.2-nav-handle-hidden.png` |
| 横条沉浸：手指按到底部立刻出现 | ✅ `docs/evidence/p3.2-nav-handle-revealed.png`（按住不放时截屏） |
| 小窗页出现「边缘拖动变全屏」且能持久化 | ✅ `docs/evidence/p3.2-zoom-gesture-card.png` |
| 系统页出现「横条沉浸」 | ✅ 同批截图 |
| 设上限 2 后连开 3 个小窗被收到 2 个 | ✅ 用户真机实测「正常」 |
| 边缘拖动真正把小窗变全屏 | ⏳ 需真实小窗手拖（注入手势开不出小窗） |

## 5. 未做（属后续批次）

- 长按静音：需要整套「窗口静音」基础设施（`WindowMuteEvents` + 任务移除回收 + 关窗回收），
  不是单独一条 Hook，放 P4 随 oupao 的窗口能力一起做；
- 横屏小窗位置（跟随 / 靠左 / 靠右）：Free 的 `LandscapeZoomSideHook`，独立一批；
- 浮窗手柄数量上限（`FloatHandleLimitHook`）。
