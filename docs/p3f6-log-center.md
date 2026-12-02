# p3.37 通用页：日志中心

## 一句话

模块自己（App 进程）的诊断记录滚动写盘（两段各 4MiB，合计不超 8MB），在「通用」页能看最近 200 行、能整份导出成文本。

## 为什么不抓 logcat

Android 4.1 起普通应用只读得到**自己 uid** 的日志，而模块真正干活的 system_server / SystemUI 是 system uid —— 抓 logcat 只能抓到本进程，等于白抓。所以这里自己写：记录的是「模块前台自己知道的事」，取用不依赖任何权限。

系统进程里的细节仍在 LSPosed 面板的模块日志里，页面底部把这句话写明了，避免用户以为导出的就是全部。

## 记什么

| 代码 | 含义 |
| --- | --- |
| `SETTINGS_COMMITTED` | 配置已落盘并下发 |
| `SETTINGS_COMMIT_FAILED` | 落盘失败（随后连接被隔离） |
| `CONFIG_PUSH_SENT` / `CONFIG_PUSH_SEND_FAILED` | 推给 Hook 进程的结果 |
| `CONNECTION_ISOLATED` | 连接因写失败被隔离 |
| `FRAMEWORK_CONNECTED` / `FRAMEWORK_UNAVAILABLE` | 框架连接探测结果（带框架名与状态） |

这些都是「用户反馈问题时最需要、而界面上一眼看不到」的环节：改了设置到底有没有写进去、有没有推给系统进程。

## 8MB 怎么保证

- 两段文件：`diagnostics.log`（当前）、`diagnostics.log.1`（上一段），各 4MiB；
- 每次写入前看当前文件大小，达到 4MiB 就把它挤成 `.1`（旧 `.1` 直接删掉）再开新的；
- 所以总量恒定 ≤ 8MiB，不需要后台清理，也不会因为长期不用设置页而占满存储。

单条日志压成一行、明细最多 800 字、堆栈最多 12 行 —— 一条日志不该把整段 JSON 或整条异常链灌进来。

## 页面

- 入口行在通用页，行尾显示当前占用（KB，直接 stat 两个文件）；
- 二级页：导出（SAF，文本文件）、刷新、清空、最近 200 行预览（等宽字体）；
- 导出文件开头是摘要：导出时间、模块版本、机型、Android 版本、构建号、框架连接状态、四个大类总闸。**不含**应用清单与配置全文（要配置请用「配置备份」）。

## 相关文件

- `diagnostics/DiagnosticsLog.kt`：滚动写盘、tail、清空、总量（`shouldRotate` / `clampDetail` / `formatStack` 可单测）
- `diagnostics/LogReport.kt`：导出文本的摘要头
- `ui/LogCenterCard.kt`：通用页入口行
- `ui/LogCenterScreen.kt`：二级页
- `FlymeFreeformApplication`：启动时 `DiagnosticsLog.init(this)`
- `FrameworkConnectionRepository`：五个关键点打点
