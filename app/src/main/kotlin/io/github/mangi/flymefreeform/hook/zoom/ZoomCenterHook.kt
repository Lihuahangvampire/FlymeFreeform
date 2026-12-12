package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Rect
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.CascadePlacement
import io.github.mangi.flymefreeform.config.CascadeStepRange
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.atomic.AtomicInteger

/**
 * @author bomo 小窗居中：校准 `calcLaunchBounds` 的默认落点（P3-A 之一）。
 *
 * ## 为什么需要
 *
 * 反编译结论（`OplusFlexibleTaskLayoutPolicy`，上游 Free `b61afc2` 实证）：
 * - `offsetSingleFlexibleBounds` 只有 `screenType == 1 && isPortScreen` 才走
 *   `left = centerX - visibleWidth/2`；其它路径是
 *   `left = screenWidth - margin - visibleWidth`，也就是**靠右**。
 * - 不同机型 `screenType` 不同，所以「有的机型居中、有的靠右」。
 *
 * 本仓原先只钩 `avoidOverlappingAreas`（[FloatCascadeHook]），首个窗口没有避让列表，
 * 不会被修正，于是本机（C16，screenType 非 1）就落在靠右。
 *
 * ## 只改哪里
 *
 * 只钩 `calcLaunchBounds(Rect, ArrayList, boolean, FlexibleTaskInfo, int)` —— 所有"新落点"
 * 的公共出口；**不**钩 `layoutLaunchBounds`（缩放/显示变化重排），
 * 这样用户自己拖过的位置不会被拉回中间。
 *
 * 横屏不接管：横屏有独立的「横屏小窗位置」设置（[ZoomLandscapeSideHook]）。
 *
 * ## 生效条件（0.3.2 起不再绑定小窗上限）
 *
 * 小窗大类总闸开即接管；多窗的纵向错开由 [FloatCascadeHook] 负责，与横向居中不冲突。
 * 早期照抄上游写成「且小窗上限 = 1」，实测在该条件下用户常态配置（跟随系统 / ≥2）里
 * 功能完全不生效，等于没修，故 0.3.2 去掉这条门禁。
 */
internal class ZoomCenterHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val applied = AtomicInteger()
    private val skipBudget = AtomicInteger(6)

    fun install(classLoader: ClassLoader) {
        val policy =
            runCatching { classLoader.loadClass(LAYOUT_POLICY_CLASS) }.getOrNull()
        if (policy == null) {
            module.log(Log.WARN, TAG, "ZOOM_CENTER_NO_CLASS", null)
            return
        }
        val targets =
            policy.declaredMethods.filter { method ->
                method.name == CALC_METHOD &&
                    method.parameterTypes.size >= 5 &&
                    method.parameterTypes[0] == Rect::class.java &&
                    method.parameterTypes[2] == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes[4] == Int::class.javaPrimitiveType
            }
        if (targets.isEmpty()) {
            module.log(Log.WARN, TAG, "ZOOM_CENTER_NO_METHOD", null)
            return
        }
        var installed = 0
        targets.forEach { method ->
            runCatching {
                method.isAccessible = true
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.zoom_center.calc." + installed)
                    .intercept { chain ->
                        // 先让系统算完自己的落点，再改 —— 提前改会被后续步骤覆盖。
                        val result = chain.proceed()
                        runCatching {
                            val rect = chain.getArg(0) as? Rect ?: return@runCatching
                            if (rect.width() <= 0) return@runCatching
                            val taskInfo = chain.getArg(3)
                            val flag = chain.getArg(4) as? Int ?: -1
                            val scale =
                                OemReflect.callNoArg(taskInfo, "getScale") as? Float ?: 1f
                            val visibleWidth = (rect.width() * scale).toInt().coerceAtLeast(1)
                            centerIfNeeded(chain.thisObject, rect, visibleWidth, flag, (chain.getArg(1) as? List<*>)?.size ?: 0)
                        }
                            .onFailure { module.log(Log.WARN, TAG, "ZOOM_CENTER_FAILED", it) }
                        result
                    }
                installed++
            }.onFailure { module.log(Log.WARN, TAG, "ZOOM_CENTER_HOOK_FAILED", it) }
        }
        module.log(Log.INFO, TAG, "ZOOM_CENTER_INSTALLED_" + installed, null)
        probeZoomServiceLimits(classLoader)
    }

    /**
     * 一次性探针：把「小窗通道」自己那套数量限制打印出来。
     *
     * 现场结论：上限设 4 后，只有 Via 能与别的应用并存，其它应用开第二个仍把第一个顶掉。
     * Via 走的是柔性任务（windowingMode 100），其它应用走 `startZoomWindow` 的小窗通道，
     * 说明后者有独立上限，不受 `getMaxWinNum` 覆盖影响 —— 先把它报出来，下一轮照着钩。
     */
    private fun probeZoomServiceLimits(classLoader: ClassLoader) {
        probeClass(classLoader, "com.android.server.wm.OplusZoomWindowManagerService", "SVC")
        probeClass(classLoader, "com.android.server.wm.OplusZoomWindowState", "STATE")
        probeClass(classLoader, "com.android.server.wm.OplusFlexibleTaskController", "CTRL")
    }

    /** 打印一个类的 int 方法与字段名，用来找「谁在限制小窗数量」。 */
    private fun probeClass(classLoader: ClassLoader, className: String, shortTag: String) {
        runCatching {
            val cls = classLoader.loadClass(className)
            val methods = cls.declaredMethods
                .filter { it.returnType == Int::class.javaPrimitiveType || it.returnType == Boolean::class.javaPrimitiveType }
                .joinToString(",") { it.name + "/" + it.parameterCount }
            module.log(Log.INFO, TAG, "ZOOM_PROBE_" + shortTag + "_M_" + methods.take(1100), null)
            val fields = cls.declaredFields.joinToString(",") { it.name }
            module.log(Log.INFO, TAG, "ZOOM_PROBE_" + shortTag + "_F_" + fields.take(1100), null)
        }.onFailure { module.log(Log.WARN, TAG, "ZOOM_PROBE_" + shortTag + "_FAILED", it) }
    }

    /** 竖屏、未明确要求靠左/靠右时，把落点改成水平居中。 */
    private fun centerIfNeeded(policy: Any?, rect: Rect, visibleWidth: Int, flag: Int, column: Int) {
        if (!centerEnabled()) return
        if (ZoomCenterGeometry.isSideFlag(flag)) { skip("side_flag", flag); return }
        val windowBounds = OemReflect.readField(policy, "mWindowBounds") as? Rect
        val centerX: Int
        val portrait: Boolean
        if (windowBounds != null && windowBounds.width() > 0 && windowBounds.height() > 0) {
            centerX = windowBounds.centerX()
            portrait = windowBounds.height() > windowBounds.width()
        } else {
            val width = OemReflect.readField(policy, "mScreenWidth") as? Int ?: return
            val height = OemReflect.readField(policy, "mScreenHeight") as? Int ?: return
            centerX = width / 2
            portrait = height > width
        }
        if (!portrait) { skip("landscape", flag); return }
        val targetWidth = rect.width()
        val left = ZoomCenterGeometry.centeredLeft(centerX, visibleWidth)
        // 左右交替：要不要右移由 FloatCascadeHook 按「最近一扇实际落在哪一列」算好放在通道里，
        // 这里取出来执行。注意必须先取 shift 再比较大写，不能像以前那样先 early-return：
        // 系统原生已经把落点算成居中时，early-return 会把右移整个吞掉（真机 2026-12-13 实测只剩上下错开）。
        val shift = ZoomZigzagPending.take()
        val screenRight = windowBounds?.right
        val maxLeft =
            if (screenRight != null && screenRight > 0) (screenRight - visibleWidth).coerceAtLeast(left)
            else left
        val appliedLeft = (left + shift).coerceAtMost(maxLeft)
        val appliedRight = ZoomCenterGeometry.centeredRight(appliedLeft, targetWidth)
        if (rect.left == appliedLeft && rect.right == appliedRight) return
        val oldLeft = rect.left
        rect.left = appliedLeft
        rect.right = appliedRight
        if (shift != 0) {
            module.log(
                Log.INFO,
                TAG,
                "ZOOM_ZIGZAG_COL" + column + "_lx" + appliedLeft + "_dx" + shift,
                null,
            )
        }
        // 前几条留 INFO，方便反馈「有没有生效」；之后不再刷屏。
        if (applied.incrementAndGet() <= APPLIED_INFO_LIMIT) {
            module.log(
                Log.INFO,
                TAG,
                "ZOOM_CENTER_APPLIED_flag" + flag + "_" + oldLeft + "->" + appliedLeft +
                    "_vw" + visibleWidth + "_tw" + targetWidth,
                null,
            )
        }
    }

    /**
     * 小窗总闸开即接管（见类注释「生效条件」）。
     */
    private fun centerEnabled(): Boolean {
        val settings = configuration.snapshot
        return settings.categoryZoomEnabled
    }

    /** 只报前几次：用来区分「钩子没进」与「进了但不该改」，用户反馈时看这一行就够。 */
    private fun skip(reason: String, flag: Int) {
        if (skipBudget.getAndDecrement() > 0) {
            module.log(Log.INFO, TAG, "ZOOM_CENTER_SKIP_" + reason + "_flag" + flag, null)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val LAYOUT_POLICY_CLASS = "com.android.server.wm.OplusFlexibleTaskLayoutPolicy"
        const val CALC_METHOD = "calcLaunchBounds"
        const val APPLIED_INFO_LIMIT = 8
    }
}
