/*
 * FlymeFreeform — 到 ColorOS 自己的 flexible/zoom 服务上的那条桥（0.3.1）。
 *
 * 为什么要它：把「已经在全屏的应用」原地变成小窗，没有公开 API 可用。
 * ColorOS 的 `OplusActivityTaskManagerService` 上有一组 Oplus 接口，`dexdump` 出来的方法表里
 * 恰好有 `startFlexibleWindowForRecentTasks(taskId, Rect)`（最近任务「浮窗」按的就是它）
 * 和 `startZoomWindow(Intent, Bundle, int, String)`（按 Intent 直接开小窗）。
 *
 * 两个坑，都在这层收掉：
 * 1. **不能直接 `IOplusActivityTaskManager$Stub.asInterface(activity_task)`** —— 它的 transaction
 *    code 和 `IActivityTaskManager` 撞号，服务端 `enforceInterface` 直接抛 RemoteException；
 *    必须走 `android.app.OplusActivityTaskManager.getInstance()` 这层封装。
 * 2. 失败一律返回 false / 负数，调用方照旧走原来那条路 —— 桥不通不能变成「点了没反应」。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.platform.coloros

import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import java.lang.reflect.Method

internal class OplusTaskBridge(
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private var helper: Any? = null
    private var startFlexible: Method? = null
    private var startZoom: Method? = null
    private var announced = false

    /** @return 桥是否可用（可用也不代表每次调用都成功，调用结果单独判断）。 */
    fun install(loader: ClassLoader? = null): Boolean {
        helper?.let { return true }
        val instance =
            runCatching {
                val cls =
                    if (loader != null) {
                        loader.loadClass(HELPER)
                    } else {
                        Class.forName(HELPER)
                    }
                cls.getMethod("getInstance").invoke(null)
            }.getOrNull()
        if (instance != null) {
            helper = instance
            val cls = instance.javaClass
            startFlexible =
                runCatching {
                    cls.getMethod(
                        "startFlexibleWindowForRecentTasks",
                        Int::class.javaPrimitiveType!!,
                        Rect::class.java,
                    )
                }.getOrNull()
            startZoom =
                runCatching {
                    cls.getMethod(
                        "startZoomWindow",
                        Intent::class.java,
                        Bundle::class.java,
                        Int::class.javaPrimitiveType!!,
                        String::class.java,
                    )
                }.getOrNull()
        }
        if (!announced) {
            announced = true
            logger(
                Log.INFO,
                "OPLUS_TASK_BRIDGE_" + (if (instance != null) "ok" else "unavailable") +
                    "_flex" + (startFlexible != null) + "_zoom" + (startZoom != null),
                null,
            )
        }
        return instance != null
    }

    /** 把一条已存在的 task 原地转成小窗（孔径：最近任务的「浮窗」按钮）。 */
    fun toFlexible(taskId: Int): Boolean {
        if (!install()) return false
        val method = startFlexible ?: return false
        val target = helper ?: return false
        return runCatching { method.invoke(target, taskId, null) as? Boolean ?: false }
            .getOrElse {
                logger(Log.WARN, "OPLUS_TASK_FLEXIBLE_FAILED t$taskId", it)
                false
            }
    }

    /** 按 Intent 直接开小窗。@return 服务端返回的 taskId；负数表示没开成。 */
    fun zoomByIntent(intent: Intent, userId: Int = 0): Int {
        if (!install()) return -1
        val method = startZoom ?: return -1
        val target = helper ?: return -1
        return runCatching { (method.invoke(target, intent, null, userId, CALLER) as? Int) ?: -1 }
            .getOrElse {
                logger(Log.WARN, "OPLUS_TASK_ZOOM_FAILED", it)
                -1
            }
    }

    private companion object {
        const val HELPER = "android.app.OplusActivityTaskManager"
        /** 传给服务端的调用方标识；ColorOS 用它记账，不需要真实包名。 */
        const val CALLER = "flymefreeform"
    }
}
