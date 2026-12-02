# p3.35 系统域：多任务里隐藏迷你窗卡片

## 要解决的问题

迷你窗缩在屏幕边上，多任务里却还有它一条卡片。用户想要的是：多任务只列「全屏 / 正常小窗」这些真正需要回去的窗口，迷你窗别再占一条。

## 关键取舍：只藏迷你窗，不藏正常小窗

迷你窗状态来自 `TaskInfo.mOplusExtraBundle` 的 `key_flexible_task_state`，取值口径见
`OplusZoomWindowManager$ZoomConstant`（ColorOS 16/17 一致）：

```
0 IDLE / 1 正常小窗(ZOOM_STATE) / 2 迷你窗 / 3 悬浮 / 4 手动缩放 / 5 贴边迷你 / 8 迷你窗稳定态 / 9 分屏
```

- 命中 **2 / 5 / 8** 才隐藏；
- **1（正常小窗）不隐藏** —— 用户关掉小窗后要从多任务回到那个应用，藏掉等于把应用弄丢。

不用另外两条「常见判据」兜底，因为它们对正常小窗同样成立：

- `windowingMode == 5`（FREEFORM）对正常小窗成立；
- 「视觉框小于实际框」对正常小窗成立。

oupao-window 早期用 `state != 0` 判断，正是踩了这个坑（正常小窗一起被藏）。

## 钩在哪

多任务列表由桌面（Quickstep）自己拼，每条记录最后都要过它的过滤器
`filterTaskInfo(int, int, GroupedTaskInfo, List<String>)`（返回 true = 这条不要）。
这一步只在桌面进程发生，system_server 看不到，所以钩子装在 `com.android.launcher`（`ModuleMain.onPackageReady`）。

## 类名与方法名都会变，全部按形状解析

| 目标 | ColorOS 16 | ColorOS 17 |
| --- | --- | --- |
| 过滤器 | `com.oplus.quickstep.data.OplusRecentTasksFilter`（未混淆） | R8 混淆：`ko.a`（17.3）、`jn7`、`tm7`（17.5.5） |
| 主任务 | `GroupedTaskInfo.getTaskInfo1()` | `e()` / `c()` |
| 第二任务 | `getTaskInfo2()` | `f()` / `d()` |
| 分屏组 | `d() -> SplitBounds` | 字段 `t: SplitBounds`，或 int 字段 `r == 4`（mixed 组） |

所以：过滤器**只看签名** `(int,int,GroupedTaskInfo,List)->boolean`，不看名字；任务取值只找「无参 + 返回类型名以
`TaskInfo` 结尾」；分屏判据三种里命中任一就跳过。找不到类只打一行日志，不崩、不重试。

## 门禁

`recentsHideMiniActive = 系统大类总闸 && recentsHideMini`（默认关）。
判定全部走 `RecentsHidePolicy.shouldHide(enabled, isSplitGroup, miniState)`：读不到状态、是分屏组、
开关没开，一律返回 false —— 这是「看不见的过滤器」，宁可多显示一条，也不能凭猜把用户的应用藏掉。

## 验证

- `RecentsHidePolicyTest`（4 例）：2/5/8 隐藏；1/3/4/0/null 不隐藏；分屏组不隐藏；开关关不隐藏。
- 全量单测 30 类 184 例全绿；`assembleDebug` 通过。
- 真机未测（按用户要求，整批做完再统一测试）。

## 排错入口

真机出问题时看模块日志：

- `RECENTS_HIDE_FILTER_<类名>`：命中了哪个候选类（由此可知本机 ROM 的混淆名）；
- `RECENTS_HIDE_NO_FILTER`：四个候选都没找到 → 往 `FILTER_CLASSES` 里加本机类名；
- `RECENTS_HIDE_FIRST_HIT_STATE_<n>`：第一次真的藏掉一条，`n` 是当时的状态值。
