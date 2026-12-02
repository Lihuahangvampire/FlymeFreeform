package io.github.mangi.flymefreeform.hook.zoom

import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 小窗数量上限与应用准入（移植自 Free 的 `FlexibleWindowLimitHook`，按本项目门禁重写）。
 *
 * 两个子功能互不依赖，各自有开关：
 *
 * 1. **解除应用准入**：`isSupportFlexibleWindow` 在三个系统类里统一放行，让原厂黑名单里
 *    的应用也能进小窗。系统分享面板 / 选择器仍然按原判 —— 否则系统会认为
 *    「这个界面支持小窗」，把分享、选择器统统开成小窗。
 * 2. **数量上限**：把「同时能开几个普通小窗」交给设置值，迷你窗不占额度。
 *
 * ## ColorOS 17 的数量判据（实测自 17.0.1）
 *
 * 超限裁决 `FlexibleTaskController#handleExceedLimitFlexibleTask` 的退场个数是两路取大：
 *
 *     max(0, allVisibleWindowSize - maxNum)  与  max(0, flexibleTasks.size - maxFlexibleTaskNum)
 *
 * 前一路的 `maxNum` 是「总可见窗口上限」（本机 4），把全屏任务、迷你窗、分屏选择都算进
 * 「可见数」；后一路才是用户语义里的「几个小窗」。设置 ≤ 4 时前一路恰好不触发，
 * 一旦拉到 5 以上它就开始替用户踢窗口 —— 这就是「上限拉到 10 不生效」的真因。
 *
 * 所以：`getMaxWinNum` 在 17 上**只抬参不改返回**（改返回会让「一个全屏 + 一个小窗」
 * 立刻判超限，扇形一呼出就收窗），真正超限时在裁决入口把 `maxNum` 抬到当前可见数，
 * 让前一路恒为 0，数量完全由 `getMaxFlexibleTaskNum` 的覆盖值决定。
 */
internal class FlexibleWindowLimitHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val allowInstalled = AtomicBoolean(false)
    private val limitInstalled = AtomicBoolean(false)
    private val firstHitReported = AtomicBoolean(false)
    private val ceilingReported = AtomicBoolean(false)

    fun install(classLoader: ClassLoader) {
        allowInstalled.set(installAllowAnyApp(classLoader) > 0)
        limitInstalled.set(installLimit(classLoader) > 0)
        logger(
            Log.INFO,
            "ZOOM_LIMIT_INSTALLED_v2_allow=" + allowInstalled.get() + "_limit=" + limitInstalled.get() +
                "_sdk=" + Build.VERSION.SDK_INT,
            null,
        )
    }

    // ---------------------------------------------------------------- 准入豁免

    private fun installAllowAnyApp(classLoader: ClassLoader): Int {
        var total = 0
        for (className in SUPPORT_CLASSES) {
            total += hookSupportMethods(classLoader, className)
        }
        if (total == 0) {
            logger(Log.WARN, "ZOOM_ALLOW_NO_METHOD", null)
        }
        return total
    }

    private fun hookSupportMethods(classLoader: ClassLoader, className: String): Int {
        val target = loadClass(classLoader, className) ?: return 0
        var count = 0
        target.declaredMethods
            .filter { it.name == "isSupportFlexibleWindow" && it.returnType == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                val hookId = "flymefreeform.zoom.allow." + shortName(className) + "." + method.parameterCount
                count += hookMethod(method, hookId) { chain ->
                    val original = chain.proceed()
                    // 开关关闭、或调用方是系统分享面板/选择器时，原样返回，不与系统争抢。
                    if (!allowAnyAppActive() || isSystemSheet(chain.args)) original else true
                }
            }
        return count
    }

    private fun allowAnyAppActive(): Boolean = configuration.snapshot.zoomAllowAnyAppEffective

    // ---------------------------------------------------------------- 数量上限

    private fun installLimit(classLoader: ClassLoader): Int {
        var total = 0
        for (className in SUPPORT_CLASSES) {
            total += hookLimitGetters(classLoader, className)
        }
        total += installEvictionCeilingRelief(classLoader)
        return total
    }

    /**
     * 上限类 getter：无参（或单参场景）返回 int、名字带 max 且带 num/count，排除尺寸类。
     *
     * `getMaxWinNum` 是「总可见窗口上限」，17 上**必须保持系统默认**（见类注释），
     * 16 上它才是数量判据，所以只在 SDK < 37 时覆盖。
     */
    private fun hookLimitGetters(classLoader: ClassLoader, className: String): Int {
        val target = loadClass(classLoader, className) ?: return 0
        var count = 0
        target.declaredMethods
            .filter(::isMaxNumGetter)
            .forEach { method ->
                val hookId = "flymefreeform.zoom.limit." + shortName(className) + "." + method.name +
                    "." + method.parameterCount
                count += hookMethod(method, hookId) { chain ->
                    // 重入保护：这些 getter 会互相调用（getAllFlexibleTask 内部也会问上限），
                    // 内层递归只能原样走系统逻辑，否则栈会被自己的钩子吃穿。
                    if (insideLimitGetter.get() == true) return@hookMethod chain.proceed()
                    insideLimitGetter.set(true)
                    try {
                        evaluateLimitGetter(chain)
                    } finally {
                        insideLimitGetter.set(false)
                    }
                }
            }
        return count
    }

    /** getter 钩子的主体；单独抽出来只为了让上面的 try/finally 读起来是直的。 */
    private fun evaluateLimitGetter(chain: io.github.libxposed.api.XposedInterface.Chain): Any? {
        // 只调用一次 proceed：重复进入链路在 libxposed 里是未定义行为。
        val original = chain.proceed() as? Int ?: -1
        val settings = configuration.snapshot
        if (!settings.zoomLimitActive) return original
        val override = settings.zoomMaxWindows + miniCount.get()
        if (firstHitReported.compareAndSet(false, true)) {
            logger(Log.INFO, "ZOOM_LIMIT_FIRST_" + original + "_TO_" + override, null)
        }
        return override
    }

    /** 当前线程是否已在某条上限 getter 里；见调用处的重入说明。 */
    private val insideLimitGetter: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }
    /**
     * 在超限裁决入口把「总可见窗口上限」抬到不低于当前可见数，让退场个数只剩第二路。
     *
     * 只改这一个入参，系统自己的「谁该退、退到哪、动画、同包去重」一概不动。
     */
    private fun installEvictionCeilingRelief(classLoader: ClassLoader): Int {
        val target = loadClass(classLoader, CONTROLLER_CLASS) ?: return 0
        val method =
            target.declaredMethods.firstOrNull { candidate ->
                candidate.name == "handleExceedLimitFlexibleTask" &&
                    candidate.parameterCount == 6 &&
                    candidate.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    candidate.parameterTypes[2] == Int::class.javaPrimitiveType
            } ?: run {
                // 零命中必须留痕：厂商改名后数量上限会静默退回系统值。
                logger(Log.WARN, "ZOOM_LIMIT_CEILING_NO_METHOD", null)
                return 0
            }
        return hookMethod(method, "flymefreeform.zoom.ceiling") { chain ->
            if (!configuration.snapshot.zoomLimitActive) return@hookMethod chain.proceed()
            observeMiniCount(chain.getArg(1))
            val visible = chain.getArg(0) as? Int ?: return@hookMethod chain.proceed()
            val maxNum = chain.getArg(2) as? Int ?: return@hookMethod chain.proceed()
            if (visible <= maxNum) return@hookMethod chain.proceed()
            val raised = maxOf(maxNum, visible)
            if (ceilingReported.compareAndSet(false, true)) {
                logger(
                    Log.INFO,
                    "ZOOM_LIMIT_CEILING_RAISED_" + maxNum + "_TO_" + raised + "_visible" + visible,
                    null,
                )
            }
            val args = chain.args.toTypedArray()
            args[2] = raised
            chain.proceed(args)
        }
    }

    /**
     * 迷你窗数量：**在超限裁决里统计**，不在 getter 里查询。
     *
     * 早期版本在 `getMaxFlexibleTaskNum` 的钩子里反射调用控制器 `getAllFlexibleTask`，
     * 那是与窗口锁交叉取锁（真机实测把 system_server 挂死），改为只统计裁决入口已经
     * 物化好的 `flexibleTasks` 参数 —— 同一把锁内、同一份数据，不再额外取锁。
     *
     * 迷你窗是收起态，不该挤掉普通小窗的额度；它转回普通小窗时这份快照会立刻更新，
     * 所以上限不会「多送一个额度」。
     */
    private fun observeMiniCount(flexibleTasks: Any?) {
        // 默认关闭：这里的 isMini 要反射读 Task 的 OEM 字段，属于「在窗口锁里读 OEM 私有状态」，
        // 一旦厂商实现有额外取锁就会把 system_server 拖死。数量上限本身不依赖它，
        // 先把「迷你窗不占额度」留作开关，等真机跑稳再打开（打开后上限 = 设置值 + 迷你窗数）。
        if (!COUNT_MINI_UNDER_LIMIT) return
        val tasks = flexibleTasks as? Collection<*> ?: return
        val minis = runCatching { tasks.count { ColorOsFlexibleWindowState.isMini(it) } }.getOrDefault(0)
        miniCount.set(minis)
    }

    /** 最近一次裁决看到的迷你窗数量；getter 只读它，不取锁。 */
    private val miniCount = java.util.concurrent.atomic.AtomicInteger(0)
    // ---------------------------------------------------------------- 工具

    private fun isMaxNumGetter(method: Method): Boolean {
        if (method.returnType != Int::class.javaPrimitiveType) return false
        if (method.parameterCount > 1) return false
        val name = method.name.lowercase()
        if (!name.startsWith("get")) return false
        if (name == "getmaxwinnum") return Build.VERSION.SDK_INT < 37
        if (!name.contains("max")) return false
        if (!name.contains("num") && !name.contains("count")) return false
        if (name.contains("width") || name.contains("height") || name.contains("size")) return false
        return true
    }

    private fun loadClass(classLoader: ClassLoader, className: String): Class<*>? =
        try {
            classLoader.loadClass(className)
        } catch (exception: ClassNotFoundException) {
            logger(Log.WARN, "ZOOM_LIMIT_CLASS_MISSING_" + shortName(className), exception)
            null
        } catch (exception: LinkageError) {
            logger(Log.WARN, "ZOOM_LIMIT_LINKAGE_" + shortName(className), exception)
            null
        }

    private inline fun hookMethod(
        method: Method,
        hookId: String,
        crossinline body: (io.github.libxposed.api.XposedInterface.Chain) -> Any?,
    ): Int =
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId(hookId)
                .intercept { chain -> body(chain) }
            1
        }.onFailure { throwable ->
            logger(Log.WARN, "ZOOM_LIMIT_HOOK_FAILED_" + hookId, throwable)
        }.getOrDefault(0)

    /** 系统分享面板 / 选择器所在的包；解除准入不为它们背书。 */
    private fun isSystemSheet(args: List<Any?>): Boolean {
        val intent =
            args.filterIsInstance<Intent>().firstOrNull()
                ?: args.firstNotNullOfOrNull { candidate ->
                    candidate?.let { task ->
                        runCatching {
                            task.javaClass.getMethod("getBaseIntent").invoke(task) as? Intent
                        }.getOrNull()
                    }
                }
                ?: return false
        val target = intent.component?.packageName
            ?: runCatching { intent.`package` }.getOrNull()
            ?: return false
        return target in SYSTEM_SHEET_PACKAGES
    }

    private fun shortName(className: String): String = className.substringAfterLast('.')

    private companion object {
        /** 迷你窗是否从额度里扣除；见 [observeMiniCount] 的风险说明。 */
        const val COUNT_MINI_UNDER_LIMIT = false

        const val CONTROLLER_CLASS = "com.android.server.wm.FlexibleTaskController"

        /** 三个类要同时放行：服务端接口、任务控制器、底层 Intent/ActivityInfo 判定。 */
        val SUPPORT_CLASSES = listOf(
            "com.android.server.wm.FlexibleWindowManagerService",
            CONTROLLER_CLASS,
            "com.android.server.wm.FlexibleWindowUtils",
        )

        val SYSTEM_SHEET_PACKAGES = setOf(
            "com.android.intentresolver",
            "com.google.android.intentresolver",
        )
    }
}
