# p3.32 通用页：配置备份与恢复

## 要解决的问题

设置项到这一版已经有一百多个键，散在五个大类里。用户换机、刷机、折腾完想退回去，
或者只是想「把我调好的这套发给别人」，此前没有任何出路 —— 只能一项一项照着截图点。

## 方案

### 1. 备份文件是纯文本，一行一个键

```text
# FlymeFreeform 配置备份 v1
# 导出时间：2026-12-03 21:00
# 格式：<类型>:<键>=<值>；B 布尔 / I 整数 / L 长整 / F 小数 / S 文本

B:corner_left_enabled=true
I:panel_scale_percent_v1=85
S:zoom_auto_dock_packages_v1=com.ss.android.ugc.aweme
```

选纯文本而不是 JSON 的三个理由：

1. 用户能打开看、能改一个值再导回去；
2. 解析不需要 JSON 库，单测脱离 Android 也能跑；
3. 出问题最坏丢一行，不会整份报废。

### 2. 编解码复用既有快照，不另起一套

`SettingsBackup` 只是在 `ConfigSnapshotCodec`（`writeTo` / `readFrom`）外面套了一层
「控制字符 ↔ 冒号等号」的转写：

- 导出：`snapshot.writeTo(MemoryPreferences)` → `dump()` → 逐行转成人读文本；
- 导入：逐行解析回 `MemoryPreferences` → `ModuleSettingsSnapshot.readFrom`。

这样默认值、区间钳制（`coerceIn`）、枚举回落、pins 编解码**仍然只有一份实现**。
备份文件里写 `I:panel_scale_percent_v1=999`，恢复出来是 100，而不是把 999 塞进配置。

### 3. 恢复走仓库的唯一落盘通路

`FrameworkConnectionRepository.restoreSettings(settings)` 内部就是
`updateSettings { settings }`：

- 落盘失败 → 按既有的「连接隔离」处理，UI 会提示，配置不会被写坏；
- 落盘成功 → 自动经 `SharedStateProtocol.ACTION_CONFIG_CHANGED` 把整份配置推给 Hook 进程，
  **不需要重启，也不需要 zygote 重启**。

因此通用页这张卡只做三件事：挑文件、读写文本、把结果显示在行尾 —— 它不碰 `SharedPreferences`。

### 4. 文件选择用 SAF

`ActivityResultContracts.CreateDocument("text/plain")` / `OpenDocument()`：
用户想存哪就存哪，模块也不需要申请存储权限（Android 11 起外部存储权限对它已无用）。
默认文件名 `flymefreeform-settings-yyyyMMdd.txt`，导多份不会互相覆盖。

## 行为细节

| 场景 | 行为 |
| --- | --- |
| 导出 | 读 `state.settings`（界面上显示的那份），行尾显示「已导出 N 项配置」 |
| 导入 | 解析成功 → 整份替换 + 下发，行尾显示「已恢复 N 项配置，改动已下发」 |
| 导入非本模块文件 | 解析为空 → 只提示失败，**不动当前配置** |
| 导入旧版本备份 | 备份里没有的键按默认值处理（这是「旧备份」的预期语义） |
| 模块总闸关闭 | 两行都置灰（与其它卡一致，不隐藏） |

## 测试

`app/src/test/.../SettingsBackupTest.kt`，3 例：

1. 导出再导入能还原同一份配置（含列表类键）；
2. 空文本 / 只有注释 / 乱码 / 未知类型前缀都返回 `null`；
3. 越界数值在恢复时被钳制（999 → 100），缺省键回到默认值。

全量单测：27 类 173 例 → 28 类 **176 例**全绿。

## 顺带修掉的三个问题

1. **行数门禁脚本自己有 bug**：`$failed = $true` 被写在 `ForEach-Object` 同一行，
   PowerShell 把它当成额外参数，报 `Cannot bind parameter 'RemainingScripts'` —— 门禁在
   「基线文件变胖」这条路上其实一直是崩溃而不是失败。已把语句拆行，现在会正常 `exit 1`。
2. **`BackupCard` 没塞进 `SettingsCards.kt`**：那张卡当时已 987 行且已在基线内，
   按项目规则「基线内只许变小」，所以备份卡单独一个文件（`ui/BackupCard.kt`，152 行）。
3. **`import` 布局**：`ControlScreen` / `FlymeFreeformNavHost` / `MainActivity` 新增
   `ModuleSettingsSnapshot` 参数时统一按字母序插入，没有留下重复 import。

## 遗留

- 备份里**不含**扇形固定应用之外的用户数据（例如名单页的排序时间戳 `pinnedAtEntry` 会随键一起走，
  但桌面图标缓存、应用缓存这类不进配置的东西不在备份范围）。这是有意的：备份只承诺「配置」。
- 恢复后不做「差异预览」。改动项数就是备份里的键数，没有做前后对比列表 —— 如果以后要
  「只恢复某一类」，可以在这个文本格式上加分组注释，不必换格式。
