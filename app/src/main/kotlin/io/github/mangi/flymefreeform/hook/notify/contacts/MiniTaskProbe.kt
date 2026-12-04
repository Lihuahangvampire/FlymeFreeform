package io.github.mangi.flymefreeform.hook.notify.contacts

import android.content.Context
import android.graphics.Rect
import java.lang.reflect.Method

/**
 * 问系统「小窗现在是什么形态、占多大」。
 *
 * 为什么不能看 `RunningTaskInfo` 的矩形：小窗被「••• → 最小化」之后，`FlexibleController`
 * 一个回调都不发，任务矩形也保持原样（真机上一直是 `(138,160)-(1578,2720)`），
 * 光看尺寸完全区分不出正常小窗 / 迷你窗 / 边缘小气泡。
 *
 * ColorOS 自己在 `IOplusActivityTaskManager` 上留了
 * `getFlexibleMinimizedTaskId()`、`getMinimizedBounds(taskId)`、`getFocusBounds(boolean)`，
 * 这里反射拿同一个 binder 的 oplus 接口来问。
 */
internal object MiniTaskProbe {
    private var oplus: Any? = null
    private var minTaskId: Method? = null
    private var minBounds: Method? = null
    private var focusBounds: Method? = null
    private var minimizedInfo: Method? = null
    private var zoomState: Method? = null
    private var clientManager: Any? = null
    private var clientZoom: Method? = null
    private var clientBounds: Method? = null

    /** 客户端 zoom 状态快照：windowShown=false 就是侧边小气泡，scale 是当前缩放比。 */
    data class ZoomClientState(
        val shown: Boolean,
        val scale: Float,
        val windowType: Int,
        val side: Int,
    )

    /** 返回一行状态，装不上时带上失败原因，方便在日志里定位。 */
    fun install(classLoader: ClassLoader): String {
        var step = "start"
        val result = runCatching {
            step = "atm"

            step = "service"
            // 注意：ActivityTaskManager.getService() 返回的是 AIDL proxy，proxy 本身不是 IBinder，
            // 必须直接从 ServiceManager 拿 "activity" 的 binder 再 asInterface。
            val sm = Class.forName("android.os.ServiceManager")
            val service =
                sm.getMethod("getService", String::class.java).invoke(null, "activity") as? android.os.IBinder
                    ?: return@runCatching "service_null"
            step = "stub_class"
            val stub = classLoader.loadClass("android.app.IOplusActivityTaskManager\$Stub")
            step = "asInterface"
            val iface =
                stub.getMethod("asInterface", android.os.IBinder::class.java)
                    .invoke(null, service) ?: return@runCatching "iface_null"
            oplus = iface
            val clazz = iface.javaClass
            step = "methods"
            minTaskId = clazz.getMethod("getFlexibleMinimizedTaskId")
            minBounds = runCatching {
                clazz.getMethod("getMinimizedBounds", Int::class.javaPrimitiveType!!)
            }.getOrNull()
            focusBounds = runCatching {
                clazz.getMethod("getFocusBounds", Boolean::class.javaPrimitiveType!!)
            }.getOrNull()
            zoomState = runCatching { clazz.getMethod("getCurrentZoomWindowState") }.getOrNull()
            minimizedInfo = runCatching {
                classLoader.loadClass("com.oplus.flexiblewindow.FlexibleWindowManager")
                    .getMethod("getMinimizedInfo", Context::class.java)
            }.getOrNull()
            "ok_" + clazz.simpleName
        }
        // 客户端真身：OplusZoomWindowManager 单例就在 SystemUI 进程里，
        // 比 binder 那套（一直返回 null/-1）可靠，直接问它。
        runCatching {
            val client = classLoader.loadClass("com.oplus.zoomwindow.OplusZoomWindowManager")
            clientManager = client.getMethod("getInstance").invoke(null)
            clientZoom = client.getMethod("getCurrentZoomWindowState")
            clientBounds = runCatching {
                client.getMethod(
                    "getZoomBoundsByTaskId",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
            }.getOrNull()
        }
        if (oplus == null) {
            // 退路：旧版的 FlexibleWindowManager 单例（只能回答「最小化的是谁」）。
            val fallback = runCatching {
                val clazz = classLoader.loadClass("com.oplus.flexiblewindow.FlexibleWindowManager")
                val instance = clazz.getMethod("getInstance").invoke(null)
                    ?: return@runCatching "fwm_null"
                oplus = instance
                minTaskId = clazz.getMethod("getFlexibleMinimizedTaskId")
                "fwm_ok"
            }
            return result.getOrElse { step + ":" + it.javaClass.simpleName + ":" + it.message } +
                "|" + fallback.getOrElse { "fwm_" + it.javaClass.simpleName }
        }
        return result.getOrElse { step + ":" + it.javaClass.simpleName + ":" + it.message }
    }

    val available: Boolean get() = oplus != null && minTaskId != null

    /** 方法解析情况，排查用。 */
    fun flags(): String =
        "mb" + (minBounds != null) + "_fb" + (focusBounds != null) + "_mi" + (minimizedInfo != null)

    fun minimizedTaskId(): Int {
        val m = minTaskId ?: return -1
        val target = oplus ?: return -1
        return runCatching { m.invoke(target) as? Int }.getOrNull() ?: -1
    }

    fun isMinimized(taskId: Int): Boolean = taskId >= 0 && minimizedTaskId() == taskId

    fun minimizedBounds(taskId: Int): Rect? {
        val m = minBounds ?: return null
        val target = oplus ?: return null
        return runCatching { m.invoke(target, taskId) as? Rect }.getOrNull()
    }

    /** 当前 zoom 小窗（迷你窗/侧边气泡）的状态，色值见 OplusZoomWindowInfo 的字段。 */
    fun zoomText(): String {
        val info = runCatching {
            if (clientManager != null && clientZoom != null) {
                clientZoom!!.invoke(clientManager)
            } else {
                val m = zoomState ?: return "none"
                val target = oplus ?: return "none"
                m.invoke(target)
            }
        }.getOrNull() ?: return "none"
        val cls = info.javaClass
        fun field(name: String): Any? = runCatching { cls.getField(name).get(info) }.getOrNull()
        return "pkg" + field("cpnName") + "_t" + field("windowType") + "_s" + field("windowShown") +
            "_sc" + field("scale") + "_side" + field("sideOfFloatHandle")
    }

    /** 直接问客户端单例要结构化状态；拿不到（类没加载/反射失败）返回 null。 */
    fun clientState(): ZoomClientState? {
        val manager = clientManager ?: return null
        val method = clientZoom ?: return null
        val info = runCatching { method.invoke(manager) }.getOrNull() ?: return null
        val cls = info.javaClass
        fun field(name: String): Any? = runCatching { cls.getField(name).get(info) }.getOrNull()
        return ZoomClientState(
            shown = field("windowShown") as? Boolean ?: return null,
            scale = field("scale") as? Float ?: 1f,
            windowType = field("windowType") as? Int ?: 0,
            side = field("sideOfFloatHandle") as? Int ?: 0,
        )
    }

    /** 这个 zoom 任务当前的窗口矩形；参数含义按 (taskId, userId=0) 试，拿不到返回 null。 */
    fun zoomBounds(taskId: Int): Rect? {
        val manager = clientManager ?: return null
        val method = clientBounds ?: return null
        return runCatching { method.invoke(manager, taskId, 0) as? Rect }.getOrNull()
    }

    /** 系统自己记的「最小化信息」Bundle，排查用。 */
    fun minimizedInfoText(context: Context): String {
        val m = minimizedInfo ?: return "none"
        val ctx = context.applicationContext ?: context
        val instance = runCatching {
            Class.forName("com.oplus.flexiblewindow.FlexibleWindowManager").getMethod("getInstance").invoke(null)
        }.getOrNull() ?: return "none"
        val bundle = runCatching { m.invoke(instance, ctx) as? android.os.Bundle }.getOrNull() ?: return "none"
        return runCatching {
            bundle.keySet().joinToString(",") { key -> key + "=" + bundle.get(key) }
        }.getOrDefault("none")
            .let { if (it.length > 120) it.take(120) else it }
    }

    /** 当前焦点任务的真实窗口矩形；拿不到就 null。 */
    fun focusBounds(): Rect? {
        val m = focusBounds ?: return null
        val target = oplus ?: return null
        return runCatching { m.invoke(target, true) as? Rect }.getOrNull()
    }
}
