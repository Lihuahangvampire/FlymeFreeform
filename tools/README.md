# 单文件行数门禁（Kotlin 源文件）

以方案第 6 节的"单文件 ≤700 行"为目标，先用一个可执行的检查把口径固定下来，
避免大文件在重构期间继续膨胀。**只统计 `app/src/main/kotlin`**，测试与桩模块不计。

用法：

```powershell
pwsh -File tools/check-kotlin-file-size.ps1           # 只报告
pwsh -File tools/check-kotlin-file-size.ps1 -Fail 1500 # 超过 1500 行直接失败（CI/提交前用）
```

判定：

- `Warn`（默认 700）：拆分候选，不阻断。
- `Fail`：硬上限，默认 1500；`-Fail 0` 表示关闭硬失败。

# 双版本 APK 构建与归档

每次修改提交后运行：

```powershell
pwsh -File tools/build-apks.ps1
```

脚本会运行单元测试、构建 Debug 与 Release APK（Release 通过本地 `keystore.properties` 签名）、校验签名，并统一归档到 `apk_releases/`：

- `FlymeFreeform-<versionName>-Release-<git短哈希>.apk`：稳定版，永久保留。
- `FlymeFreeform-<versionName>-Test-<git短哈希>.apk`：测试版，只保留最新 5 个。

加 `-SkipTests` 可跳过单元测试，仅快速出包。本地签名配置 `keystore.properties` 已被 `.gitignore` 忽略，不入库。
