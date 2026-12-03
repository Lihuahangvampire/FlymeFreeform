/*
 * FlymeFreeform — 通知域：小窗底部联系人条（P4-17 第二步，先探路）。
 *
 * 宿主不能照抄 Oupao：它挂的 `android.view.FlexibleTaskExtraViewManager` 在 C17 上已经没了
 * （framework.jar / services.jar 都扫过）。C17 的小窗状态在 SystemUI 里由
 * `com.oplus.flexiblewindow.FlexibleWindowManager` 和 `com.oplus.flexibletask.FlexibleController`
 * 维护（dex 里能查到 getVisibleFlexibleTaskInfo / hasVisibleFlexibleTasks /
 * visibleFlexibleTaskInfos 这些符号），但具体签名和字段名必须真机确认。
 *
 * 所以这一步只做「探路」：把这两个类的方法名、字段名按段打到日志里，
 * 拿到真机结果后再写取几何与挂窗口的代码。故意不猜签名 —— 猜错了会在真机上
 * 变成「条子不出现」，比没有还难查。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

import android.util.Log
import io.github.libxposed.api.XposedModule

internal class ContactBarProbe(
    private val module: XposedModule,
) {

    fun install(classLoader: ClassLoader) {
        TARGETS.forEachIndexed { index, name ->
            val type = runCatching { Class.forName(name, false, classLoader) }.getOrNull()
            if (type == null) {
                module.log(Log.INFO, TAG, "CONTACT_BAR_PROBE_NO_CLASS_$index", null)
                return@forEachIndexed
            }
            module.log(Log.INFO, TAG, "CONTACT_BAR_PROBE_CLASS_$index" + "_" + type.simpleName, null)
            chunk("M$index", type.declaredMethods.map { it.name }.distinct())
            chunk("F$index", type.declaredFields.map { it.name })
        }
    }

    /** 一段一行：日志行太长会被截断，按 8 个符号切。 */
    private fun chunk(prefix: String, names: List<String>) {
        if (names.isEmpty()) {
            module.log(Log.INFO, TAG, "CONTACT_BAR_PROBE_$prefix" + "_none", null)
            return
        }
        names.chunked(8).forEachIndexed { index, part ->
            module.log(Log.INFO, TAG, "CONTACT_BAR_PROBE_$prefix-$index" + "_" + part.joinToString(","), null)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        val TARGETS =
            listOf(
                "com.oplus.flexiblewindow.FlexibleWindowManager",
                "com.oplus.flexibletask.FlexibleController",
                "com.android.wm.shell.flexibletask.FlexibleTaskTransitionHandler",
            )
    }
}
