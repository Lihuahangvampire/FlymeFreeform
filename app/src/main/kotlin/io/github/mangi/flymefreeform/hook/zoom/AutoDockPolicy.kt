/*
 * FlymeFreeform — 小窗域：自动贴边（移植自 Free 的 AutoDockPolicy）。
 *
 * 判定只看一次前台切换的终点：**新前台必须是桌面**。切到别的应用、锁屏、应用互跳
 * （登录/授权/分享）都不算——那些场景把窗口收成浮标会打断流程，用户只会觉得应用坏了。
 */

package io.github.mangi.flymefreeform.hook.zoom

/** @author bomo 「上滑回桌面就收成浮标」的判定规则。 */
internal object AutoDockPolicy {

    /**
     * 桌面（Launcher）的包名。
     *
     * 本机是 `com.android.launcher`；另外两个是 ColorOS 历来的别名，命中不了也不影响——
     * 判成「不是桌面」只是不动作。
     */
    val HOME_PACKAGES = setOf("com.android.launcher", "com.android.launcher3", "com.oplus.launcher")

    fun isHome(packageName: String?): Boolean = packageName != null && packageName in HOME_PACKAGES

    /** 回到桌面那一刻：新前台是桌面、上一个前台在名单里，才收。 */
    fun shouldDock(active: Boolean, packages: Collection<String>, previousPackage: String?): Boolean =
        active && packages.isNotEmpty() && previousPackage != null && packages.contains(previousPackage)
}
