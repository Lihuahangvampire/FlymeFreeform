# p4.3 系统域：软重启（只重启 zygote，不重启内核）

## 为什么入口不在电源菜单

方案里写的是「移植 Oupao 的电源菜单软重启」。真机核对后改了一半，原因写在证据上：

- 设备的 `services.jar`（44.6 MB，从 `/system/framework/` 拉下来逐个类名扫）里**没有** `GlobalActions`，
  也没有 `GlobalActions$*`、`PowerMenuAction` 之类。ColorOS 17 的电源菜单是自绘的，宿主不在 system_server。
- 也就是说「在电源菜单里加一项」需要先反解那个宿主（哪个包、哪个类、菜单项怎么组装），
  而且宿主可能每次版本更新都变。为一个「重启 zygote」的动作付这个成本不划算。

所以这一版做的是：**动作按 Oupao 的方式打通（写 `ctl.restart=zygote`），入口放在设置页**。
动作能跑、可验证、可回滚；入口以后要搬到电源菜单，只换入口，不动执行侧。

## 动作怎么走

1. 设置页「系统 → 软重启」打开总闸；
2. 点「立即软重启」，这一行会变成「再点一次确认」，5 秒内再点才执行，超时自动取消；
3. App 只是把配置里的 `soft_reboot_request_v1` 写成一个新的毫秒值；
4. system_server 侧订阅快照，比较请求号：**只有严格变大**才执行；
5. 执行线程里反射调 `SystemProperties.set("ctl.restart", "zygote")`，让 init 重新拉起 zygote。

为什么不用广播：广播任何应用都能发，等于在系统里放一个「谁都能按的软重启按钮」。
复用配置通道后，写请求号的权限就等于改我们这个模块设置的权限，边界本来就存在。

为什么不用 `ksud soft-reboot`：Oupao 的注释和我们在 KernelSU + Zygisk Next 上的实测一致 ——
那条路会把模块注入关掉，重启完所有 hook 都不在了；走 init 的 `ctl.restart`，zygiskd / lspd 继续活着，
起来之后钩子照旧挂上。

## 三次「差点重启」的防护

| 场景 | 会不会误重启 | 原因 |
| --- | --- | --- |
| 改任意其它开关，快照重下发（同一个请求号） | 不会 | 判定是「严格变大」，不是「不相等」 |
| 进程重启后第一次读到快照里的旧请求号 | 不会 | 首次观察只记基线，不执行 |
| 总闸关着时快照里冒出一个更大的请求号 | 不会 | 先吃掉请求（记基线），再看 `softRebootAvailable` |

## 已知边界

- 执行后约 55–65 秒回到锁屏；期间所有浮层/小窗消失，这是预期。
- 不重启内核、不动 `/data`，已装应用与账号不受影响。
- 改完模块 APK 后如果只想让**新 dex** 生效，软重启就够了；但要是改了 `AndroidManifest`、
  新增权限或换了模块包名，仍要整机重启。

## 涉及文件

- 新增 `config/SoftRebootRequest.kt`（纯判定）、`hook/SoftRebootHook.kt`（system_server 执行侧）
- 新增 `app/src/test/kotlin/.../config/SoftRebootRequestTest.kt`（4 例）
- 改 `config/ModulePreferences.kt`（`soft_reboot_enabled_v1` 默认关、`soft_reboot_request_v1`）、
  `config/ModuleSettingsSnapshot.kt`（字段 + 编解码 + `softRebootAvailable`）、
  `hook/SystemServerHookInstaller.kt`（挂载）、`framework/FrameworkConnectionRepository.kt`
  （`setSoftRebootEnabled` / `requestSoftReboot`）、`ui/SystemCards.kt`（`SystemSoftRebootCard`，
  两次点击确认）、`ui/ControlScreen.kt`、`ui/FlymeFreeformNavHost.kt`、`MainActivity.kt`、`res/values/strings.xml`
