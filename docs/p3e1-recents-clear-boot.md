# 系统域 · 重启后清空最近任务

## 问题

ColorOS 的最近任务会持久化到磁盘。重启之后，上次用过的应用仍排在多任务列表里，
对这个功能想要的「开机是干净的一页」没有帮助。

## 做法

思路同 Oupao 的 `RecentsClearBoot`，但省掉了「写 `sys.` 属性让桌面来清」那一跳：
我们的钩子本来就在 system_server 里，开机解锁后自己清一次即可，不必依赖桌面进程的启动时序。

三个时序点都不能省：

1. `sys.boot_completed=1` —— 早于此 `RecentTasks` 还没从磁盘恢复，清了也会被覆盖；
2. `sys.user.0.ce_available=true` —— 早于此用户的 recents 数据库还没解密（没有这个属性的机型，
   等满 60s 后继续，只记一行日志）；
3. 再等 6 秒 —— 桌面与 SystemUI 正在读列表，太早清会被随后写入的旧记录盖回来。

## 清法

```text
逐条 ActivityTaskSupervisor#removeTask(task, killProcess=false, removeFromRecents=true, reason)
```

两个参数是刻意的：

- **不用 `RecentTasks#removeAllVisibleTasks`**：它只处理 `isVisibleRecentTask` 为真的条目，
  从磁盘恢复的旧记录 `hasTask=false` 会被整体跳过 —— 而它们正是要清的那批（Oupao 实测）。
- **`killProcess=false`**：清列表不该杀应用。开机那一刻列表里可能还有正在恢复的前台任务，
  `killProcess=true` 会把它们直接干掉。

过滤条件只有两条：`mUserId == 0`、`isActivityTypeHome() == false`。字段读不出来时按「不动」处理 ——
宁可少清，也不误删。

## 配置

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `system_recents_clear_boot_v1` | false | 重启后清空最近任务 |

生效条件：模块总闸 && 系统大类总闸 && 本开关（`recentsClearOnBootActive`）。
默认关：这是「一次性抹掉用户历史」的动作，不该默认打开。

## UI

系统页新增「系统域 · 多任务」卡（`SettingsCards.SystemRecentsCard`），目前只有这一项；
后续「多任务隐藏（小窗 / 迷你窗粒度）」也会落进这张卡。

## 日志

`RECENTS_CLEAR_done_n<K>` 成功清掉的条数；`RECENTS_CLEAR_off` 开关没开；
`RECENTS_CLEAR_ONE_FAILED` 单条失败（附异常）；`RECENTS_CLEAR_SKIP_no_boot` 没等到开机完成。

## 验收清单（待统一测试）

- [ ] 打开开关 → 重启 → 解锁后进多任务，列表为空。
- [ ] 关闭开关 → 重启 → 列表保留上次的应用。
- [ ] 开机后手动打开一个应用，强行 `ctl.restart zygote`（不重启内核）→ 应再清一次（新进程一次）。
- [ ] 清空过程中正在使用的应用不被杀（进程仍在）。
- [ ] 关闭「系统」大类总闸 → 重启后不清空（大类必须整体失效）。
