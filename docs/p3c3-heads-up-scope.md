# P3-C3 屏蔽悬浮通知：按应用圈定范围

## 为什么做

P3-C2 把「屏蔽悬浮通知」做成了一刀切：打开之后任何应用的横幅都不弹。真实使用里
这个开关太重——用户往往只想收拾两三个吵人的应用（电商推送、短视频促活），不想连
银行短信提醒一起压掉。于是补一个**范围**维度：全部应用 / 指定应用。

## 交互

通知页的「屏蔽悬浮通知」卡片结构：

| 行 | 说明 |
| --- | --- |
| 屏蔽悬浮通知（开关） | 该功能的**总开关**，关掉即整段失效（第三级门禁） |
| 屏蔽范围（spinner） | 「全部应用」/「指定应用」；开关关掉时整行置灰，但**不隐藏** |
| 不弹横幅的应用（箭头行） | 只在范围 = 指定应用时出现，进通用应用选择页勾选 |

「置灰不隐藏」沿用 P1 定的规矩：关掉大类不该让用户失去「这里原本有什么」的认知。

## 语义（判定真值表）

`ModuleSettingsSnapshot#shouldSilenceHeadsUp(packageName)`：

| 通知大类总闸 | 屏蔽开关 | 范围 | 名单 | pkg | 结果 |
| --- | --- | --- | --- | --- | --- |
| 关 | 任意 | 任意 | 任意 | 任意 | 放行 |
| 开 | 关 | 任意 | 任意 | 任意 | 放行 |
| 开 | 开 | 全部应用 | 任意 | 任意（含读不出） | **拦** |
| 开 | 开 | 指定应用 | 空 | 任意 | 放行 |
| 开 | 开 | 指定应用 | 非空 | 在名单内 | **拦** |
| 开 | 开 | 指定应用 | 非空 | 不在名单 / 读不出 | 放行 |

两条刻意的取舍：

- **名单空 = 不拦**。切到名单模式却还没勾应用，如果按「名单生效」处理就等于全拦，
  这是最坏的一种「静默地改变用户预期」。
- **读不出包名 = 不拦**。`getSbn()` 反射失败时把包名当成未知，宁可漏一条也不误杀全屏。

来电（`CATEGORY_CALL`）仍然豁免，与 P3-C2 一致。

## 实现落点

- `config/ModulePreferences.kt`：`KEY_HEADS_UP_ONLY_LISTED`（默认 false，老用户升级后
  行为不变）、`KEY_HEADS_UP_PACKAGES`（逗号分隔包名，复用既有 `SEPARATOR` 口径）。
- `config/ModuleSettingsSnapshot.kt`：两个新字段 + `headsUpSilencePackages` 读写（trim /
  去重）+ 判定函数 `shouldSilenceHeadsUp`。判定收进快照而不是 hook 里，是为了让它可单测。
- `framework/FrameworkConnectionRepository.kt`：`setHeadsUpOnlyListed` / `setHeadsUpSilencePackages`。
- `hook/notify/HeadsUpSilenceHook.kt`：拦截里读快照 → 取包名 → 判定 → 构造静音裁决。
  新增诊断日志 `HEADS_UP_SCOPE_{inactive|all|listed<n>_<首个包名>}`，**范围变化才打一行**。
- `ui/AppPickerScreen.kt`：从「自动贴边的应用」里抽出来的通用多选页（标题 / 应用列表 /
  已选集合 / 搜索 / 勾选即生效 / `weight(1f)` + `imePadding()`）。
  `AutoDockAppsScreen` 与新的 `HeadsUpAppsScreen` 都变成它的薄包装。
- `ui/SettingsCards.kt`：`HeadsUpSilenceCard` 增加范围 spinner 与名单行。

## 验证

单测（`HeadsUpScopePolicyTest`，7 个用例）覆盖上表每一行，外加
`ModuleSettingsSnapshotTest#headsUpScopeRoundTripsWithNormalisedList`（空格 / 重复项规整）
与 `headsUpScopeDefaultsToAllApps`（老版本没有范围键时行为不变）。

真机（PKJ110 / ColorOS 17）证据：

1. 开关打开、范围切到「指定应用」后，`不弹横幅的应用` 行出现 ——
   `docs/evidence/p3.8-heads-up-scope-row.png`
2. 进名单页勾选「钱包」——`docs/evidence/p3.8-heads-up-scope-listed.png`
3. 模块 App 打开并 push 快照后发一条通知，SystemUI 侧日志：

```
HEADS_UP_SILENCE_INSTALLED_n2
HEADS_UP_SCOPE_listed1_com.finshell.wallet
HEADS_UP_DECISION_n1_makeUnloggedHeadsUpDecision_origfalse_activetrue_com.android.systemui
```

`HEADS_UP_SCOPE_listed1_com.finshell.wallet` 是这一轮的关键证据：应用里勾的名单真的
落到了 SystemUI 这一侧的快照里（进程不同、靠 binder 传）。`shell` 自己发的通知不在名单
内，因此 `active=true` 即放行，符合上表倒数第二行。

> 真机上造一条「系统本来要弹、包名又正好在名单里」的横幅需要目标应用自己推送，
> 无法稳定复现，所以这条分支由单测钉死，真机只验接线与快照传递。

## 遗留

- 「名单为空」是否要在 UI 上给一句更硬的提示（现在是箭头行显示「未选择」）。等真用过
  一轮再定，先不加提示噪音。
- 气泡通知（P3-C5）也会需要同一套「按应用挑」的名单，届时直接复用 `AppPickerScreen`。
