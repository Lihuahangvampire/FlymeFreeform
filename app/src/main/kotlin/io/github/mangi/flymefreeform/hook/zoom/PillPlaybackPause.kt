/*
 * FlymeFreeform — 小窗域：长按暂停播放。
 *
 * 为什么不用 MediaController.transportControls：实测「抖音精选」在正常播放时，
 * 它的 MediaSession 一直报 STOPPED(1)，靠这个状态既判断不出「在放」，暂停下去也
 * 不生效。而显式的 KEYCODE_MEDIA_PAUSE 是有效的（真机验证：画面停住、出现播放按钮）。
 *
 * 所以这一层只做两件事：
 *   1. 确认这个包真的有活跃会话（不然按键会打到别的应用身上，那是更糟的错）；
 *   2. 由自己的台账决定发 PAUSE 还是 PLAY——会话状态不可信，只能记「是不是我停的」。
 */

package io.github.mangi.flymefreeform.hook.zoom

import android.content.Context
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

/** @author bomo 长按迷你窗 / 侧边小条时，暂停或继续这个应用自己的播放。 */
internal class PillPlaybackPause(
    private val context: Context,
    private val logger: (Int, String, Throwable?) -> Unit,
) {
    /** 被本功能按停过的包：只有它们会被「再按一次」当成继续。 */
    private val paused = HashSet<String>()

    fun toggle(packageName: String) {
        if (!hasSession(packageName)) {
            logger(Log.WARN, "PILL_PAUSE_NO_SESSION_$packageName", null)
            return
        }
        val resume = paused.contains(packageName)
        val code = if (resume) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
        val action = if (resume) "PLAY" else "PAUSE"
        val ok = dispatch(code)
        if (!ok) {
            logger(Log.WARN, "PILL_${action}_FAILED_$packageName", null)
            return
        }
        if (resume) paused.remove(packageName) else paused.add(packageName)
        logger(Log.INFO, "PILL_${action}_$packageName", null)
    }

    private fun hasSession(packageName: String): Boolean = runCatching {
        val manager = context.getSystemService(MediaSessionManager::class.java)
        manager?.getActiveSessions(null)?.any { it.packageName == packageName } == true
    }.onFailure {
        logger(Log.WARN, "PILL_PAUSE_SESSIONS_FAILED", it)
    }.getOrDefault(false)

    /**
     * 两条路都试：先走 AudioManager 的媒体键分发（语义正确，不改输入流），
     * 拿不到就直接注入按键事件——`input keyevent` 走的就是这条，真机上确定有效。
     */
    private fun dispatch(code: Int): Boolean {
        val viaAudio = runCatching {
            val audio = context.getSystemService(AudioManager::class.java) ?: return@runCatching false
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            true
        }.getOrElse { false }
        if (viaAudio) return true
        // InputManager.injectInputEvent 是隐藏 API，走反射；mode 0 = ASYNC，与 `input keyevent` 一致。
        return runCatching {
            val cls = Class.forName("android.hardware.input.InputManager")
            val manager = cls.getMethod("getInstance").invoke(null) ?: return@runCatching false
            val inject =
                cls.getMethod("injectInputEvent", android.view.InputEvent::class.java, Int::class.javaPrimitiveType)
            val now = SystemClock.uptimeMillis()
            inject.invoke(manager, KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0), 0)
            inject.invoke(manager, KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0), 0)
            true
        }.getOrElse { false }
    }
}
