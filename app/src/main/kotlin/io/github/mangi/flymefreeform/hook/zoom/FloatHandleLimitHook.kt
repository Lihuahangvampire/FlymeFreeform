package io.github.mangi.flymefreeform.hook.zoom

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Field
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 贴边浮标同时保留个数（P3-B2）。
 *
 * ## 上限从哪来
 *
 * `FloatHandleController#getLimitMaxFloatNum()` 返回字段 `mLimitMaxFloatNum`，
 * 该字段在 `loadResource()` 里按机型定死（手机 2 个）。
 *
 * ## 为什么要挂两处
 *
 * 这个 getter 很可能被内联（OEM 编译时优化），改返回值不一定生效；所以在加浮标的入口
 * `updateInfoMapForAdd` 里也先把缓存字段改成设置值 —— 两条路任一生效即可。
 *
 * 0 = 跟随系统，此时两条路都不插手。
 */
internal class FloatHandleLimitHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private var limitField: Field? = null
    private val reported = AtomicBoolean(false)
    private val diagnostics = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun install(classLoader: ClassLoader) {
        val controller =
            runCatching { classLoader.loadClass(CONTROLLER_CLASS) }.getOrNull()
        if (controller == null) {
            module.log(Log.WARN, TAG, "FLOAT_HANDLE_CLASS_MISSING", null)
            return
        }
        val getter =
            controller.declaredMethods.firstOrNull {
                it.name == "getLimitMaxFloatNum" && it.parameterCount == 0 &&
                    it.returnType == Int::class.javaPrimitiveType
            }
        val addPath =
            controller.declaredMethods.firstOrNull {
                it.name.contains("updateInfoMapForAdd") && it.parameterCount == 1
            }
        if (getter == null && addPath == null) {
            module.log(Log.WARN, TAG, "FLOAT_HANDLE_NO_ENTRY", null)
            return
        }
        if (getter != null) {
            runCatching {
                getter.isAccessible = true
                module
                    .hook(getter)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.float_handle.max")
                    .intercept { chain ->
                        val original = chain.proceed()
                        val wanted = wantedLimit() ?: return@intercept original
                        if (original is Int && original != wanted) {
                            reportOnce("FLOAT_HANDLE_LIMIT_GET_" + original + "_TO_" + wanted)
                            wanted
                        } else {
                            original
                        }
                    }
            }.onFailure { module.log(Log.WARN, TAG, "FLOAT_HANDLE_HOOK_FAILED_getter", it) }
        }
        if (addPath != null) {
            runCatching {
                addPath.isAccessible = true
                module
                    .hook(addPath)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.float_handle.add")
                    .intercept { chain ->
                        val wanted = wantedLimit()
                        if (wanted != null) {
                            val field = limitFieldOf(chain.thisObject)
                            val current = field?.let { runCatching { it.getInt(chain.thisObject) }.getOrNull() }
                            if (field != null && current != null && current != wanted) {
                                runCatching { field.setInt(chain.thisObject, wanted) }
                                    .onSuccess {
                                        if (reported.compareAndSet(false, true)) {
                                            module.log(Log.INFO, TAG, "FLOAT_HANDLE_LIMIT_PATCH_" + current + "_TO_" + wanted, null)
                                        }
                                    }
                            }
                        }
                        chain.proceed()
                    }
            }.onFailure { module.log(Log.WARN, TAG, "FLOAT_HANDLE_HOOK_FAILED_add", it) }
        }
        module.log(
            Log.INFO,
            TAG,
            "FLOAT_HANDLE_INSTALLED_g" + (if (getter != null) 1 else 0) + "a" + (if (addPath != null) 1 else 0),
            null,
        )
    }

    /** 当前应当生效的上限；0（跟随系统）或大类关闭时返回 null，保持系统原值。 */
    private fun wantedLimit(): Int? {
        val settings = configuration.snapshot
        if (!settings.floatHandleMaxActive) return null
        return settings.floatHandleMax.takeIf { it > 0 }
    }

    /** 同一诊断码只报一次：这个 getter 会被频繁调用，日志不能刷。 */
    private fun reportOnce(code: String) {
        if (diagnostics.putIfAbsent(code, true) == null) {
            module.log(Log.INFO, TAG, code, null)
        }
    }

    private fun limitFieldOf(instance: Any?): Field? {
        limitField?.let { return it }
        var type: Class<*>? = instance?.javaClass
        var found: Field? = null
        while (type != null && type != Any::class.java && found == null) {
            val candidates = type.declaredFields.filter {
                it.type == Int::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(it.modifiers)
            }
            found =
                candidates.firstOrNull { it.name.equals("mLimitMaxFloatNum", ignoreCase = true) }
                    ?: candidates.firstOrNull {
                        val name = it.name.lowercase()
                        name.contains("limit") && name.contains("max") && name.contains("float")
                    }
            type = type.superclass
        }
        val resolved = found ?: return null
        if (runCatching { resolved.isAccessible = true }.isFailure) return null
        limitField = resolved
        return resolved
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val CONTROLLER_CLASS = "com.android.server.wm.FloatHandleController"
    }
}
