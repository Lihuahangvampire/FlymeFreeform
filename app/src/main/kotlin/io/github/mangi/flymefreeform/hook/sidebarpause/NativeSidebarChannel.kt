package io.github.mangi.flymefreeform.hook.sidebarpause

import android.content.Context
import android.graphics.Rect
import io.github.mangi.flymefreeform.hook.OemReflect

/**
 * ColorOS SystemUI 内部侧边栏通道：`OplusSideBarHelper.startSideBarUI(rect)`。
 *
 * 相比 [PanelBridge] 自己 bind `ISideBarUiServiceHandler`，这条通道让 SystemUI 原生组件
 * 自己处理服务绑定、背景/圆角/描边资源、`gestureIconDismissTime` 以及关闭后的解绑。
 * 部分版本（或未来版本）可能没有该类/方法，此时 [show] 返回 false，由调用方回退
 * [PanelBridge]，保证功能不因版本差异失效。
 */
internal class NativeSidebarChannel(
    loader: ClassLoader,
    private val log: (String) -> Unit,
) {
    private val helperClass: Class<*>? =
        runCatching {
            loader.loadClass(HELPER_CLASS)
        }.getOrNull()

    private val startMethod =
        helperClass?.let { OemReflect.method(it, "startSideBarUI", Rect::class.java) }

    private var helper: Any? = null
    private var warnedUnavailable = false

    fun show(context: Context, rect: Rect): Boolean {
        val type = helperClass ?: return unavailable()
        val method = startMethod ?: return unavailable()
        val target = helperInstance(type, context) ?: return unavailable()
        return runCatching {
            method.invoke(target, Rect(rect))
            log("SIDEBAR_PAUSE_NATIVE_HELPER_INVOKED")
            true
        }.getOrElse {
            helper = null
            log("SIDEBAR_PAUSE_NATIVE_HELPER_FAILED ${it.javaClass.simpleName}")
            false
        }
    }

    private fun unavailable(): Boolean {
        if (!warnedUnavailable) {
            warnedUnavailable = true
            log("SIDEBAR_PAUSE_NATIVE_HELPER_UNAVAILABLE")
        }
        return false
    }

    private fun helperInstance(type: Class<*>, context: Context): Any? {
        helper?.let { return it }
        val app = context.applicationContext ?: context
        val companion =
            runCatching {
                type.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
            }.getOrNull()
        val instance =
            OemReflect.callOne(companion, "getInstance", app)
                ?: runCatching {
                    type.getDeclaredConstructor(Context::class.java)
                        .apply { isAccessible = true }
                        .newInstance(app)
                }.getOrNull()
        helper = instance
        return instance
    }

    private companion object {
        const val HELPER_CLASS =
            "com.oplus.systemui.navigationbar.gesture.sidegesture.bubble.OplusSideBarHelper"
    }
}