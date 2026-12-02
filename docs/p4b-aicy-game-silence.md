# p4.2 系统域：游戏模式里连系统 Aicy 建议也安静

## 这一项是怎么定下来的

「游戏模式下额外静默」原本管三样自己的东西（气泡、即时建议、角区暂停）。这次要加的是**第四样**：
ColorOS 自带的 Aicy / 语音助手建议气泡在游戏里也别冒。

早先判断是「得反解 ROM 类名才能做」，理由是 Aicy 气泡在 `com.coloros.floatassistant`，
而那个包是全混淆 + 插件式 dex（`Lcom/` 只出现在 `com/coloros/common/.../a;` 这类单字母类名上，
`L*[Aa]icy*;`、`*[Ss]uggest*;`、`*Bubble*;` 全部 0 命中），SystemUI 的 73321 个类里也没有一个 `aicy`。

后来换了个方向：**别去 hook 它的窗口，改跟着系统自己的开关走**。
在 ColorOS 上用 `adb shell settings list secure` 能直接读到这个键：

```
speech_assist_game_do_not_disturb=0
oplus_games_smart_assistant_switch_key=1
oplus_games_game_assistant_switch_key=1
```

第一条的语义就是「语音助手在游戏里免打扰」，正是我们要的那件事。

## 做法

- 进游戏：把 `speech_assist_game_do_not_disturb` 写成 `1`，**写之前把原值备份到**
  `flymefreeform_aicy_original_v1`（同样是 `Settings.Secure`，写入是原子的，进程被杀也不会写一半）。
- 退出游戏 / 关掉这个子项 / 关掉大类总闸 / 模块被停用：把备份值写回去，再删备份。
- 进程起来先跑一次决策：上次可能是「在游戏里被杀掉」，备份还在，就先还原。

决策是纯函数 `AicyGameSilence.decide(inGame, enabled, backup)`，三种结果：
`None` / `Silence` / `Restore(original)`。它保证两件事：

1. **幂等**：同一个状态反复触发只会得到同一个动作，不会把「已经是 1」当成原值再备份一遍
   （否则用户永远还原不回去）。
2. **宁可多还原**：只要备份还在、且当前不该静默，就还回去 —— 脏值留在系统里比多写一次设置糟得多。

## 写不进去的时候

| 情况 | 行为 |
| --- | --- |
| 这台机的系统没有这个键（`getString` 返回 null） | 什么都不写，日志记一条 `AICY_KEY_MISSING speech_assist_game_do_not_disturb` |
| 备份写失败 | 不继续改开关，日志 `AICY_WRITE_REJECTED` |
| 备份写成功、改写开关失败 | **把备份删掉**，否则退出游戏会「还原」一个从没改过的值 |
| 拿不到 Context（system_server 反射 `ActivityThread.currentApplication` 失败） | 只记一条 `AICY_CONTEXT_UNAVAILABLE`，之后不再重试 |

没有回滚、没有重试循环：写不进去就是没有权限，重试只会刷日志，下一轮事件（进出游戏、改配置）会再试一次。

## 已知边界（必须如实说）

1. **键名是在旧机上读到的**：PHK110 / ColorOS 16 / SDK 36。新机是 PKJ110 / ColorOS 17 / Android 17，
   键名不保证同名。代码对「键不存在」是安全的（不写、只记日志），所以最坏情况是**这一项在新机上没效果**，
   不会乱改设置。
2. **这个键由谁消费还没验证**：可能只有语音助手进程读，也可能只在它启动时读一次。
   要确认必须做一次真机往返（见下）。
3. 这一项刻意**不碰** `oplus_games_*` 两个键：那是「游戏助手智能建议」的开关，影响面比一个气泡大，
   而且名字里没有「免打扰」的含义，属于「看起来像就改」的假功能。

## 一次验收怎么走（等原机接回后）

1. `adb logcat -s FlymeFreeform | findstr AICY` —— 进游戏应出现 `AICY_SILENCED orig=0`。
2. 游戏里 `adb shell settings get secure speech_assist_game_do_not_disturb` 应为 `1`。
3. 退出游戏应出现 `AICY_RESTORED orig=0`，再读一次应回到 `0`。
4. 若日志里是 `AICY_KEY_MISSING`，说明这台机换键名了：下一步才是把 `com.coloros.floatassistant`
   加进 LSPosed 作用域去挂真正的建议气泡（需要用户手动加作用域）。

## 涉及文件

- 新增 `config/AicyGameSilence.kt`（纯决策 + 两个键名）、`hook/AicyGameSilenceHook.kt`（执行侧）
- 新增 `app/src/test/kotlin/.../config/AicyGameSilenceTest.kt`（5 例）
- 改 `config/ModulePreferences.kt`（`game_silence_aicy_v1`，默认开）、`config/ModuleSettingsSnapshot.kt`（字段 + 编解码 + `aicySilencedInGameMode`）、`hook/SystemServerHookInstaller.kt`（挂载）、`framework/FrameworkConnectionRepository.kt`（`setGameSilenceAicy`）、`ui/SystemCards.kt` + `ui/ControlScreen.kt` + `ui/FlymeFreeformNavHost.kt` + `MainActivity.kt`（第三行 UI）、`res/values/strings.xml`
