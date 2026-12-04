package io.github.mangi.flymefreeform.hook.notify.contacts

import java.lang.reflect.Method

/**
 * 问系统「这个任务是不是被最小化成屏幕边缘的小气泡了」。
 *
 * 为什么不能看矩形：小窗被「••• → 最小化」之后，`FlexibleController` 一个回调都不发，
 * `RunningTaskInfo` 里的 bounds 也保持原样（真机上是 `(138,160)-(1578,2720)`），
 * 光看尺寸完全区分不出来。ColorOS 自己在 `FlexibleWindowManager` 上留了
 * `getFlexibleMinimizedTaskId()`，直接问它最准。
 */
internal object MiniTaskProbe {
    private var method: Method? = null
    private var instance: Any? = null

    fun install(classLoader: ClassLoader) {
        runCatching {
            val clazz = classLoader.loadClass("com.oplus.flexiblewindow.FlexibleWindowManager")
            method = clazz.getMethod("getFlexibleMinimizedTaskId")
            instance =
                runCatching { clazz.getMethod("getInstance").invoke(null) }.getOrNull()
            if (method?.javaClass != null && !java.lang.reflect.Modifier.isStatic(method!!.modifiers)) {
                // 实例方法必须有实例才调得动。
                if (instance == null) method = null
            }
        }
    }

    /** 探针有没有挂上（只用来打一行日志）。 */
    val available: Boolean get() = method != null

    /** 拿不到就返回 false：宁可不收，也不要因为探针失败把条子弄没。 */
    fun isMinimized(taskId: Int): Boolean {
        if (taskId < 0) return false
        val m = method ?: return false
        return runCatching {
            val target = if (java.lang.reflect.Modifier.isStatic(m.modifiers)) null else instance
            (m.invoke(target) as? Int) == taskId
        }.getOrDefault(false)
    }
}
