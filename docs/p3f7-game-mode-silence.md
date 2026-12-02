# p3.38 系统域：游戏模式下额外静默

## 一句话

检测到游戏模式时，模块自己的气泡通知与即时建议一律不出；进游戏那一刻正显示着的气泡也会收掉，退出游戏立即恢复。

## 和「暂停角区呼出」的分工

两者是同一场景的两件事，各自一条，互不代替：

| 开关 | 管什么 |
| --- | --- |
| 游戏模式暂停（既有） | 游戏里划角区**不呼出**面板 |
| 本项（新增） | 游戏里**不弹**气泡 / 建议 |

关掉本项不影响呼出，反之亦然 —— 有人就想「游戏里别呼出，但通知照看」。

## 判定放在一个地方

`GameModeSilence.shouldSilence(configured, inGameMode)` 就一次与运算，但它是唯一判定点：

- `configured` 来自配置（`bubbleSilencedInGameMode` / `suggestionSilencedInGameMode`，已含系统大类总闸）；
- `inGameMode` 来自 `GameModeWatcher`，读 `Settings.Global.debug_gamemode_value`（与角区暂停同一个键，实测有效）。

**读不到游戏模式按 false 处理**：误判成「在游戏」会让通知永久不出声，代价远大于偶尔多弹一次。

## 三个入口都要挡

气泡有三条入口（新通知 / 监听连接后补扫 / 建议），逐点判一定会漏一条，所以：

- `BubbleController` 在构造时收一个 `silenced: () -> Boolean`，`onPosted` / `onConnected` / `onSuggestion` / `applySnapshot` 四个入口统一先判；
- 建议的出口本来就挂在气泡上，`NotifyTickerInstaller` 里再判一次（建议配置与气泡配置可以分别关）；
- `clearSilently()`：进游戏时把屏幕上的那颗收掉，队列清空 —— 那批通知仍在通知栏里，退出游戏下拉就能看到，不需要重放。

## 范围说明

系统自己的 Aicy 建议气泡不在本模块范围：那是 ROM 的内部实现，需要反解 SystemUI/Aicy 服务才能干预，没有真机验证条件时不盲写。本项只保证「模块自己的东西在游戏里安静」。

## 相关文件

- `config/GameModeSilence.kt`：判定（3 例单测）
- `config/ModulePreferences.kt`：`game_silence_extras_v1` / `_bubble_v1` / `_suggestion_v1`（默认全开）
- `config/ModuleSettingsSnapshot.kt`：字段 + `bubbleSilencedInGameMode` / `suggestionSilencedInGameMode`
- `hook/GameModeWatcher.kt`：Global 键监听
- `hook/notify/NotifyTickerInstaller.kt`：接线
- `hook/notify/bubble/BubbleController.kt`：`silenced` 入口 + `clearSilently()`
- `ui/SystemCards.kt#SystemGameSilenceCard`：总闸 + 两条子项
