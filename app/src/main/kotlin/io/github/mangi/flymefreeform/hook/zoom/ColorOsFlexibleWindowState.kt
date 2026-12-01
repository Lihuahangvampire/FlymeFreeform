package io.github.mangi.flymefreeform.hook.zoom

import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * @author bomo ColorOS 浮动窗口的形态读取。
 *
 * 只回答一个问题：这个任务此刻是不是**迷你窗**。数量上限要把迷你窗排除在额度之外，
 * 否则「1 个小窗 + 若干迷你窗」会被系统判超限，把普通小窗踢掉。
 *
 * 判据来自系统自己：`Task.getWrapper().getExtImpl().getFlexibleZoomState()`，
 * 与 `FlexibleCaptionView` 读的是同一个字段 —— `1` 普通小窗、`2` 迷你窗、`8` 贴边悬挂。
 * 读不到时返回 [UNREADABLE]，调用方按「不是迷你窗」处理：宁可少送一个额度，
 * 也不能把普通小窗误判成迷你窗（那会让上限静默失效）。
 */
internal object ColorOsFlexibleWindowState {

    const val MINI = 2

    const val UNREADABLE = -1

    /** 类 → 无参方法表；反射结果只算一次。 */
    private val noArgTable = ConcurrentHashMap<Class<*>, Map<String, Method>>()

    fun zoomStateOf(task: Any?): Int {
        if (task == null) return UNREADABLE
        return runCatching {
            val wrapper = call(task, "getWrapper") ?: return UNREADABLE
            val ext = call(wrapper, "getExtImpl") ?: return UNREADABLE
            call(ext, "getFlexibleZoomState") as? Int ?: UNREADABLE
        }.getOrDefault(UNREADABLE)
    }

    fun isMini(task: Any?): Boolean = zoomStateOf(task) == MINI

    private fun call(receiver: Any, name: String): Any? {
        val method = noArgMethods(receiver.javaClass)[name] ?: return null
        return runCatching {
            method.isAccessible = true
            method.invoke(receiver)
        }.getOrNull()
    }

    /**
     * 无参方法表：先取公开方法，再沿父类链补 `declaredMethods`。
     *
     * OEM 这些 getter 常常只在一个上层实现类里声明为包内可见，`getMethods()` 拿不到，
     * 所以要往下补一层。
     */
    private fun noArgMethods(type: Class<*>): Map<String, Method> =
        noArgTable.getOrPut(type) {
            runCatching {
                val table = HashMap<String, Method>(32)
                type.methods
                    .filter { it.parameterCount == 0 && !it.isSynthetic }
                    .forEach { table.putIfAbsent(it.name, it) }
                var cursor: Class<*>? = type
                while (cursor != null && cursor != Any::class.java) {
                    cursor.declaredMethods
                        .filter { it.parameterCount == 0 && !it.isSynthetic }
                        .forEach { table.putIfAbsent(it.name, it) }
                    cursor = cursor.superclass
                }
                table
            }.getOrDefault(emptyMap())
        }
}
