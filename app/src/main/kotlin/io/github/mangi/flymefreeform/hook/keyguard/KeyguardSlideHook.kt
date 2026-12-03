/*
 * 锁屏数字键盘「滑动输入密码」（P4 · 系统域）。
 *
 * ## 落点
 * ColorOS 17 的锁屏密码盘换成了 `com.coui.appcompat.passworddial` 体系：
 * 表盘是 FrameLayout，每个数字是一枚 `PasswordDialKeyView`（实测 238×238），
 * 触摸入口就是它自己的 `dispatchTouchEvent(MotionEvent)`。
 * 旧体系（`COUINumericKeyboard#onTouchEvent`）在 C17 上仍然存在，但**一次都收不到触摸**
 * （别的模块的 3071 日志已证实），所以这里只挂新体系，不做旧机型的兼容分支。
 *
 * ## 做法
 * ```
 * DOWN（落在数字键上）  → 自己按下 + 输入 + 震动 + 光效，吃掉事件（整条手势归我们）
 * MOVE                 → 滑到别的数字键中心圈 = 换格输入；原地抖动/键边缘一律不触发
 * UP / CANCEL          → 收掉按压光效，结束接管
 * DOWN（落在侧键上）     → 不接管，原样交回原厂（删除 / 确认有自己的语义）
 * ```
 * 输入本身**不自己算数字**：走原厂按键上的 OnClickListener（`performClick()`），
 * 所以密码圆点、错误抖动、自动校验全都还是原厂那套。
 *
 * ## 边界
 * - 开关关掉 / 系统大类关掉：一个事件都不碰，手感与原厂一致；
 * - 触摸探索（读屏）开着时不接管 —— 那套手势本意是「摸到就念」，抢走会让人没法用；
 * - 键盘 `isEnabled=false`（正在校验、错误锁定）时不接管。
 */

package io.github.mangi.flymefreeform.hook.keyguard

import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.keyguardSlideActive
import io.github.mangi.flymefreeform.hook.ProcessConfiguration

internal class KeyguardSlideHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {

    /** 当前手势是否由我们接管（一旦接管，这条流的 MOVE/UP 必须全吃掉）。 */
    @Volatile private var owned = false

    /**
     * 已经**输入过**的那个键。
     *
     * 不能在一瞬间滑出中心圈时就清空：手指原地长按会有细微 MOVE，抖出圈再抖回来就会被当成
     * 新键，表现成「长按一直连续输入」。只有真的滑到另一个数字键才更新，抬手才清空。
     */
    @Volatile private var lastKey: View? = null

    /** 当前正亮着按压光效的键（和 [lastKey] 分开：允许光效先熄、输入仍去重）。 */
    @Volatile private var visualKey: View? = null

    @Volatile private var downRawX = 0f
    @Volatile private var downRawY = 0f

    /** 防抖阈值（px），首次使用时按当前设备算。 */
    @Volatile private var slopPx = -1f

    /** 我们补发合成事件时置 true，钩子看到就直接放行，避免递归。 */
    private val synthesizing =
        object : ThreadLocal<Boolean>() {
            override fun initialValue(): Boolean = false
        }

    private var inputCount = 0
    private var diagLeft = 6

    fun install(classLoader: ClassLoader) {
        val target = runCatching { classLoader.loadClass(KEY_VIEW_CLASS) }.getOrNull()
        if (target == null) {
            module.log(Log.WARN, TAG, "KEYGUARD_SLIDE_NO_CLASS", null)
            return
        }
        val method =
            runCatching { target.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java) }
                .getOrNull()
        if (method == null) {
            module.log(Log.WARN, TAG, "KEYGUARD_SLIDE_NO_METHOD", null)
            return
        }
        runCatching { method.isAccessible = true }
        module
            .hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId("flymefreeform.keyguard.slide")
            .intercept { chain ->
                val consumed =
                    runCatching {
                        consume(chain.thisObject as? View, chain.getArg(0) as? MotionEvent)
                    }.getOrElse { error ->
                        module.log(Log.WARN, TAG, "KEYGUARD_SLIDE_FAILED", error)
                        false
                    }
                // 返回 true 且不跑原厂：父容器才认为这个 View 仍在处理这条手势，
                // 后续 MOVE/UP 会继续派发过来（返回 false 会在按下之后就收不到 MOVE）。
                if (consumed) true else chain.proceed()
            }
        module.log(Log.INFO, TAG, "KEYGUARD_SLIDE_INSTALLED", null)
    }

    /** @return 是否吃掉这条事件（true = 不执行原厂） */
    private fun consume(view: View?, event: MotionEvent?): Boolean {
        if (view == null || event == null) return false
        // 我们自己补发的 DOWN/CANCEL 必须走原厂实现（震动、光效、pressed 状态）
        if (synthesizing.get() == true) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!configuration.snapshot.keyguardSlideActive || !view.isEnabled) return false
                if (touchExploration(view)) return false
                if (!isDigitKey(view)) {
                    diag("KEYGUARD_SLIDE_NOT_DIGIT", view)
                    return false
                }
                // 上一次手势若异常中断，先收掉残留光效，避免两个键同时亮着
                cancelVisual()
                owned = true
                downRawX = event.rawX
                downRawY = event.rawY
                lastKey = view
                visualKey = view
                tap(view)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!owned) return false
                if (DialHitTest.isJitter(downRawX, downRawY, event.rawX, event.rawY, slop(view))) {
                    return true
                }
                val hit = keyAtScreen(view, event.rawX, event.rawY) ?: return true
                if (hit === lastKey) {
                    // 还是已经输入过的键：只保证光效在它身上，绝不再次输入
                    if (visualKey !== hit) {
                        synthTouch(hit, MotionEvent.ACTION_DOWN)
                        visualKey = hit
                    }
                    return true
                }
                cancelVisual()
                if (isDigitKey(hit)) {
                    lastKey = hit
                    visualKey = hit
                    tap(hit)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!owned) return false
                owned = false
                cancelVisual()
                lastKey = null
                return true
            }
            else -> return false
        }
    }

    /** 替某个键「按一下」：先走原厂 DOWN 光效，再走原厂 OnClickListener 输入。 */
    private fun tap(view: View) {
        synthTouch(view, MotionEvent.ACTION_DOWN)
        val ok = runCatching { view.performClick() }.getOrDefault(false)
        if (inputCount < LOG_INPUT_LIMIT) {
            inputCount++
            module.log(Log.INFO, TAG, "KEYGUARD_SLIDE_INPUT_" + inputCount + "_ok" + ok, null)
        }
    }

    /**
     * 给按键补发一条原厂触摸事件。
     *
     * 只补 DOWN / CANCEL，不补 UP：DOWN 负责震动与按压光效（这两样都写在原厂
     * `dispatchTouchEvent` 里，绕过去就是「点按和滑动都没有动效」），输入交给 `performClick`。
     */
    private fun synthTouch(view: View, action: Int) {
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return
        runCatching {
            val now = android.os.SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, action, width / 2f, height / 2f, 0)
            val previous = synthesizing.get()
            synthesizing.set(true)
            try {
                view.dispatchTouchEvent(event)
            } finally {
                synthesizing.set(previous)
                event.recycle()
            }
        }
    }

    private fun cancelVisual() {
        val view = visualKey ?: return
        visualKey = null
        synthTouch(view, MotionEvent.ACTION_CANCEL)
    }

    /**
     * 这个键是不是数字键（0~9）。
     *
     * **不看文字**：C17 的表盘键不靠 `text` 放数字（自绘 / 图片 / 文字在子 View 里），
     * 按文字判会把所有键都当成「不是数字」。这里只按类型 + 有没有点击回调判断，
     * 具体是几由原厂 OnClickListener 决定。
     */
    private fun isDigitKey(view: View): Boolean {
        val name = view.javaClass.name
        if (name.endsWith("PasswordDialIconKeyView")) return false
        if (name.endsWith("PasswordDialKeyView")) {
            return runCatching { view.hasOnClickListeners() }.getOrDefault(false) || view.isClickable
        }
        return false
    }

    /** 屏幕坐标 → 命中的数字键：往上找几层容器，取面积最小的那个（防父层级误命中）。 */
    private fun keyAtScreen(from: View, rawX: Float, rawY: Float): View? {
        var node: View? = from
        var best: View? = null
        var bestArea = Int.MAX_VALUE
        var level = 0
        while (node != null && level < PARENT_LEVELS) {
            if (node is ViewGroup) {
                val hit = findKey(node, rawX, rawY)
                if (hit != null) {
                    val area = hit.width * hit.height
                    if (area in 1 until bestArea) {
                        best = hit
                        bestArea = area
                    }
                }
            }
            node = node.parent as? View
            level++
        }
        return best
    }

    private fun findKey(group: ViewGroup, rawX: Float, rawY: Float): View? {
        var best: View? = null
        var bestArea = Int.MAX_VALUE
        val location = IntArray(2)
        fun walk(container: ViewGroup, depth: Int) {
            for (index in 0 until container.childCount) {
                val child = container.getChildAt(index) ?: continue
                val name = child.javaClass.name
                if (name.endsWith("PasswordDialKeyView")) {
                    child.getLocationOnScreen(location)
                    val inside =
                        rawX >= location[0] && rawX <= location[0] + child.width &&
                            rawY >= location[1] && rawY <= location[1] + child.height
                    // 换格必须落在该键**中心 2/3 圆**内，键边缘不算命中
                    if (inside &&
                        DialHitTest.inCenterZone(
                            child.width,
                            child.height,
                            rawX - location[0],
                            rawY - location[1],
                        )
                    ) {
                        val area = child.width * child.height
                        if (area in 1 until bestArea) {
                            best = child
                            bestArea = area
                        }
                    }
                }
                if (child is ViewGroup && depth < PARENT_LEVELS) walk(child, depth + 1)
            }
        }
        walk(group, 0)
        return best
    }

    private fun slop(view: View): Float {
        val cached = slopPx
        if (cached > 0f) return cached
        val value =
            runCatching { ViewConfiguration.get(view.context).scaledTouchSlop * SLOP_SCALE }
                .getOrDefault(48f)
        slopPx = value
        return value
    }

    /** 触摸探索（读屏）开着时不接管。 */
    private fun touchExploration(view: View): Boolean = runCatching {
        val manager =
            view.context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE)
                as? android.view.accessibility.AccessibilityManager
        manager?.isTouchExplorationEnabled == true
    }.getOrDefault(false)

    private fun diag(code: String, view: View) {
        if (diagLeft <= 0) return
        diagLeft--
        module.log(
            Log.INFO,
            TAG,
            code + "_" + view.javaClass.simpleName + "_click" +
                runCatching { view.hasOnClickListeners() }.getOrDefault(false),
            null,
        )
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /** ColorOS 17 锁屏密码盘上的单个数字键。 */
        const val KEY_VIEW_CLASS = "com.coui.appcompat.passworddial.key.PasswordDialKeyView"

        /** 从按键往上找几层容器做命中（表盘 → 矩阵 → 页），实测 3 层足够，留点余量。 */
        const val PARENT_LEVELS = 6

        /** 防抖阈值比系统 touchSlop 再宽一点：按压光效缩放会让按键矩形跟着变。 */
        const val SLOP_SCALE = 1.5f

        const val LOG_INPUT_LIMIT = 20
    }
}
