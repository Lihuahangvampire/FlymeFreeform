# P3-C7 即时建议

对应排期：`docs/refactor-integration-plan.md` 2.4「即时建议」一行（Free 骨架 + Oupao 建议项）。

## 要解决的问题

通知之外还有几件事，用户的下一步动作是可预测的，但系统不会提醒：

1. 手电筒亮着忘了关；
2. 插上耳机，多半想听点什么；
3. 刚装好一个应用，多半想马上打开。

这三种都不该占用横幅，也不该弹 toast 挡住正在做的事。做法是**借气泡的位置**给一条「点一下就好」的建议：视觉与气泡一致，位置一致，不额外发明一套浮层。

## 结构

```
hook/notify/suggest/
├── SuggestionCenter.kt   四类事件监听 + 建议构造 + 动作执行
└── SuggestionGlyph.kt    手电筒 / 音符自绘字形（不依赖系统图标长什么样）
config/SuggestionKind.kt  TORCH / MUSIC / INSTALL / CLIPBOARD
```

建议不是通知，所以在气泡队列里单开一路：

- `BubbleItem` 增加 `suggestionId` 与 `action` 两个字段；
- `BubbleController.onSuggestion(suggestion)` 把建议塞进同一条队列，key 前缀 `suggestion:`，与系统通知 key（`0|包名|id|tag|uid`）不会撞；
- 点击时 `openCurrent()` 判断：有 action 就执行 action，否则按通知点开逻辑走。

`SuggestionCenter` 的入口只有一个回调（`show: (Suggestion) -> Unit`），由 `NotifyTickerInstaller` 接到 `BubbleController`，这样建议自动继承气泡的全部行为：超时三态、贴边、内容浮层、拖动、消除。

## 四类事件与判定

| 类别 | 监听点 | 触发条件 | 点击动作 |
| --- | --- | --- | --- |
| 手电筒 | `CameraManager.registerTorchCallback` | 某摄像头从未亮变亮 | `setTorchMode(id, false)` |
| 耳机 | `AudioManager.registerAudioDeviceCallback` | 新增设备是耳机类（有线/蓝牙 A2DP/SCO/USB） | 打开 `CATEGORY_APP_MUSIC` 应用 |
| 新装应用 | `ACTION_PACKAGE_ADDED` 广播 | 非 `EXTRA_REPLACING`、非本模块 | 打开该应用启动页 |
| 剪贴板 | 未接入 | — | — |

几个刻意的取舍：

- **前后摄切换不重复冒**：用 `litCameras` 集合记「已经亮过的摄像头 id」，只有 `add` 成功（从未亮变亮）才出建议。
- **没有音乐应用就不出建议**：`resolveActivity(CATEGORY_APP_MUSIC)` 解析不到时直接返回，不给一个点不开的按钮。
- **覆盖安装不算新装**：`EXTRA_REPLACING` 为 true 时跳过，否则每次更新都冒一条。
- **剪贴板暂不接**：Android 10 起剪贴板读取受焦点限制，可靠来源在 system_server 侧，需要单独一条 hook。配置里 `suggestion_clipboard_v1` 保留但文案已写明「等单独一条钩子接上后生效」。

## 三级门禁

与其它功能一致：大类总闸（`category_notify_enabled`）→ 建议总闸（`suggestion_enabled_v1`）→ 四类子项（默认全开）。

快照上暴露两个派生值：

- `suggestionActive`：大类总闸 && 建议总闸；
- `acceptsSuggestion(kind)`：`suggestionActive` && 该类子项。

`SuggestionCenter` 每个事件都先过 `acceptsSuggestion`，总闸关闭后不再冒任何建议。

## 配置键

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `suggestion_enabled_v1` | false | 建议总闸 |
| `suggestion_torch_v1` | true | 手电筒 |
| `suggestion_music_v1` | true | 耳机 |
| `suggestion_install_v1` | true | 新装应用 |
| `suggestion_clipboard_v1` | true | 剪贴板（预留） |

## UI

通知页新增「即时建议」卡（`ui/SettingsCards.kt#SuggestionCard`）：第一行总闸，下面四行子项，总闸关闭时子项整排置灰但**不隐藏** —— 与五大类的规则一致，用户随时能看到「关了还有哪些」。

卡片位置：气泡通知卡之后、占位卡之前。

## 验收清单（待统一测试）

- [ ] 打开建议总闸 → 手电筒打开 → 气泡位出现「手电筒还开着」→ 点击熄灭。
- [ ] 插耳机 → 出现「耳机已连接」→ 点击进入音乐应用；系统无音乐应用时不出建议。
- [ ] 装一个新应用 → 出现「已安装 X」→ 点击打开。
- [ ] 建议与系统通知同时来：两条队列各自独立，先来的先出，不互相覆盖。
- [ ] 关闭建议总闸 → 上述三类都不再出现；已显示的按超时三态退场。
- [ ] 关闭「通知」大类总闸 → 建议同样失效（大类必须整体撤钩）。

## 未覆盖

- 剪贴板 7 类识别（电话/快递/链接/购物/应用链接/地址/坐标）与域名→包名映射表，需先接 system_server 侧剪贴板 hook。
