package io.github.mangi.flymefreeform.hook.zoom

/**
 * @author bomo 窗口生命周期的极简事件出口：只关心「这个窗口没了」。
 *
 * 长按静音写的是 AudioService 里按 uid 的播放增益，模块不主动恢复就是「这个应用被永久静音」。
 * 而恢复时机不能轮询（既慢又浪费），只能由系统的退场 / 移除路径投事件。两类事件语义不同：
 *
 * 1. [windowClosed]：任务真的被移除了（划掉、被杀、被系统清理），**立即**恢复；
 * 2. [windowExited]：窗口走了一次浮动退场，可能退到后台（＝没了），也可能是收成贴边浮标
 *    （窗口还在，静音要继续）。退场当时看不出来，由订阅方延迟复核，所以单独一种事件。
 */
internal object WindowMuteEvents {

    @Volatile
    private var closedListener: ((taskId: Int) -> Unit)? = null

    @Volatile
    private var exitedListener: ((taskId: Int) -> Unit)? = null

    fun observe(closed: ((taskId: Int) -> Unit)?, exited: ((taskId: Int) -> Unit)?) {
        closedListener = closed
        exitedListener = exited
    }

    /** 任务被移除；任务号无效时直接忽略。 */
    fun windowClosed(taskId: Int) {
        if (taskId <= 0) return
        runCatching { closedListener?.invoke(taskId) }
    }

    /** 一次浮动退场；任务号无效时直接忽略。 */
    fun windowExited(taskId: Int) {
        if (taskId <= 0) return
        runCatching { exitedListener?.invoke(taskId) }
    }
}
