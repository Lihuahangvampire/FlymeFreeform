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

    /** 系统任务类，用来从控制器的集合字段里挑出真正的 Task 元素。 */
    private val taskClass: Class<*>? =
        runCatching { Class.forName(TASK_CLASS, false, classLoader) }.getOrNull()

    /** 控制器上「装着 Task 的集合字段」名，懒扫描一次后缓存。 */
    private var listFieldNames: List<String>? = null

    /** 已解析过的浮标控制器（`FloatHandleController.getInstance()`）；不存在则为 null。 */
    @Volatile
    private var floatHandle: Any? = null

    private var floatHandleResolved = false

    init {
        WindowMuteEvents.observe(::onWindowClosed, ::onWindowExited)
        // 开机就把「按 uid 静音」这条链走一遍并打一行结果：不用等用户去长按，日志就能看出
        // AudioService 拿到的是不是真对象、mPlaybackMonitor / mPamExt / setVolumeForUid 在不在。
        handler.post(::probeAudio)
    }

    private fun probeAudio() {
        val service = audioService()
        if (service == null) {
            logger(Log.WARN, "MINI_MUTE_AUDIO_PROBE_no_service", null)
            return
        }
        val monitor = OemReflect.readField(service, "mPlaybackMonitor") ?: playbackMonitorField(service)
        if (monitor == null) {
            logger(
                Log.WARN,
                "MINI_MUTE_AUDIO_PROBE_no_monitor_on" + service.javaClass.simpleName,
                null,
            )
            return
        }
        val ext = OemReflect.readField(monitor, "mPamExt")
        val types =
            listOfNotNull(ext, monitor)
                .firstNotNullOfOrNull { OemReflect.method(it.javaClass, "setVolumeForUid", 4) }
                ?.parameterTypes
                ?.joinToString(",") { it.simpleName }
        val hasMethod = types != null
        logger(
            Log.INFO,
            "MINI_MUTE_AUDIO_PROBE_ok_monitor" + monitor.javaClass.simpleName +
                "_ext" + (if (ext != null) ext.javaClass.simpleName else "none") +
                "_method" + (if (hasMethod) 1 else 0) +
                "_sig(" + (types ?: "-") + ")",
            null,
        )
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
            }            MotionEvent.ACTION_MOVE -> {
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
     *
     * 候选任务不止「最上层那一个」：ColorOS 17 把窗口缩成迷你窗之后，最上层的浮动任务
     * 可能仍是原来那个大窗口（迷你窗是同一任务缩放后的另一层），只问 `getTopZoomTask()`
     * 会一直拿到那个大窗口、永远判成「不是迷你窗」。所以把所有浮动任务都过一遍，
     * 取「可见矩形包含按下点」的那个。
     */
    private fun miniWindowAt(x: Float, y: Float): Any? {
        val metrics = context.resources.displayMetrics
        val candidates = zoomTasks()
        if (candidates.isEmpty()) return null
        var trace = StringBuilder()
        for (task in candidates) {
            val taskBounds = OemReflect.callNoArg(task, "getBounds") as? Rect ?: continue
            val visible =
                (OemReflect.call(controller, "getFlexibleTaskVisibleBounds", task) as? Rect)
                    ?.takeIf { !it.isEmpty } ?: taskBounds
            val apiSaysMini = isInState(task, ColorOsFlexibleWindowState.MINI)
            val state = ColorOsFlexibleWindowState.zoomStateOf(task)
            val hit = visible.contains(x.toInt(), y.toInt())
            trace
                .append("|t").append(OemReflect.taskIdOf(task))
                .append("_vb").append(rectText(visible))
                .append("_api").append(apiSaysMini)
                .append("_z").append(state)
                .append(if (hit) "_HIT" else "_miss")
            if (!hit) continue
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
                logger(
                    Log.INFO,
                    "MINI_LONG_PRESS_ARMED_x" + x.toInt() + "_y" + y.toInt() + "_api$apiSaysMini" +
                        "_zoom${state}_vb" + rectText(visible),
                    null,
                )
                return task
            }
            // 普通小窗上的长按要留给系统的「缩成迷你窗」。每个窗口只报一次，用来区分
            // 「判据说不是迷你窗」和「事件根本没到」——两者在用户看来都是「没反应」。
            val taskId = OemReflect.taskIdOf(task)
            if (taskId > 0 && reportedNonMini.add(taskId)) {
                logger(
                    Log.INFO,
                    "MINI_LONG_PRESS_NOT_MINI_api$apiSaysMini" + "_zoom${state}_vb" + rectText(visible) +
                        "_task${taskId}_" + (OemReflect.callNoArg(task, "getBasePackageName") as? String),
                    null,
                )
            }
            return null
        }
        // 一下都没命中：把每个候选任务的可见矩形都打出来，直接对坐标就知道差在哪。
        logger(Log.INFO, "MINI_TOUCH_MISS_x" + x.toInt() + "_y" + y.toInt() + trace, null)
        return null
    }

    private fun rectText(rect: Rect): String =
        rect.left.toString() + "," + rect.top + "," + rect.right + "," + rect.bottom

    /** 当前所有浮动任务：先按已知方法取，再扫描控制器上的集合字段兜底（只扫一次记住字段）。 */
    private fun zoomTasks(): List<Any> {
        val out = LinkedHashSet<Any>()
        (OemReflect.callNoArg(controller, "getTopZoomTask"))?.let(out::add)
        for (name in TASK_LIST_METHODS) {
            val value = OemReflect.callNoArg(controller, name) ?: continue
            collectTasks(value, out)
        }
        for (name in listFields()) {
            collectTasks(OemReflect.readField(controller, name) ?: continue, out)
        }
        return out.toList()
    }
    private fun collectTasks(value: Any, out: MutableSet<Any>) {
        when (value) {
            is Iterable<*> -> value.forEach { if (looksLikeTask(it)) out.add(it!!) }
            is Map<*, *> -> value.values.forEach { if (looksLikeTask(it)) out.add(it!!) }
        }
    }

    private fun looksLikeTask(value: Any?): Boolean {
        if (value == null) return false
        val type = taskClass ?: return false
        if (!type.isInstance(value)) return false
        return OemReflect.taskIdOf(value) > 0
    }

    /** 控制器上「元素的类型是 Task」的集合字段名；只扫一次。 */
    private fun listFields(): List<String> {
        if (listFieldNames != null) return listFieldNames!!
        val names =
            runCatching {
                controller.javaClass.declaredFields
                    .filter { field ->
                        Iterable::class.java.isAssignableFrom(field.type) ||
                            Map::class.java.isAssignableFrom(field.type)
                    }
                    .onEach { it.isAccessible = true }
                    .mapNotNull { field ->
                        val value = runCatching { field.get(controller) }.getOrNull() ?: return@mapNotNull null
                        val element =
                            when (value) {
                                is Iterable<*> -> value.firstOrNull()
                                is Map<*, *> -> value.values.firstOrNull()
                                else -> null
                            }
                        if (looksLikeTask(element) || element == null) field.name else null
                    }
            }.getOrDefault(emptyList())
        listFieldNames = names
        return names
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
        val monitor = OemReflect.readField(audioService, "mPlaybackMonitor") ?: playbackMonitorField(audioService)
        if (monitor == null) {
            logger(
                Log.WARN,
                "MINI_MUTE_AUDIO_NO_MONITOR_on" + audioService.javaClass.simpleName,
                null,
            )
            return false
        }
        val ext = OemReflect.readField(monitor, "mPamExt")
        val targets = buildList {
            if (ext != null) add(ext)
            add(monitor)
            // 字段名换了也要能用：谁身上有 4 参 setVolumeForUid 就拿谁试。
            fieldValues(monitor).forEach { if (it !== ext) add(it) }
        }
        for (target in targets) {
            val method = OemReflect.method(target.javaClass, "setVolumeForUid", 4) ?: continue
            method.isAccessible = true
            val ok = runCatching { method.invoke(target, *argsFor(method, volume, uid, packageName)) }.isSuccess
            logger(
                if (ok) Log.INFO else Log.WARN,
                "MINI_MUTE_AUDIO_CALL_on" + target.javaClass.simpleName + "_ok" + (if (ok) 1 else 0),
                null,
            )
            if (ok) return true
        }
        logger(Log.WARN, "MINI_MUTE_AUDIO_NO_METHOD_on" + monitor.javaClass.simpleName, null)
        return false
    }

    /** 按参数类型拼实参：各版本 `setVolumeForUid` 的参数顺序不完全一样（float/int 谁在前）。 */
    private fun argsFor(method: java.lang.reflect.Method, volume: Float, uid: Int, pkg: String): Array<Any?> {
        var ints = 0
        return method.parameterTypes.map { type ->
            when {
                type == Float::class.javaPrimitiveType || type == java.lang.Float::class.java -> volume
                type == Int::class.javaPrimitiveType || type == Integer::class.java -> {
                    // 第一个 int 是 uid；若还有第二个 int，当成 flag（1 = 静音生效）。
                    if (ints++ == 0) uid else 1
                }
                type == String::class.java -> pkg
                type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java -> true
                else -> null
            }
        }.toTypedArray()
    }

    /** 按类型名找 `PlaybackActivityMonitor`（字段名各版本会变）。 */
    private fun playbackMonitorField(audioService: Any): Any? =
        fieldValues(audioService).firstOrNull {
            it.javaClass.name.contains("PlaybackActivityMonitor")
        }

    private fun fieldValues(owner: Any): List<Any> {
        var type: Class<*>? = owner.javaClass
        val out = ArrayList<Any>()
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                if (field.type.isPrimitive) continue
                runCatching {
                    field.isAccessible = true
                    val value = field.get(owner) ?: return@runCatching
                    if (value !is String && value !is Number) out.add(value)
                }
            }
            type = type.superclass
        }
        return out
    }

    /**
     * 拿到 system_server 里那份 `AudioService` 实例。
     *
     * `AudioService` 就跑在 system_server 里，所以 `ServiceManager.getService("audio")` 在
     * **本进程内**返回的是它自己那个 Binder 对象（就是 AudioService 实例），不是 BinderProxy——
     * 这条是主路径。先试静态实例字段（有的 ROM 会留一个），没有再退回 ServiceManager。
     * 两条都拿不到时打 `MINI_MUTE_AUDIO_NO_SERVICE`，拿到时打 `SRC_static_<字段>` / `SRC_binder_<类名>`。
     */
    private fun audioService(): Any? {
        audioServiceCache?.let { return it }
        val fromStatic =
            runCatching {
                val type = Class.forName(AUDIO_SERVICE_CLASS, false, classLoader)
                type.declaredFields.firstNotNullOfOrNull { field ->
                    if (!java.lang.reflect.Modifier.isStatic(field.modifiers)) return@firstNotNullOfOrNull null
                    if (!type.isAssignableFrom(field.type)) return@firstNotNullOfOrNull null
                    field.isAccessible = true
                    field.get(null) ?: return@firstNotNullOfOrNull null
                }
            }.getOrNull()
        if (fromStatic != null) {
            logger(Log.INFO, "MINI_MUTE_AUDIO_SRC_STATIC", null)
            audioServiceCache = fromStatic
            return fromStatic
        }
        val fromBinder =
            runCatching {
                Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String::class.java)
                    .invoke(null, "audio")
            }.getOrNull()
        if (fromBinder != null) {
            logger(Log.INFO, "MINI_MUTE_AUDIO_SRC_" + fromBinder.javaClass.simpleName, null)
            audioServiceCache = fromBinder
            return fromBinder
        }
        return null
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
        const val TASK_CLASS = "com.android.server.wm.Task"

        /** 可能返回「全部浮动任务」的候选方法名；不存在就跳过，最后还有字段扫描兜底。 */
        val TASK_LIST_METHODS =
            listOf("getZoomTaskList", "getFlexibleTaskList", "getAllZoomTasks", "getZoomTasks")
    }
}
