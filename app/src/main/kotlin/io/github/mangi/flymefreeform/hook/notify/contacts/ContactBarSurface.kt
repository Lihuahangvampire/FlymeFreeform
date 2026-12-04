package io.github.mangi.flymefreeform.hook.notify.contacts

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View

/** 触摸区取值方式：把当前气泡的视觉矩形填进给定 Rect，没有变换时返回 false。 */
internal typealias TouchRegionFill = (Rect) -> Boolean

/** 日志回调（与 `ContactBarController` 的构造函数形参同型）。 */
internal typealias BarLog = (priority: Int, code: String, throwable: Throwable?) -> Unit

/**
 * 把窗口触摸区收紧到气泡的视觉矩形。
 *
 * `ViewTreeObserver.OnComputeInternalInsetsListener` 是 @hide 接口，SDK 里拿不到，
 * 只能反射 + 动态代理挂上去。返回 false 表示挂不上——此时宿主不能开成全屏，
 * 否则会吞掉底层所有点击，调用方必须退回老的小窗口模式。
 */
internal fun installTouchableRegion(
    root: View,
    region: Rect,
    fill: TouchRegionFill,
    log: BarLog,
): Boolean = runCatching {
    val vtoClass = android.view.ViewTreeObserver::class.java
    val listenerClass = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
    val infoClass = Class.forName("android.view.ViewTreeObserver\$InternalInsetsInfo")
    val setInsets = infoClass.getMethod("setTouchableInsets", Int::class.javaPrimitiveType)
    val regionField = infoClass.getField("touchableRegion")
    val proxy = java.lang.reflect.Proxy.newProxyInstance(
        listenerClass.classLoader,
        arrayOf(listenerClass),
    ) { _, method, args ->
        when (method.name) {
            "onComputeInternalInsets" -> {
                val info = args?.getOrNull(0)
                if (info != null) {
                    setInsets.invoke(info, TOUCH_REGION_MODE)
                    val target = regionField.get(info) as android.graphics.Region
                    if (fill(region)) {
                        target.set(region)
                    } else {
                        // 还没有变换就先什么都别要：空区等于整窗不接触摸。
                        target.setEmpty()
                    }
                }
            }
            "toString" -> return@newProxyInstance "ContactBarTouchRegion"
            "hashCode" -> return@newProxyInstance System.identityHashCode(root)
            "equals" -> return@newProxyInstance args?.getOrNull(0) === root
        }
        null
    }
    vtoClass.getMethod("addOnComputeInternalInsetsListener", listenerClass)
        .invoke(root.viewTreeObserver, proxy)
    log(android.util.Log.INFO, "CONTACT_BAR_FULLSCREEN_HOST", null)
    true
}.getOrElse {
    log(android.util.Log.WARN, "CONTACT_BAR_TOUCH_REGION_FAILED", it)
    false
}

/** `InternalInsetsInfo.TOUCHABLE_INSETS_REGION`。 */
internal const val TOUCH_REGION_MODE = 3

/** 没有头像时按会话名画一张「首字 + 由名字决定的底色」。 */
internal fun initialBitmap(name: String, size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val palette = intArrayOf(0xFF5B8DEF.toInt(), 0xFF34C759.toInt(), 0xFFFF9500.toInt(), 0xFFAF52DE.toInt(), 0xFFFF3B30.toInt())
    val color = palette[(name.hashCode() and 0x7FFFFFFF) % palette.size]
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
    }
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
    val text = name.trim().take(1).ifEmpty { "?" }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = Color.WHITE
        textSize = size * 0.52f
        textAlign = Paint.Align.CENTER
    }
    val baseline = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(text, size / 2f, baseline, textPaint)
    return bitmap
}
