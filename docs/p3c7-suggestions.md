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
| 剪贴板 | system_server 侧 `ClipboardService` 写入钩子 → 广播给 SystemUI | 分类出电话/链接/快递/地址/坐标，最多 4 条 | 见下文 |

几个刻意的取舍：

- **前后摄切换不重复冒**：用 `litCameras` 集合记「已经亮过的摄像头 id」，只有 `add` 成功（从未亮变亮）才出建议。
- **没有音乐应用就不出建议**：`resolveActivity(CATEGORY_APP_MUSIC)` 解析不到时直接返回，不给一个点不开的按钮。
- **覆盖安装不算新装**：`EXTRA_REPLACING` 为 true 时跳过，否则每次更新都冒一条。
- **剪贴板走 system_server**：Android 10 起读剪贴板受焦点限制，能拿到内容的只有 system_server，
  气泡画在 SystemUI。因此剪贴板钩子在 system_server 侧分类，把**一小段文本**广播给 SystemUI，
  由那边的 `SuggestionCenter` 显示（通道见 `ClipboardSuggestionProtocol`）。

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

通知页新增「即时建议」卡（`ui/SettingsCards.kt#SuggestionCard`）：第一行是这张卡自己的总闸，下面四行子项，
它关闭时子项整排置灰但**不隐藏**（行级门控）；通知大类总闸关闭时整张卡不摆出来（0.3.0 起）。

卡片位置：气泡通知卡之后、占位卡之前。

## 剪贴板：7 类识别（P3-C7b）

分类器移植自 Hoerire/Free 的 `ClipboardClassifier`（GPL-3.0，保留全部域名→包名映射表），
判定全部是纯文本规则，因此有 15 例单测钉住。

| 类 | 判定要点 | 点击动作 |
| --- | --- | --- |
| 电话 | 5–28 位数字/分隔符，支持 `tel:`、`+86`、手机/固话/短号 | `ACTION_DIAL tel:` |
| 链接 | 第一个 http(s) URL 或裸域名（补 `https://`），去掉尾随标点 | 命中域名映射的用该应用打开，否则系统解析 |
| 购物 | 域名落在淘宝/京东/拼多多等购物站点 | 同上，通常落到购物应用 |
| 应用链接 | 非 http 的深链（`taobao://`、`bilibili://`） | `ACTION_VIEW` 原样打开 |
| 快递 | UPU 码、常见前缀码、10–20 位纯数字；含快递关键词时按 token 提取 | 浏览器搜索运单号 |
| 地址 | 必须同时有街道/门牌特征，元数据行（电话/营业时间/评分）排除 | `geo:0,0?q=地址` |
| 坐标 | 十进制度数对，按数值量级判断经纬顺序，统一存 `纬度,经度` | `geo:lat,lng` |

一张地图分享卡片常同时含地址、电话和链接，会各自成为一颗气泡；队列后进先出，
所以按优先级倒着塞，电话落在队首。同一内容 3 秒内重复写入只处理一次
（复制一次会走多个写入方法）。

## 验收清单（待统一测试）

- [ ] 打开建议总闸 → 手电筒打开 → 气泡位出现「手电筒还开着」→ 点击熄灭。
- [ ] 插耳机 → 出现「耳机已连接」→ 点击进入音乐应用；系统无音乐应用时不出建议。
- [ ] 装一个新应用 → 出现「已安装 X」→ 点击打开。
- [ ] 建议与系统通知同时来：两条队列各自独立，先来的先出，不互相覆盖。
- [ ] 关闭建议总闸 → 上述三类都不再出现；已显示的按超时三态退场。
- [ ] 复制一个手机号 → 出现「拨 138…」→ 点击进拨号盘（不直接拨出）。
- [ ] 复制一条商品链接 → 出现「打开这条商品链接」→ 点击进购物应用。
- [ ] 复制一个快递单号 → 出现「查这个运单号」→ 点击进浏览器搜索。
- [ ] 复制地图分享卡片 → 地址 / 电话 / 链接各自成一颗，电话先在队首。
- [ ] 关闭「通知」大类总闸 → 建议同样失效（大类必须整体撤钩）。

## 未覆盖

- 剪贴板广播是显式投递给 `com.android.systemui` 的普通广播；理论上第三方应用也能伪造同样的
  广播（结果只是多一颗建议气泡，不会提权）。若要彻底堵住，需要给接收器加签名级权限，
  但 system_server 是否持有该权限需真机确认，暂不做。
