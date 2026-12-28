/*
 * FlymeFreeform — 气泡 v4.1 浮窗回复的独立可聚焦输入窗。
 *
 * 舞台窗口本身是 FLAG_NOT_FOCUSABLE，不能唤出输入法；点「浮窗回复」时在回复条位置盖一个
 * 真实可聚焦的 TYPE_APPLICATION_OVERLAY 窗口（EditText + 发送 + 取消），移除 NOT_FOCUSABLE，
 * softInputMode 设为 STATE_VISIBLE|ADJUST_RESIZE，并主动调用 InputMethodManager.showSoftInput。
 * 发送文本交给 Controller 写回 RemoteInput；取消/收起/切后台立即移除本窗口恢复非聚焦状态。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

@SuppressLint("ViewConstructor")
internal class BubbleReplyWindow(
    private val context: Context,
    private val host: Host,
) {
    interface Host {
        fun onReplySend(text: String)

        fun onReplyCancel()

        fun onImeInsetChanged(insetPx: Int)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }.getOrNull()
    private val density = context.resources.displayMetrics.density

    private var root: LinearLayout? = null
    private var input: EditText? = null
    private var params: WindowManager.LayoutParams? = null
    private var showing = false
    private var lastImeInset = -1
    private val imePollRunnable =
        object : Runnable {
            override fun run() {
                if (!showing) return
                val ime = globalImeInset()
                if (ime != lastImeInset) {
                    lastImeInset = ime
                    host.onImeInsetChanged(ime)
                }
                mainHandler.postDelayed(this, 90L)
            }
        }
    private val focusRunnable = Runnable {
        val edit = input ?: return@Runnable
        if (!showing) return@Runnable
        runCatching {
            edit.requestFocus()
            edit.setSelection(edit.text.length)
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun dp(v: Float): Float = v * density

    private fun dpInt(v: Float): Int = (v * density + 0.5f).toInt()

    /** 回复窗自身尺寸较小，窗口内 IME inset 会被裁剪到窗高；改读全局 WindowMetrics 的真实 IME 高度。 */
    private fun globalImeInset(): Int {
        val wm = windowManager ?: return 0
        return runCatching { wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom }
            .getOrDefault(0)
            .coerceAtLeast(0)
    }

    fun isShowing(): Boolean = showing

    /** 显示并聚焦；窗口添加失败时返回 false，由 Controller 降级为「打开应用回复」。 */
    fun show(rect: RectF): Boolean {
        val wm = windowManager ?: return false
        hide(notify = false)
        return runCatching {
            val edit =
                EditText(context).apply {
                    hint = "输入回复内容…"
                    setHintTextColor(0xFF9A9AA6.toInt())
                    setTextColor(0xFF1C1C22.toInt())
                    textSize = 14f
                    isSingleLine = true
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    imeOptions = EditorInfo.IME_ACTION_SEND
                    background = null
                    setPadding(0, 0, dpInt(6f), 0)
                    setOnEditorActionListener { _, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_SEND) {
                            submit()
                            true
                        } else {
                            false
                        }
                    }
                }
            val send =
                TextView(context).apply {
                    text = "发送"
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    paint.isFakeBoldText = true
                    background = rounded(0xFF007BFF.toInt(), dp(10f))
                    setPadding(dpInt(12f), 0, dpInt(12f), 0)
                    setOnClickListener { submit() }
                }
            val cancel =
                TextView(context).apply {
                    text = "×"
                    textSize = 18f
                    gravity = Gravity.CENTER
                    setTextColor(0xFF6E6E7A.toInt())
                    background = rounded(0x120F121C, dp(12f))
                    setOnClickListener { host.onReplyCancel() }
                }
            val row =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        cornerRadius = dp(13f)
                        setColor(0xF5FFFFFF.toInt())
                        setStroke(dpInt(1.3f), 0xCC007BFF.toInt())
                    }
                    setPadding(dpInt(12f), dpInt(2f), dpInt(5f), dpInt(2f))
                    addView(edit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
                    addView(send, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpInt(32f)).apply { marginEnd = dpInt(5f) })
                    addView(cancel, LinearLayout.LayoutParams(dpInt(30f), dpInt(30f)))
                }
            val lp =
                WindowManager.LayoutParams(
                    rect.width().toInt().coerceAtLeast(120),
                    rect.height().toInt().coerceAtLeast(dpInt(36f)),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = rect.left.toInt()
                    y = rect.top.toInt()
                    softInputMode =
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            row.setOnApplyWindowInsetsListener { _, insets -> insets }
            wm.addView(row, lp)
            root = row
            input = edit
            params = lp
            showing = true
            row.requestApplyInsets()
            mainHandler.postDelayed(focusRunnable, 80L)
            lastImeInset = -1
            mainHandler.postDelayed(imePollRunnable, 60L)
            true
        }.getOrElse {
            safeRemove()
            false
        }
    }

    /** 面板让位 IME 后，回复条位置变了：同步移动输入窗。 */
    fun moveTo(rect: RectF) {
        val wm = windowManager ?: return
        val lp = params ?: return
        val view = root ?: return
        val w = rect.width().toInt().coerceAtLeast(120)
        val h = rect.height().toInt().coerceAtLeast(dpInt(36f))
        val x = rect.left.toInt()
        val y = rect.top.toInt()
        if (lp.width == w && lp.height == h && lp.x == x && lp.y == y) return
        lp.width = w
        lp.height = h
        lp.x = x
        lp.y = y
        runCatching { wm.updateViewLayout(view, lp) }
    }

    private fun submit() {
        val text = input?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            Toast.makeText(context, "先输入回复内容", Toast.LENGTH_SHORT).show()
            return
        }
        host.onReplySend(text)
    }

    fun hide(notify: Boolean = false) {
        mainHandler.removeCallbacks(focusRunnable)
        mainHandler.removeCallbacks(imePollRunnable)
        val wasShowing = showing
        safeRemove()
        lastImeInset = -1
        if (notify && wasShowing) {
            mainHandler.post { host.onReplyCancel() }
        }
    }

    fun release() {
        mainHandler.removeCallbacks(focusRunnable)
        mainHandler.removeCallbacks(imePollRunnable)
        safeRemove()
        lastImeInset = -1
    }

    private fun safeRemove() {
        showing = false
        val view = root
        val edit = input
        root = null
        input = null
        params = null
        if (edit != null) {
            runCatching {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(edit.windowToken, 0)
            }
            runCatching { edit.clearFocus() }
        }
        if (view != null) {
            runCatching { windowManager?.removeViewImmediate(view) }
        }
    }

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
        }
}