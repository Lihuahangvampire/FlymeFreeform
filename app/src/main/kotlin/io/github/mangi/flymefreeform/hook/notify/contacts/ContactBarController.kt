/*
 * FlymeFreeform — 小窗底部联系人条（P4-17 宿主部分，跑在 SystemUI 进程）。
 *
 * 一条浮在小窗下沿的头像排：点一下就进那个会话。
 *
 * 窗口走 TYPE_APPLICATION_OVERLAY（和悬浮气泡同一条路），所有窗口操作都包 runCatching ——
 * 这里一旦抛异常就是 SystemUI 崩，条子宁可不显示也不能把人桌面搞挂。
 *
 * 几何由 [ContactBarHook] 从 FlexibleController 的任务回调里递进来（C17 的 bounds）。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout

internal class ContactBarController(
    private val context: Context,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as WindowManager }.getOrNull()

    private var view: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var shownForTaskId = -1
    private var shownSignature = ""
    private var lastTaskId = -1
    private var lastPackage = ""
    private var lastBounds: Rect? = null
    private var samples = 0

    /**
     * 当前最前那个任务的包名（ActivityManager.getRunningTasks 版）。
     *
     * ActivityTaskManager.getTasks 在 C17 恒返回空列表，这条公共 API 路反而能拿到最前一条；
     * 只用来回答「小窗还在不在最前面」，拿不到就返回 null（不据此做判断）。
     */
    internal fun topPackage(): String? =
        runCatching {
            val manager =
                context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                    ?: return@runCatching null
            @Suppress("DEPRECATION")
            manager.getRunningTasks(1)?.firstOrNull()?.topActivity?.packageName
        }.getOrNull()

    /** 屏幕尺寸：判断「这个矩形到底是不是小窗」用（全屏任务不给条子留位置）。 */
    internal fun screenWidth(): Int = context.resources.displayMetrics.widthPixels

    internal fun screenHeight(): Int = context.resources.displayMetrics.heightPixels

    /**
     * 某个小窗任务的状态变了：是聊天应用就摆到它下沿，不是就把条子收掉。
     *
     * 一次只跟一个任务（最后变的那个）—— 多窗同屏时跟最近在动的那个，符合「我正在跟谁聊」。
     */
    fun onTask(taskId: Int, pkg: String, bounds: Rect) {
        lastTaskId = taskId
        lastPackage = pkg
        lastBounds = Rect(bounds)
        if (!RecentContacts.wanted(pkg)) {
            // 非聊天应用：它变成全屏就说明小窗已经让位了，条子跟着收；
            // 只是另一个小窗在动，就不要打断当前这条。
            if (isFullscreen(bounds)) hide()
            return
        }
        val store = RecentContactsStore.instance ?: return
        val list = store.liveFor(pkg).take(MAX_AVATARS)
        if (list.isEmpty()) {
            hide()
            return
        }
        if (samples < 20) {
            samples++
            log(Log.INFO, "CONTACT_BAR_TASK_n$samples" + "_" + pkg + "_" + bounds.toShortString(), null)
        }
        handler.post { render(taskId, pkg, bounds, list, store) }
    }

    fun onTaskGone(taskId: Int) {
        handler.post { if (shownForTaskId == taskId) hideNow() }
    }

    /**
     * 现在是哪个任务在最前面、它是不是小窗。
     *
     * 光靠 FlexibleController 的回调不够：回调只在任务变化时来一次，小窗关掉、进全屏会话、
     * 回桌面这些时机都可能漏掉，条子就会挂在旧位置冒充「桌面上的物件」。所以每次重算都
     * 现去问一次 ActivityTaskManager —— 最前面那个任务不是小窗就直接收掉。
     */
    @Volatile
    var geometry: (() -> ContactBarLiveTask?)? = null

    /** 数据层来了新会话：先问一次当前最前面的任务，问不到才退回上一次的小窗位置。 */
    fun refresh() {
        val live = geometry?.invoke()
        if (live != null) {
            onTask(live.taskId, live.pkg, live.bounds)
            return
        }
        // 问不到（ActivityTaskManager 拿不到任务列表）就退回 FlexibleController 给的位置，
        // 别因为「探测失败」把已经挂好的条子收掉。
        val bounds = lastBounds ?: return
        if (lastTaskId < 0) return
        onTask(lastTaskId, lastPackage, bounds)
    }

    fun hide() {
        handler.post { hideNow() }
    }

    private fun hideNow() {
        val current = view ?: return
        runCatching { windowManager?.removeViewImmediate(current) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_REMOVE_FAILED", it) }
        view = null
        params = null
        shownForTaskId = -1
        shownSignature = ""
    }

    private fun render(
        taskId: Int,
        pkg: String,
        bounds: Rect,
        list: List<RecentContact>,
        store: RecentContactsStore,
    ) {
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        val signature = RecentContacts.signature(list)
        val rebuild = view == null || shownTaskId() != taskId || shownSignature != signature
        val width = barWidth(list.size)
        val height = dp(BAR_HEIGHT_DP)
        // 用户明确要「消息条居中、别太靠底」：横向按屏幕居中，纵向离屏幕底留一段，
        // 不再贴着聊天窗的下沿（真机上 QQ 小窗本身就在底部，贴窗会掉出屏幕）。
        val x = ((screenWidth() - width) / 2)
            .coerceIn(dp(SCREEN_INSET_DP), screenWidth() - width - dp(SCREEN_INSET_DP))
        val y = screenHeight() - height - dp(BOTTOM_MARGIN_DP)
        if (rebuild) {
            hideNow()
            build(taskId, pkg, list, store, width, height)
        }
        val current = view ?: return
        val layoutParams = params ?: return
        layoutParams.x = x
        layoutParams.y = y
        runCatching { windowManager?.updateViewLayout(current, layoutParams) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_UPDATE_FAILED", it) }
        if (samples <= 20) {
            log(Log.INFO, "CONTACT_BAR_SHOWN_n" + samples + "_" + pkg + "_x" + x + "_y" + y, null)
        }
        scheduleRecheck()
        scheduleAutoHide()
    }

    /** 条子是一过性提醒：没人点就自己收，别长期赖在屏幕上。 */
    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHide)
        handler.postDelayed(autoHide, AUTO_HIDE_MS)
    }

    private val autoHide = object : Runnable {
        override fun run() {
            if (view == null) return
            log(Log.INFO, "CONTACT_BAR_HIDE_timeout", null)
            hideNow()
        }
    }

    /**
     * 条子挂着的时候自己盯一眼「小窗还在不在」。
     *
     * 小窗关掉、进全屏、回桌面这几个时机，FlexibleController 的回调经常不来（或者来的是
     * 别的任务的），只靠回调就会出现「人已经到桌面了，头像还挂在屏幕中间」。
     */
    private fun scheduleRecheck() {
        handler.removeCallbacks(recheck)
        handler.postDelayed(recheck, RECHECK_MS)
    }

    private val recheck = object : Runnable {
        override fun run() {
            if (view == null) return
            val live = geometry?.invoke()
            if (live == null) {
                // 小窗可能已经关掉，但「最前任务不是它」并不等于用户不想点这条消息：
                // QQ 收到通知时本来就在后台。所以这里不按最前任务判死，交给自动收起计时器。
                handler.postDelayed(this, RECHECK_MS)
                return
            }
            if (live.taskId != lastTaskId || live.pkg != lastPackage || live.bounds != lastBounds) {
                onTask(live.taskId, live.pkg, live.bounds)
            }
            handler.postDelayed(this, RECHECK_MS)
        }
    }

    private fun shownTaskId(): Int = shownForTaskId

    private fun build(
        taskId: Int,
        pkg: String,
        list: List<RecentContact>,
        store: RecentContactsStore,
        width: Int,
        height: Int,
    ) {
        val manager = windowManager ?: return
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(SIDE_PAD_DP), 0, dp(SIDE_PAD_DP), 0)
            // 用户要求去掉胶囊背景：只留头像本身，别在屏幕上再糊一块深色底。
            setBackgroundColor(Color.TRANSPARENT)
            // 条子自身不抢焦点，点空白处透给小窗
            isClickable = false
        }
        list.forEach { contact ->
            row.addView(avatar(contact, store, dp(AVATAR_DP), pkg))
        }
        // ColorOS 的柔性窗在 APPLICATION_OVERLAY 之上（看得见、点不着），所以按层从高到低试：
        // 状态栏子面板 → 导航栏面板 → 普通应用悬浮窗（兜底）。
        var added = false
        for (type in WINDOW_TYPES) {
            val layoutParams =
                WindowManager.LayoutParams(
                    width,
                    height,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    title = "FlymeFreeformContactBar"
                }
            val ok =
                runCatching { manager.addView(row, layoutParams) }
                    .onFailure { log(Log.WARN, "CONTACT_BAR_ADD_FAILED_t" + type, it) }
                    .isSuccess
            if (ok) {
                view = row
                params = layoutParams
                shownForTaskId = taskId
                shownSignature = RecentContacts.signature(list)
                added = true
                log(Log.INFO, "CONTACT_BAR_TYPE_" + type, null)
                break
            }
        }
        if (!added) {
            view = null
            params = null
        }
    }

    private fun avatar(contact: RecentContact, store: RecentContactsStore, size: Int, pkg: String): View =
        ImageView(context).apply {
            layoutParams =
                LinearLayout.LayoutParams(size, size).apply {
                    marginStart = dp(AVATAR_GAP_DP / 2)
                    marginEnd = dp(AVATAR_GAP_DP / 2)
                }
            scaleType = ImageView.ScaleType.CENTER_CROP
            val bitmap = runCatching { store.avatarFile(contact)?.let { BitmapFactory.decodeFile(it.path) } }.getOrNull()
            if (bitmap != null) {
                setImageBitmap(bitmap)
            } else {
                setBackgroundColor(FALLBACK_COLOR)
            }
            contentDescription = contact.chat
            isClickable = true
            setOnClickListener { open(contact, store, pkg) }
        }

    /** 点头像：优先 send 那条通知自己的 PendingIntent（等于点通知，直达会话），否则拉起应用。 */
    private fun open(contact: RecentContact, store: RecentContactsStore, pkg: String) {
        val sent =
            runCatching {
                val target = store.openTarget(contact) ?: return@runCatching false
                target.send()
                true
            }.getOrDefault(false)
        log(Log.INFO, "CONTACT_BAR_OPEN_" + (if (sent) "pi" else "app") + "_" + contact.chat, null)
        // 点开过的会话立刻从条子上摘掉：那条通知已经被消费，留着只会让人重复点同一个会话。
        store.markOpened(contact)
        if (!sent) {
            runCatching {
                val launch =
                    context.packageManager.getLaunchIntentForPackage(pkg)
                        ?: return@runCatching
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(launch)
            }.onFailure { log(Log.WARN, "CONTACT_BAR_LAUNCH_FAILED", it) }
        }
        // 这里不再整条收起来：小窗还在就留着，只把这个会话从条子上摘掉；
        // 真的离开小窗形态（进全屏会话、回桌面）由 recheck 收尾。
        handler.postDelayed({ refresh() }, OPEN_SETTLE_MS)
    }

    private fun barWidth(count: Int): Int =
        dp(SIDE_PAD_DP) * 2 + count * dp(AVATAR_DP) + (count - 1).coerceAtLeast(0) * dp(AVATAR_GAP_DP)

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    /** 全屏任务：宽高都贴着屏幕（留 2% 容差，状态栏/挖孔会让它略微不满）。 */
    private fun isFullscreen(bounds: Rect): Boolean {
        val metrics = context.resources.displayMetrics
        val slackWidth = metrics.widthPixels / 50
        val slackHeight = metrics.heightPixels / 50
        return bounds.width() >= metrics.widthPixels - slackWidth &&
            bounds.height() >= metrics.heightPixels - slackHeight
    }

    private companion object {
        const val MAX_AVATARS = 5
        const val AVATAR_DP = 40
        const val AVATAR_GAP_DP = 6
        const val SIDE_PAD_DP = 6
        const val BAR_HEIGHT_DP = 52
        const val BOTTOM_INSET_DP = 10

        /** 条子离屏幕底的距离：太贴底会被手势条压住，也不好看。 */
        const val BOTTOM_MARGIN_DP = 120

        /** 没人点多久自己收（毫秒）。 */
        const val AUTO_HIDE_MS = 8000L

        /** 条子挂在小窗下沿「外侧」时，与窗底的间距。 */
        const val BOTTOM_GAP_DP = 6

        /** 距离屏幕边缘至少留这么多，免得被圆角/手势条切掉。 */
        const val SCREEN_INSET_DP = 4

        /** 条子挂着时多久自检一次「小窗还在不在」。 */
        const val RECHECK_MS = 800L

        /** 点完头像等目标页面起来再重算。 */
        const val OPEN_SETTLE_MS = 600L
        val BAR_COLOR = Color.argb(0xE6, 0x2B, 0x2B, 0x2E)
        val FALLBACK_COLOR = Color.rgb(0x55, 0x55, 0x5A)

        /** 状态栏子面板 2041 → 导航栏面板 2024 → 应用悬浮窗 2038。 */
        val WINDOW_TYPES = intArrayOf(2041, 2024, 2038)
    }
}

/** 当前最前面那个任务的身份 + 矩形；只有它是小窗时才会被返回。 */
internal data class ContactBarLiveTask(
    val taskId: Int,
    val pkg: String,
    val bounds: Rect,
)
