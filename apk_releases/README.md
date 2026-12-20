# APK 归档目录

所有对外提供的 APK 统一存放在此目录，由 `tools/build-apks.ps1` 构建并归档。

- 稳定版（Release）：`FlymeFreeform-<versionName>-Release-<git短哈希>.apk`，永久保留。
- 测试版（Test/Debug）：`FlymeFreeform-<versionName>-Test-<git短哈希>.apk`，只保留最新 5 个，超出自动清理。
- `legacy/`：历史散装包，仅作留存，不参与自动清理。

生成命令：

```powershell
pwsh -File tools/build-apks.ps1
```