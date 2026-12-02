/*
 * FlymeFreeform — 即时建议（P3-C7）：手电筒 / 耳机 / 新装应用。
 *
 * 这四类事件的共同点：**都发生在通知之外，但用户下一步动作是可预测的**。手电筒亮着 →
 * 多半想关；插上耳机 → 多半想听点什么；刚装好一个应用 → 多半想打开。借气泡的位置给一条
 * 「点一下就好」的建议，比让用户自己去控制中心 / 桌面翻要快。
 *
 * 建议不是通知：没有 notificationKey、不参与通知白名单、点击执行的是自带 action。
 * 它们在气泡队列里与通知同处一队，靠 suggestionId 去重，所以「先来通知、后到建议」也不会打架。
 *
 * 剪贴板一类暂未接入：Android 10 起剪贴板读取受焦点限制，可靠来源在 system_server 侧，
 * 需要单独一条 hook，等这一批上机验完再加（见 docs 里的「未覆盖」一节）。
 */

package io.github.mangi.flymefreeform.hook.notify.suggest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.SuggestionKind

/** 一条建议：气泡上要显示的文字 + 点下去要执行的动作。 */
internal data class Suggestion(
    val id: String,
    val kind: SuggestionKind,
    /** 身份键用包名，方便角标按应用合并。 */
    val packageName: String,
    val appName: String,
    val title: String,
    val body: String,
    /** 气泡圆心里的图标：手电筒 / 音符用自绘字形，新装应用用应用图标。 */
    val icon: Drawable?,
    val action: () -> Unit,
)

internal class SuggestionCenter(
    private val context: Context,
    private val tag: String,
    private val show: (Suggestion) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val cameraManager: CameraManager? =
        runCatching { context.getSystemService(CameraManager::class.java) }.getOrNull()
    private val audioManager: AudioManager? =
        runCatching { context.getSystemService(AudioManager::class.java) }.getOrNull()

    private var snapshot: ModuleSettingsSnapshot = ModuleSettingsSnapshot()
    private var started = false

    /** 已经亮着的摄像头 id：只有「从未亮到亮」才给建议，切前后摄不该再冒一条。 */
    private val litCameras = HashSet<String>()

    private val torchCallback =
        object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                handler.post {
                    if (!enabled) {
                        litCameras.remove(cameraId)
                        return@post
                    }
                    if (!litCameras.add(cameraId)) return@post
                    if (!snapshot.acceptsSuggestion(SuggestionKind.TORCH)) return@post
                    Log.i(tag, "SUGGEST_TORCH_$cameraId")
                    show(
                        Suggestion(
                            id = "torch",
                            kind = SuggestionKind.TORCH,
                            packageName = MODULE_PACKAGE,
                            appName = "手电筒",
                            title = "手电筒还开着",
                            body = "点一下关掉，省电也省眼",
                            icon = SuggestionGlyph(SuggestionGlyph.GLYPH_TORCH),
                            action = { turnOffTorch(cameraId) },
                        ),
                    )
                }
            }
        }

    private val audioCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                val plugged = addedDevices.any { it.isHeadsetLike() }
                if (!plugged) return
                handler.post {
                    if (!snapshot.acceptsSuggestion(SuggestionKind.MUSIC)) return@post
                    val target = musicTarget() ?: return@post
                    Log.i(tag, "SUGGEST_MUSIC_${target.first}")
                    show(
                        Suggestion(
                            id = "music",
                            kind = SuggestionKind.MUSIC,
                            packageName = target.first,
                            appName = target.second,
                            title = "耳机已连接",
                            body = "点一下打开${target.second}",
                            icon = SuggestionGlyph(SuggestionGlyph.GLYPH_MUSIC),
                            action = {
                                runCatching {
                                    context.startActivity(
                                        Intent.makeMainActivity(target.third)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        ),
                    )
                }
            }
        }

    private val packageReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_PACKAGE_ADDED) return
                if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                val packageName = intent.data?.schemeSpecificPart ?: return
                if (packageName == context.packageName) return
                handler.post { onAppInstalled(packageName) }
            }
        }

    fun start() {
        if (started) return
        started = true
        runCatching { cameraManager?.registerTorchCallback(torchCallback, handler) }
            .onFailure { Log.w(tag, "SUGGEST_TORCH_REGISTER_FAIL", it) }
        runCatching { audioManager?.registerAudioDeviceCallback(audioCallback, handler) }
            .onFailure { Log.w(tag, "SUGGEST_AUDIO_REGISTER_FAIL", it) }
        runCatching {
            context.registerReceiver(
                packageReceiver,
                IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
                    addDataScheme("package")
                },
                Context.RECEIVER_NOT_EXPORTED,
            )
        }.onFailure { Log.w(tag, "SUGGEST_PACKAGE_REGISTER_FAIL", it) }
        Log.i(tag, "SUGGEST_CENTER_STARTED")
    }

    fun applySnapshot(newSnapshot: ModuleSettingsSnapshot) {
        snapshot = newSnapshot
        if (!newSnapshot.suggestionActive) return
        // 建议打开时手电筒可能已经亮着：注册回调不会补发当前状态，这里主动补一条。
        handler.post { sweepTorch() }
    }

    fun release() {
        if (!started) return
        started = false
        runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioCallback) }
        runCatching { context.unregisterReceiver(packageReceiver) }
        handler.removeCallbacksAndMessages(null)
    }

    // ---------------------------------------------------------------- 各类建议

    private fun sweepTorch() {
        if (!snapshot.acceptsSuggestion(SuggestionKind.TORCH)) return
        val cameras = cameraManager ?: return
        runCatching {
            cameras.cameraIdList.forEach { cameraId ->
                val characteristics = cameras.getCameraCharacteristics(cameraId)
                val flash =
                    characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
                if (!flash) return@forEach
                // 没有公开 API 查「当前是否亮着」；靠 TorchCallback 得到的集合判断。
                if (!litCameras.contains(cameraId)) return@forEach
                show(
                    Suggestion(
                        id = "torch",
                        kind = SuggestionKind.TORCH,
                        packageName = MODULE_PACKAGE,
                        appName = "手电筒",
                        title = "手电筒还开着",
                        body = "点一下关掉，省电也省眼",
                        icon = SuggestionGlyph(SuggestionGlyph.GLYPH_TORCH),
                        action = { turnOffTorch(cameraId) },
                    ),
                )
            }
        }.onFailure { Log.w(tag, "SUGGEST_TORCH_SWEEP_FAIL", it) }
    }

    private fun turnOffTorch(cameraId: String) {
        runCatching { cameraManager?.setTorchMode(cameraId, false) }
            .onFailure { Log.w(tag, "SUGGEST_TORCH_OFF_FAIL_$cameraId", it) }
    }

    private fun onAppInstalled(packageName: String) {
        if (!snapshot.acceptsSuggestion(SuggestionKind.INSTALL)) return
        val launch = runCatching { context.packageManager.getLaunchIntentForPackage(packageName) }
            .getOrNull() ?: return
        val label =
            runCatching {
                val info = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrNull() ?: packageName
        val icon =
            runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
        Log.i(tag, "SUGGEST_INSTALL_$packageName")
        show(
            Suggestion(
                id = "install:$packageName",
                kind = SuggestionKind.INSTALL,
                packageName = packageName,
                appName = label,
                title = "已安装 $label",
                body = "点一下直接打开",
                icon = icon,
                action = {
                    runCatching {
                        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
            ),
        )
    }

    /**
     * 音乐建议的目标：优先系统里注册了 `CATEGORY_APP_MUSIC` 的那个应用。
     *
     * 返回 (包名, 应用名, 入口 ComponentName)；一个都没有时不出建议 ——
     * 「点一下打开」点不开是最糟的体验。
     */
    private fun musicTarget(): Triple<String, String, android.content.ComponentName>? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
        val resolved =
            runCatching {
                context.packageManager.resolveActivity(intent, 0)
            }.getOrNull() ?: return null
        val activity = resolved.activityInfo ?: return null
        val packageName = activity.packageName
        if (packageName == context.packageName) return null
        val label =
            runCatching {
                val info = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrNull() ?: packageName
        return Triple(packageName, label, android.content.ComponentName(packageName, activity.name))
    }

    private fun AudioDeviceInfo.isHeadsetLike(): Boolean =
        when (type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            -> true

            else -> false
        }

    private companion object {
        /** 建议没有真正的来源应用，用一个稳定伪包名做身份键（不会与真实应用冲突）。 */
        const val MODULE_PACKAGE = "io.github.mangi.flymefreeform.suggestion"
    }
}
