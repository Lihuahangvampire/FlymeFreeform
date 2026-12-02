# p3.34 通用页：检查更新

## 要解决的问题

模块之前只能靠用户自己去 GitHub 比对版本号。安装包从 fork（`Lihuahangvampire/FlymeFreeform`）的 Release 出，
所以「有没有新版」这件事有唯一可信来源：仓库的 `releases/latest`。

## 实现

| 位置 | 作用 |
| --- | --- |
| `update/UpdateCheck.kt` | 请求 + 比对，纯逻辑、无 Android 依赖，可在 JVM 单测里跑 |
| `ui/UpdateCard.kt` | 通用页卡片：当前版本 + 检查更新行，四态显示 |
| `ui/ControlScreen.kt` | 通用页 `else ->` 分支插入 `item(key = "update")`，位于「关于」之前 |
| `AndroidManifest.xml` | 补 `android.permission.INTERNET`（模块此前没有联网需求） |

### 请求

`GET https://api.github.com/repos/Lihuahangvampire/FlymeFreeform/releases/latest`，
`HttpURLConnection`、8 秒连接/读取超时、带 UA 与 `Accept: application/vnd.github+json`。
只读一个 JSON，不缓存、不复用连接池、不上报任何数据。

### 版本比对

`compare(remoteTag, local)` 把两边都按**数字段**切：

```
v0.3.0-p3.34  ->  [0, 3, 0, 3, 34]
v0.3.0-p4.2   ->  [0, 3, 0, 4, 2]
```

逐段整数比较，长度不等时缺位补 0，所以 `0.3.0-p3.34 > 0.3.0-p3.9`（34 > 9，而不是字符串比较的 "3" < "9"）。
字符串直比是这个功能最容易埋的坑：`p3.34 < p3.9` 会天天误报。

### 两个踩过的坑

1. **`html_url` 不止一个。** 响应里顶层一个、`assets[]` 里每个文件再一个。
   最初「从 `tag_name` 之后开始找 `html_url`」，而 `tag_name` 的文本本身就出现在第一个 `html_url`
   （`.../releases/tag/v0.3.0-p3.33`）里，于是搜索起点被推到 body 之后，取到了 assets 的下载链接
   （单测抓到：`expected .../releases/tag/... but was .../releases/download/.../app.apk`）。
   现在固定取**第一个** `html_url` 并校验含 `/releases/tag/`，不合格就回落到仓库 releases 列表。
2. **不要用 `org.json`。** 单测跑在 JVM 上，`org.json` 是 Android 提供的桩实现，直接抛
   `Stub!`。所以 `value(json, key, from)` 是手写的：找 `"键"`、找其后最近的 `:`、取后面那对引号的内容。

### UI

四态，一行到底，不弹对话框：

- 未检查：副标题「读取 GitHub 最新 Release 与本地版本比对」
- 检查中：副标题「正在检查…」，行置灰、点不动（防连点）
- 已是最新：副标题「已是最新版本 0.3.0-p3.34」
- 有新版本：副标题「有新版本 vX，点这里打开下载页」，右侧显示 tag；此时点击变为 `ACTION_VIEW` 打开发布页

`buildConfig` 在 `app/build.gradle.kts` 里是关着的，为一行版本号去打开它不划算，
所以当前版本从 `PackageManager.getPackageInfo(...).versionName` 读。

## 验证

- `UpdateCheckTest`（3 例）：正常响应取 `tag` + 发布页、垃圾输入返回 `null`、`p3.34` 与 `p3.9` 的大小关系。
- 全量单测 29 类 180 例全绿；`assembleDebug` 通过。
- 真机未测（用户要求先把整批做完再统一测试）。

## 后续可接

- 检查结果缓存 24 小时（现在每次点都真发请求，靠人手点，问题不大）。
- 有新版本时在底栏「通用」上加小红点。
