# P3-A1 小窗数量上限与应用准入

> 移植来源：Free 4.1.5 `hook/launch/FlexibleWindowLimitHook.kt`（GPL-3.0）。本项目按自己的
> 门禁模型（模块总闸 → 小窗大类总闸 → 功能开关）与日志约定重写，未整段复制。

## 1. 两个子功能

| 子功能 | 系统挂点 | 开关 |
| --- | --- | --- |
| 同时最多小窗数 | `getMax*Num/Count` 系列 getter + `handleExceedLimitFlexibleTask` 入参 | 小窗页「同时最多小窗数」（跟随系统 / 1–12） |
| 解除应用准入限制 | 三处 `isSupportFlexibleWindow` | 小窗页「解除应用准入限制」（默认关） |

两者互不依赖：只想放开原厂黑名单、不想动系统个数，就把数量留「跟随系统」。

## 2. ColorOS 17 的数量判据（本项目实测）

`FlexibleTaskController#handleExceedLimitFlexibleTask` 的退场个数是两路取大：

```
max(0, allVisibleWindowSize - maxNum)   与   max(0, flexibleTasks.size - maxFlexibleTaskNum)
```

- `maxNum` 来自 `getMaxWinNum`，语义是「总可见窗口上限」，把全屏任务、迷你窗、分屏选择都算进去；
- `maxFlexibleTaskNum` 才是「几个浮动窗口」。

设置 ≤ 4 时前一路恰好不触发；一旦设到 5 以上，前一路就会替用户踢窗口 —— 这是「上限拉到 10 不生效」的真因。

**做法**：`getMaxWinNum` 在 SDK ≥ 37 上**只抬参不改返回**（改返回会让「一个全屏 + 一个小窗」
立刻判超限，扇形一呼出就收窗），真正超限时在裁决入口把 `maxNum` 抬到当前可见数，
让前一路恒为 0；数量完全由 `getMaxFlexibleTaskNum` 的覆盖值决定。

## 3. 踩到的两个真问题（都已在代码里堵死）

### 3.1 getter 里反射查任务表 -> system_server 挂死

第一版在 `getMaxFlexibleTaskNum` 的钩子里调控制器 `getAllFlexibleTask(0)` 数迷你窗，用来做
「迷你窗不占额度」。真机表现：设置 2 后连开三个小窗，`adb` 立即掉线，设备在 USB 层仍枚举
`ADB Interface` 但 adbd 不再应答，六分钟不恢复 —— system_server 卡死。

原因有两层：这些 getter 会互相调用（`getAllFlexibleTask` 内部也会问上限），钩子里再进一次
= 递归；而反射查询本身是在窗口锁里读 OEM 私有状态，等于交叉取锁。

**改法**：

1. getter 钩子只读一个 `AtomicInteger`，不再反射、不再取锁；
2. 迷你窗数量改在超限裁决入口由**已经物化好的 `flexibleTasks` 参数**统计；
3. 加线程级重入保护（`ThreadLocal`）：一旦在 getter 里再次进来，直接原样走系统逻辑。

即便如此，「迷你窗不占额度」这条也**默认关闭**（`COUNT_MINI_UNDER_LIMIT = false`）：
它仍要反射读 `Task.getWrapper().getExtImpl().getFlexibleZoomState()`，收益只是一个额度，
不值得再赌一次 system_server。等真机跑稳再单独开关。

### 3.2 零命中必须留痕

厂商改接口名时，功能会静默退回系统值，不会崩也不会提示。所以：

- 每个类零命中打 `ZOOM_LIMIT_CLASS_MISSING_*`；
- 裁决入口找不到方法打 `ZOOM_LIMIT_CEILING_NO_METHOD`；
- 第一次真正覆盖上限打 `ZOOM_LIMIT_FIRST_<原值>_TO_<新值>`（每进程一次）；
- 第一次抬高总可见上限打 `ZOOM_LIMIT_CEILING_RAISED_<旧>_TO_<新>_visible<可见数>`。

本机（PKJ110 / ColorOS 17 / SDK 37）开机日志：`ZOOM_LIMIT_INSTALLED_v2_allow=true_limit=true_sdk=37`。

## 4. 验收

| 项 | 状态 |
| --- | --- |
| 三个类 `isSupportFlexibleWindow` 全部挂上 | ✅ 日志 allow=true |
| 上限 getter 与裁决入口挂上 | ✅ 日志 limit=true |
| 设置项在 COUI 小窗页可改、可持久化、重进页面保持 | ✅ `docs/evidence/p3.1-zoom-limit-card.png` |
| 改完立即生效（不重启） | ✅ 走既有 `ConfigSnapshotCodec` 广播 |
| 关掉大类总闸后两项一起停用 | ✅ `zoomLimitActive` / `zoomAllowAnyAppEffective` 都带 `categoryZoomEnabled` |
| 连开 3 个小窗不卡死 | ⏳ 待用户用真实手势复测（注入手势开不出小窗，`am --windowingMode 5` 在 ColorOS 17 被忽略） |
| 设 2 时第 3 个窗口被收掉 | ⏳ 同上 |

## 5. 未做

- 迷你窗不占额度（见 3.1，代码已在、开关默认关）；
- 禁用浮窗名单（前台黑名单）——属 A1 之后的能力，放 A2/A3 一起做；
- 横屏小窗位置（跟随 / 靠左 / 靠右）——Free 的 `LandscapeZoomSideHook`，体量独立，单列一批。
