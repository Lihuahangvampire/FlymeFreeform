package io.github.mangi.flymefreeform.hook.zoom

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.ConcurrentHashMap

/**
 * @author bomo 长按**迷你窗**静音 / 再长按恢复（移植自 Free 的 ColorOsWindowGestures）。
 *
 * 命中条件：按下的那一刻窗口已经是迷你窗、按压点落在它的**可见**矩形内、持续超过系统长按
 * 阈值、位移不超过触摸 slop。
 *
 * 为什么形态必须在 DOWN 当帧锁定：长按普通小窗是系统自己的「缩成迷你窗」手势，等到长按
 * 阈值再判形态，普通小窗已经被系统缩成迷你窗了，同一段长按就会被误判成迷你窗长按——用户
 * 每次想缩小窗口都会把应用静音。
 *
 * 为什么必须按窗口回收：静音写进的是 AudioService 里按 uid 的播放增益，模块不主动恢复就是
 * 「这个应用被永久静音」。所以静音只跟着**这个窗口**走——迷你窗、点开成的普通小窗、收成的
 * 贴边浮标都继续静音；只有窗口真的关掉（退到后台、划掉任务）才恢复，由 [WindowMuteEvents]
 * 投事件，不轮询。
 */
@SuppressLint("PrivateApi")
internal class MiniWindowMute(
    private val context: Context,
    private val controller: Any,
    private val configuration: ProcessConfiguration,
    private val classLoader: ClassLoader,
    private val handler: Handler,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val longPressTimeout = MUTE_HOLD_MS

    private var pressedTask: Any? = null
    private var armed = false
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var fired = false

    /** 静音时按下的窗口：任务号用来匹配「这个窗口没了」的事件。 */
    private class MutedWindow(val packageName: String, val taskId: Int)

    /** 被本功能静音的 uid → 静音时按下的那个窗口。 */
    private val muted = ConcurrentHashMap<Int, MutedWindow>()

    /** 已经报过「按下了一个浮动窗口但不是迷你窗」的任务号：每个窗口只报一次，避免每次点击都刷日志。 */
    private val reportedNonMini = HashSet<Int>()

    /** 已解析过的浮标控制器（`FloatHandleController.getInstance()`）；不存在则为 null。 */
    @Volatile
    private var floatHandle: Any? = null

    private var floatHandleResolved = false

    init {
        WindowMuteEvents.observe(::onWindowClosed, ::onWindowExited)
    }

    /** 关功能 / 模块停用时把还静着的应用全部放回去，否则会一直没声音。 */
    fun releaseAll() {
        if (muted.isEmpty()) return
        for ((uid, entry) in muted) {
            if (setVolumeForUid(RESTORE_VOLUME, uid, entry.packageName)) muted.remove(uid)
        }
        if (muted.isEmpty()) logger(Log.INFO, "MINI_LONG_PRESS_RELEASED_ALL", null)
    }

    /**
     * 喂一个触摸事件；返回 true 表示这一下已经长按静音过（调用方可以照常继续处理，
     * 系统自己的长按逻辑已经不在这条窗口上）。
     */
    fun onEvent(event: MotionEvent): Boolean {
        if (!isActive()) {
            if (armed) cancel()
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancel()
                fired = false
                downX = event.x
                downY = event.y
                downAt = SystemClock.uptimeMillis()
                val task = miniWindowAt(event.x, event.y) ?: return false
                pressedTask = task
                armed = true
                handler.postDelayed(fire, longPressTimeout)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!armed) return fired
                val dx = event.x - downX
                val dy = event.y - downY
                if (dx * dx + dy * dy > SLOP_PX * SLOP_PX) cancel()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val held = SystemClock.uptimeMillis() - downAt
                // 系统自己的长按（迷你窗的菜单）比我们早一步收走手势时，这里收到的是 CANCEL；
                // 只要按住时间够长就认，不然「按得久反而没生效」。
                if (!fired && pressedTask != null && held >= MUTE_HOLD_MS) fire()
                val wasFired = fired
                if (pressedTask != null) {
                    // 按在迷你窗上的这一下结束：按住多久、有没有真的静音，一行看完。
                    logger(Log.INFO, "MINI_TOUCH_UP_hold" + held + "_fired" + (if (wasFired) 1 else 0), null)
                }
                cancel()
                fired = false
                pressedTask = null
                return wasFired
            }
        }
        return false
    }

    private fun isActive(): Boolean {
        val settings = configuration.snapshot
        return settings.enabled && settings.miniLongPressMuteActive
    }

    private val fire = Runnable { if (armed) fire() }

    /** 真正执行静音；由定时器（正常长按）或 UP/CANCEL 的兜底（系统先收手势）调用。 */
    private fun fire() {
        if (fired) return
        armed = false
        fired = true
        val task = pressedTask ?: return
        logger(Log.INFO, "MINI_LONG_PRESS_FIRED_after" + (SystemClock.uptimeMillis() - downAt), null)
        runCatching { toggleMute(task) }
            .onFailure { logger(Log.WARN, "MINI_LONG_PRESS_MUTE_FAILED", it) }
    }

    private fun cancel() {
        armed = false
        handler.removeCallbacks(fire)
    }

    /**
     * 按下位置所在的迷你窗；普通小窗、贴边悬挂、没有浮动窗口都返回 null。
     *
     * 「可见矩形」用系统自己的 `getFlexibleTaskVisibleBounds()`：迷你窗是缩放后的窗口，
     * task 的 bounds 仍是整块显示区域，按它判定会让「在迷你窗外面长按」也算命中。
     */
    private fun miniWindowAt(x: Float, y: Float): Any? {
        val task = OemReflect.callNoArg(controller, "getTopZoomTask") ?: return null
        val taskBounds = OemReflect.callNoArg(task, "getBounds") as? Rect ?: return null
        val visible =
            (OemReflect.call(controller, "getFlexibleTaskVisibleBounds", task) as? Rect)
                ?.takeIf { !it.isEmpty } ?: taskBounds
        if (!visible.contains(x.toInt(), y.toInt())) return null
        val metrics = context.resources.displayMetrics
        val apiSaysMini = isInState(task, ColorOsFlexibleWindowState.MINI)
        val state = ColorOsFlexibleWindowState.zoomStateOf(task)
        val size =
            "vb" + visible.width() + "x" + visible.height() +
                "_tb" + taskBounds.width() + "x" + taskBounds.height()
        val mini =
            when {
                apiSaysMini == true -> true
                state == ColorOsFlexibleWindowState.MINI -> true
                apiSaysMini == false -> false
                state != ColorOsFlexibleWindowState.UNREADABLE -> false
                // 两条系统判据都拿不到时才按尺寸兜底：宽高都明显小于屏幕才算迷你窗。
                visible.width() > 0 && visible.height() > 0 ->
                    visible.width() * 100 <= metrics.widthPixels * MINI_MAX_SIZE_PERCENT &&
                        visible.height() * 100 <= metrics.heightPixels * MINI_MAX_SIZE_PERCENT
                else -> false
            }
        if (mini) {
            logger(Log.INFO, "MINI_LONG_PRESS_ARMED_api$apiSaysMini" + "_zoom${state}_$size", null)
            return task
        }
        // 普通小窗上的长按要留给系统的「缩成迷你窗」。每个窗口只报一次，用来区分
        // 「判据说不是迷你窗」和「事件根本没到」——两者在用户看来都是「没反应」。
        val taskId = OemReflect.taskIdOf(task)
        if (taskId > 0 && reportedNonMini.add(taskId)) {
            logger(
                Log.INFO,
                "MINI_LONG_PRESS_NOT_MINI_api$apiSaysMini" + "_zoom${state}_$size" +
                    "_task${taskId}_" + (OemReflect.callNoArg(task, "getBasePackageName") as? String),
                null,
            )
        }
        return null
    }

    private fun isInState(task: Any, state: Int): Boolean? =
        OemReflect.call(controller, "isTaskInFlexibleState", task, state) as? Boolean

    private fun toggleMute(task: Any) {
        val packageName = packageNameOf(task)
        if (packageName == null) {
            logger(
                Log.WARN,
                "MINI_LONG_PRESS_NO_PACKAGE_" + task.javaClass.simpleName +
                    "_task" + OemReflect.taskIdOf(task),
                null,
            )
            return
        }
        val uid =
            runCatching { context.packageManager.getApplicationInfo(packageName, 0).uid }
                .getOrNull()
        if (uid == null) {
            logger(Log.WARN, "MINI_LONG_PRESS_NO_UID_$packageName", null)
            return
        }
        val previous = muted.remove(uid)
        if (previous != null) {
            if (setVolumeForUid(RESTORE_VOLUME, uid, packageName)) {
                logger(Log.INFO, "MINI_LONG_PRESS_UNMUTE_$packageName", null)
            } else {
                // 恢复失败就记回台账：窗口关掉时还会再试一次，不能让应用留在静音里。
                muted[uid] = previous
                logger(Log.WARN, "MINI_LONG_PRESS_UNMUTE_UNAVAILABLE_$packageName", null)
            }
            return
        }
        val taskId = OemReflect.taskIdOf(task)
        if (taskId <= 0) {
            // 拿不到任务号就跟不了「这个窗口没了」：宁可不静音，也不要把应用永久静音。
            logger(Log.WARN, "MINI_LONG_PRESS_NO_TASK_ID_$packageName", null)
            return
        }
        if (!setVolumeForUid(MUTED_VOLUME, uid, packageName)) {
            logger(Log.WARN, "MINI_LONG_PRESS_MUTE_UNAVAILABLE_$packageName", null)
            return
        }
        muted[uid] = MutedWindow(packageName, taskId)
        logger(Log.INFO, "MINI_LONG_PRESS_MUTE_$packageName", null)
    }

    /** 窗口所属包名：先问任务本身，再退回根 Activity / base intent 的组件。 */
    private fun packageNameOf(task: Any): String? {
        val direct = (OemReflect.callNoArg(task, "getBasePackageName") as? String)?.takeIf { it.isNotEmpty() }
        if (direct != null) return direct
        val activity =
            (OemReflect.callNoArg(task, "getRootActivity") as? android.content.ComponentName)?.packageName
                ?: (OemReflect.readField(task, "mRealActivity") as? android.content.ComponentName)?.packageName
        if (!activity.isNullOrEmpty()) return activity
        val intent = OemReflect.callNoArg(task, "getBaseIntent") as? android.content.Intent
        return intent?.component?.packageName ?: intent?.`package`
    }

    /** 任务被移除：立刻恢复（来自系统路径，可能正持窗口锁，扔回主线程做）。 */
    private fun onWindowClosed(taskId: Int) {
        if (muted.isEmpty()) return
        handler.post { restore(taskId) }
    }

    /**
     * 一次浮动退场：可能是「退到后台」（＝窗口没了），也可能是「收成贴边浮标」（窗口还在，
     * 静音要继续）。ColorOS 17 收贴边时交来的策略类并不是浮动策略类，靠类名判会把贴边
     * 误判成关闭；所以延迟一点直接问系统：这个任务还在浮标列表里吗。
     */
    private fun onWindowExited(taskId: Int) {
        if (muted.isEmpty()) return
        handler.postDelayed({ if (!isFloating(taskId)) restore(taskId) }, EXIT_SETTLE_MS)
    }

    private fun restore(taskId: Int) {
        val entry = muted.entries.firstOrNull { it.value.taskId == taskId } ?: return
        if (setVolumeForUid(RESTORE_VOLUME, entry.key, entry.value.packageName)) {
            muted.remove(entry.key)
            logger(Log.INFO, "MINI_LONG_PRESS_AUTO_UNMUTE_${entry.value.packageName}", null)
        } else {
            // 恢复失败就把台账留着：关功能 / 停用模块时的 releaseAll 还会再试一次。
            logger(Log.WARN, "MINI_LONG_PRESS_AUTO_UNMUTE_FAILED_${entry.value.packageName}", null)
        }
    }

    /** 这个任务此刻是不是还在贴边浮标列表里（取不到控制器时按「不在」处理）。 */
    private fun isFloating(taskId: Int): Boolean {
        val handle = floatHandleInstance() ?: return false
        return OemReflect.callOne(handle, "isInFloatingList", taskId) as? Boolean ?: false
    }

    private fun floatHandleInstance(): Any? {
        if (!floatHandleResolved) {
            floatHandleResolved = true
            floatHandle =
                runCatching {
                    Class.forName(FLOAT_HANDLE_CONTROLLER, false, classLoader)
                        .getDeclaredMethod("getInstance")
                        .apply { isAccessible = true }
                        .invoke(null)
                }.getOrNull()
            if (floatHandle == null) logger(Log.WARN, "MINI_LONG_PRESS_NO_FLOAT_CONTROLLER", null)
        }
        return floatHandle
    }

    /**
     * 只改这一个 uid 的播放增益：`AudioService.mPlaybackMonitor.mPamExt.setVolumeForUid(...)`。
     * 依次在 ext 与 monitor 上找同名 4 参方法，都找不到返回 false（由调用方记 WARN）。
     */
    private fun setVolumeForUid(volume: Float, uid: Int, packageName: String): Boolean {
        val audioService = audioService()
        if (audioService == null) {
            logger(Log.WARN, "MINI_MUTE_AUDIO_NO_SERVICE", null)
            return false
        }
        val monitor = OemReflect.readField(audioService, "mPlaybackMonitor")
        if (monitor == null) {
            logger(
                Log.WARN,
                "MINI_MUTE_AUDIO_NO_MONITOR_on" + audioService.javaClass.simpleName,
                null,
            )
            return false
        }
        val ext = OemReflect.readField(monitor, "mPamExt")
        for (target in listOfNotNull(ext, monitor)) {
            val method = OemReflect.method(target.javaClass, "setVolumeForUid", 4) ?: continue
            method.isAccessible = true
            return runCatching { method.invoke(target, volume, uid, packageName, true) }.isSuccess
        }
        logger(Log.WARN, "MINI_MUTE_AUDIO_NO_METHOD_on" + monitor.javaClass.simpleName, null)
        return false
    }

    /**
     * 拿到 system_server 里那份 `AudioService` 实例。
     *
     * 注意 `ServiceManager.getService("audio")` 给的是 BinderProxy，上面没有 `mPlaybackMonitor`，
     * 照着它读字段只会拿到 null（Free 的实现就是这样，实际读不到）。所以先按静态实例字段找真的
     * AudioService 对象，实在找不到才退回 Binder（退回那次必然失败，但日志能说清是哪一层断了）。
     */
    private fun audioService(): Any? {
        audioServiceCache?.let { return it }
        audioServiceCache =
            runCatching {
                val type = Class.forName(AUDIO_SERVICE_CLASS, false, classLoader)
                type.declaredFields.firstNotNullOfOrNull { field ->
                    if (!java.lang.reflect.Modifier.isStatic(field.modifiers)) return@firstNotNullOfOrNull null
                    if (!type.isAssignableFrom(field.type)) return@firstNotNullOfOrNull null
                    field.isAccessible = true
                    val value = field.get(null) ?: return@firstNotNullOfOrNull null
                    logger(Log.INFO, "MINI_MUTE_AUDIO_SRC_" + field.name, null)
                    value
                }
            }.getOrNull()
        return audioServiceCache
    }

    private var audioServiceCache: Any? = null

    private companion object {
        /** 位移超过这个像素数就不再算长按。 */
        const val SLOP_PX = 40f

        /**
         * 判定长按的按住时长。
         *
         * 用 280ms 而不是系统的长按阈值（本机约 400ms）：迷你窗自己也吃长按（弹菜单），
         * 谁先到谁赢；等系统的阈值到了，手势已经被它收走，我们只能收到 CANCEL。
         * 280ms 比任何一次误触都长，又刚好比系统早一拍。
         */
        const val MUTE_HOLD_MS = 280L

        /** 静音态与恢复态的音量（per-uid 增益，1f = 正常）。 */
        const val MUTED_VOLUME = 0f
        const val RESTORE_VOLUME = 1f

        /** 退场后等这么久再判「窗口还在不在」：让系统的浮标列表先更新完。 */
        const val EXIT_SETTLE_MS = 900L

        /** 尺寸兜底：宽高都不超过屏幕的这个百分比才算迷你窗。 */
        const val MINI_MAX_SIZE_PERCENT = 55

        const val FLOAT_HANDLE_CONTROLLER = "com.android.server.wm.FloatHandleController"
        const val AUDIO_SERVICE_CLASS = "com.android.server.audio.AudioService"
    }
}
