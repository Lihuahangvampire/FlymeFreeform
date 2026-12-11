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

    /**
     * 按「方法名 + 参数个数」找方法；先查本类，再沿父类链。
     *
     * 命中才写缓存：`ConcurrentHashMap` 不接受 null 值，用 `getOrPut` 缓存「找不到」会在
     * Q/WM 这类重载缺失的机型上抛 NPE（ColorOS 17 上实测把整个 system_server 钩子安装带崩）。
     */
    fun method(target: Class<*>, name: String, arity: Int): Method? {
        val key = target.name + "#" + name + "/" + arity
        methodCache[key]?.let { return it }
        val resolved = find(target) { it.name == name && it.parameterCount == arity } ?: return null
        methodCache[key] = resolved
        return resolved
    }

    /** 按「方法名 + 参数类型」找方法；参数类型按可赋值匹配，先查本类再沿父类链。 */
    fun method(target: Class<*>, name: String, vararg parameterTypes: Class<*>): Method? =
        find(target) { candidate ->
            candidate.name == name &&
                candidate.parameterCount == parameterTypes.size &&
                candidate.parameterTypes.withIndex().all { (index, type) ->
                    type.isAssignableFrom(parameterTypes[index]) ||
                        (type.isPrimitive && type == parameterTypes[index])
                }
        }

    /** 在实例所属类上按「方法名 + 参数个数」找方法：调用点直接传对象，不必自己取 `javaClass`。 */
    fun method(target: Any?, name: String, arity: Int): Method? =
        if (target is Class<*>) method(target, name, arity) else target?.let { method(it.javaClass, name, arity) }

    /**
     * 沿父类链按谓词找方法。
     *
     * 必须走父类链：`WindowContainer.getChildCount/getChildAt` 是 protected、且只声明在父类上，
     * 只用 `Class.methods`（仅 public）或只查本类都会拿不到——自动贴边因此空收任务（实测）。
     */
    private fun find(target: Class<*>, predicate: (Method) -> Boolean): Method? {
        var cursor: Class<*>? = target
        while (cursor != null) {
            val declared = runCatching { cursor.declaredMethods.firstOrNull(predicate) }.getOrNull()
            if (declared != null) {
                return runCatching { declared.apply { isAccessible = true } }.getOrNull()
            }
            cursor = cursor.superclass
        }
        return runCatching {
            target.methods.firstOrNull(predicate)?.apply { isAccessible = true }
        }.getOrNull()
    }

    /** 读实例字段（含私有）；找不到返回 null。 */    fun readField(target: Any?, name: String): Any? {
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

    /** 字段缓存同样只存命中：`ConcurrentHashMap` 不接受 null，见 [method]。 */
    private fun field(target: Class<*>, name: String): Field? {
        val key = target.name + "#" + name
        fieldCache[key]?.let { return it }
        var cursor: Class<*>? = target
        var found: Field? = null
        while (cursor != null && found == null) {
            found =
                runCatching { cursor.getDeclaredField(name) }
                    .getOrNull()
                    ?.apply { isAccessible = true }
            cursor = cursor.superclass
        }
        if (found != null) fieldCache[key] = found
        return found
    }
}
