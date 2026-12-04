# p4i · `OplusZoomWindowInfo` 的 `scale / windowType` 语义（0.3.1 定论）

结论来源：真机 PKJ110 / ColorOS 17.0.1.201 上按形态逐个采样（正常小窗、迷你窗、拖动中间态），
再用 `zoomRect` 反算校验。**功能代码只依赖 `zoomRect`，这两个字段仅用于日志与判断「当前是哪种形态」。**

## 字段含义

| 字段 | 取值 | 含义 | 校验 |
| --- | --- | --- | --- |
| `windowType` | `1` | 正常小窗 | 打开小窗时恒为 1 |
| | `2` | 迷你窗（拖到边缘被收起的小条） | 迷你态采样到 2；拖动中间态仍是 1 |
| `scale` | `0.2416` / `0.69` / `0.808` | 小窗高度 ÷ 屏幕高度，**不是**面积比、也不是相对原窗口的比例 | 0.808 × 3168 ≈ 2560 = `zoomRect` 高（`366..2926`）|
| `windowShown` | `true / false` | `false` 是贴边小气泡（只剩一个把手），此时 `zoomRect` 仍是最后一次的矩形 | 气泡态与迷你态要分开 |
| `cpnName` | 包名 | 当前 zoom 窗口属于哪个应用 | 已有代码用它做「是不是我点的那个应用」 |

## 拿它做形态判断时的两个约束

1. **只有 SystemUI 进程里的 `OplusZoomWindowManager` 单例给真值。**
   `com.oplus.zoomwindow.OplusZoomWindowManager` 的类在 `oplus-framework.jar`（bootclasspath），
   system_server 也能 `install()` 成功（日志 `FREEFORM_SHAPE_PROBE_ok_Proxy_usable`），
   但 `getCurrentZoomWindowState()` 在那边返回的是**默认值**：0.3.1 试过「启动后 800ms 采样、
   不是小窗就补一次全屏」，真机上 GitHub 明明已经开成小窗，两次采样都判 miss
   （`FREEFORM_LAUNCH_SHAPE_miss_com.github.android`），照这样会把每次开窗都补成全屏。
   该兜底已撤除，不留开关。
2. **迷你态与气泡态不能混用。**`windowShown=false` 时 `zoomRect` 是残值，据此做锚定会画在错位置；
   p4-17 的刚体锚定因此只在 `windowShown=true` 时更新目标矩形。

## 如果以后还要做「启动后校验形态」

只能在 SystemUI 侧做（那里单例是真的），通道走已有的
`MiniRestoreSender` 那条广播（system_server → SystemUI），回程再广播一次结果。
前提是给 `ContactBarController` 之外单独开一个接收者文件 —— 它的行数已经顶到 1500 的天花板。
