/*
 * FlymeFreeform — 平行小窗的判定（P4-F）。
 *
 * 场景：微信停在聊天页（全屏）时，从扇形再点微信。
 *
 * - 平常做法：把那个全屏 task 直接变成小窗 —— 聊天页缩成小窗，主界面并不出现；
 * - 平行小窗：另开一个「主界面」小窗，全屏聊天页原地留着、重新顶回前台，
 *   小窗浮在它上面。于是「回消息」和「看列表」两件事能同时进行。
 *
 * 判定只认一件事实：**当前全屏 task 的栈顶 Activity 是不是应用的启动 Activity**。
 * 不是 → 那就是二级页；是 → 用户就在主界面上，原地缩成小窗才是他要的。
 *
 * 刻意不做的判定（都会误伤）：
 * - 「task 里 Activity 数量 > 1」：QQ 一类应用的聊天页由 Splash + 主壳拼出来，数量恒 > 1；
 * - 「窗口是否可见 / 是否前台」：放到 [ParallelZoomPlanner] 里当筛选条件，判定本身保持纯函数。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.config

internal object ParallelZoom {
    /** 判定结果：普通开窗，还是「保留全屏 + 另开小窗」。 */
    enum class Decision {
        Normal,
        Parallel,
    }

    /**
     * 扫描到的一条全屏 task 事实。
     *
     * [topClass] 是栈顶 Activity 的类名（不带包名前缀时按「判定失败」处理）。
     */
    data class FullscreenTask(
        val packageName: String,
        val taskId: Int,
        val topClass: String?,
        /** `TaskInfo.windowingMode`：1 = 全屏，5 = 自由窗口。只在「原地转小窗」时用。 */
        val windowingMode: Int = WINDOWING_MODE_UNKNOWN,
    )

    /**
     * @param packageName 用户这次要点开的包名。
     * @param launcherClass 该应用的启动 Activity 类名（来自扇形条目本身，最可信）。
     * @param task 同包的全屏 task；没有则传 null。
     */
    fun decide(
        enabled: Boolean,
        packageName: String,
        launcherClass: String?,
        task: FullscreenTask?,
    ): Decision {
        if (!enabled) return Decision.Normal
        if (task == null) return Decision.Normal
        // 只处理同一个应用的全屏窗口；别人的全屏窗口跟这次开窗无关。
        if (task.packageName != packageName) return Decision.Normal
        if (launcherClass.isNullOrBlank()) return Decision.Normal
        val top = task.topClass
        if (top.isNullOrBlank()) return Decision.Normal
        return if (sameClass(top, launcherClass)) Decision.Normal else Decision.Parallel
    }

    /**
     * 用户此刻是否就停在该应用的主界面上（栈顶 == 启动 Activity）。
     *
     * 这一半是「原地缩成小窗」的判据：是 → 把这条全屏 task 直接转成小窗；
     * 不是 → 二级页，走平行小窗或普通开窗。
     */
    fun onMainPage(task: FullscreenTask?, launcherClass: String?): Boolean {
        if (task == null) return false
        if (launcherClass.isNullOrBlank()) return false
        return sameClass(task.topClass.orEmpty(), launcherClass)
    }

    /**
     * 类名比较：`getTasks()` 与 `ComponentName` 两处对同一个类的写法可能不同
     * （`com.tencent.mm.ui.LauncherUI` / `com.tencent.mm/.ui.LauncherUI` / `.ui.LauncherUI`）。
     * 统一取「最后一段简单类名」再比 —— 判错的方向是「以为在主界面」＝退回普通开窗，不会误开两份。
     */
    private fun sameClass(left: String, right: String): Boolean =
        simpleName(left) == simpleName(right)

    private fun simpleName(value: String): String {
        val slash = value.lastIndexOf('/')
        val body = if (slash >= 0) value.substring(slash + 1) else value
        val dot = body.lastIndexOf('.')
        return if (dot >= 0) body.substring(dot + 1) else body
    }

    /** `TaskInfo.windowingMode` 里「全屏」的取值，`-1` 表示没读出来。 */
    const val WINDOWING_MODE_FULLSCREEN = 1
    const val WINDOWING_MODE_UNKNOWN = -1
}
