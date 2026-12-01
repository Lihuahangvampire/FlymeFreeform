package io.github.mangi.flymefreeform.hook

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * @author bomo 厂商私有类的小反射工具。
 *
 * 移植 Free 的几个 Hook 时都要「按参数个数找方法、按字段名读字段」：OEM 混淆过类内方法名
 * 会变但字段名（mTask / mRegion）相对稳定，参数个数也稳定。统一放这里，避免每个 Hook
 * 各写一份，也让「找不到」只在一处留痕。
 *
 * 所有函数都吞异常并返回 null：钩子里抛出去会被 PROTECTIVE 兜住，但会污染日志、
 * 且可能让厂商逻辑拿到半改的数据，宁可退回原判。
 */
internal object OemReflect {

    private val methodCache = ConcurrentHashMap<String, Method?>()
    private val fieldCache = ConcurrentHashMap<String, Field?>()

    /** 按「方法名 + 参数个数」找方法；先查本类，再沿父类链。 */
    fun method(target: Class<*>, name: String, arity: Int): Method? {
        val key = target.name + "#" + name + "/" + arity
        return methodCache.getOrPut(key) {
            runCatching {
                target.declaredMethods.firstOrNull { it.name == name && it.parameterCount == arity }
                    ?: target.methods.firstOrNull { it.name == name && it.parameterCount == arity }
            }.getOrNull()
        }
    }

    /** 读实例字段（含私有）；找不到返回 null。 */
    fun readField(target: Any?, name: String): Any? {
        if (target == null) return null
        return runCatching {
            field(target.javaClass, name)?.get(target)
        }.getOrNull()
    }

    /** 读 int 字段，缺失按 fallback。 */
    fun readInt(target: Any?, name: String, fallback: Int): Int =
        readField(target, name) as? Int ?: fallback

    /** 读 float 字段，缺失按 fallback。 */
    fun readFloat(target: Any?, name: String, fallback: Float): Float =
        readField(target, name) as? Float ?: fallback

    /** 调无参方法。 */
    fun callNoArg(target: Any?, name: String): Any? {
        if (target == null) return null
        return runCatching {
            method(target.javaClass, name, 0)?.apply { isAccessible = true }?.invoke(target)
        }.getOrNull()
    }

    /** 调单参方法。 */
    fun callOne(target: Any?, name: String, argument: Any?): Any? {
        if (target == null) return null
        return runCatching {
            method(target.javaClass, name, 1)?.apply { isAccessible = true }?.invoke(target, argument)
        }.getOrNull()
    }

    /** 调任意参数个数的方法（按参数个数定位）；匹配不到或参数类型不符都返回 null。 */
    fun call(target: Any?, name: String, vararg arguments: Any?): Any? {
        if (target == null) return null
        return runCatching {
            method(target.javaClass, name, arguments.size)
                ?.apply { isAccessible = true }
                ?.invoke(target, *arguments)
        }.getOrNull()
    }

    /** 读 int 字段，含父类链；用于 `mTaskId` 这类跨版本位置会变的字段。 */
    fun taskIdOf(instance: Any?): Int = readField(instance, "mTaskId") as? Int ?: -1

    private fun field(target: Class<*>, name: String): Field? {
        val key = target.name + "#" + name
        return fieldCache.getOrPut(key) {
            var cursor: Class<*>? = target
            var found: Field? = null
            while (cursor != null && found == null) {
                found =
                    runCatching { cursor.getDeclaredField(name) }
                        .getOrNull()
                        ?.apply { isAccessible = true }
                cursor = cursor.superclass
            }
            found
        }
    }
}
