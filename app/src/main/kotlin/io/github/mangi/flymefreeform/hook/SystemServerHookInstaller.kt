package io.github.mangi.flymefreeform.hook

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.drag.DragUnlockHook
import io.github.mangi.flymefreeform.hook.notify.suggest.ClipboardSuggestionHook
import io.github.mangi.flymefreeform.hook.recents.RecentsBootClear
import io.github.mangi.flymefreeform.hook.launch.ActivityStarterZoomInjector
import io.github.mangi.flymefreeform.hook.zoom.AutoDockHook
import io.github.mangi.flymefreeform.hook.zoom.EdgeDragFullScreenHook
import io.github.mangi.flymefreeform.hook.zoom.FlexibleWindowLimitHook
import io.github.mangi.flymefreeform.hook.zoom.FloatCascadeHook
import io.github.mangi.flymefreeform.hook.zoom.FloatHandleLimitHook
import io.github.mangi.flymefreeform.hook.zoom.MiniDockHook
import io.github.mangi.flymefreeform.hook.zoom.QuickFoldGuardHook
import io.github.mangi.flymefreeform.hook.zoom.ZoomCenterHook
import io.github.mangi.flymefreeform.hook.zoom.ZoomMultiWindowHook
import io.github.mangi.flymefreeform.hook.zoom.ZoomLandscapeSideHook
import io.github.mangi.flymefreeform.hook.zoom.WindowMuteHookInstaller
import io.github.mangi.flymefreeform.platform.coloros.ColorOsFreeformCoordinator
import java.util.concurrent.atomic.AtomicBoolean

internal class SystemServerHookInstaller(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val bound = AtomicBoolean(false)
    private val environment = ModuleEnvironmentState(configuration) { code, exception ->
        module.log(Log.WARN, TAG, code, exception)
    }

    /** @author bomo 自动贴边：前台观察钩子在 install 阶段挂，执行器等 controller 就绪后回填。 */
    private val autoDock = AutoDockHook(module, configuration) { priority, code, throwable ->
        module.log(priority, TAG, code, throwable)
    }

    /** @author bomo 小白条点击的落地实现持有者，见 [ensureNavHandleBridge]。 */
    @Volatile
    private var outsideTap: OutsideTapCloseHookInstaller? = null
    private var navHandleBridgeReady = false

    fun install(classLoader: ClassLoader) {
        installResourcesFallback()
        // @author bomo 配置热生效：App 改完设置推过来的整份快照得有人接（详见 ConfigPushReceiver）。
        installConfigPushReceiver()
        // @author bomo 每一步都单独兜住：某个钩子在本机找不到目标方法时只丢自己，
        // 不能连带把后面的角区协调器一起饿死（ColorOS 17 实测过反射 NPE 把全链中断）。
        // @author bomo 必须早于协调器：角区按下的第一条流就要被吞掉，否则系统手势已经起势。
        step("SYSTEM_GESTURE_SUPPRESS") { SystemGestureSuppressor(module).install(classLoader) }
        step("OUTSIDE_TAP_CLOSE") {
            OutsideTapCloseHookInstaller(module, configuration, environment)
                .also { outsideTap = it }
                .install(classLoader)
        }
        step("HANDLE_SWIPE_UP") {
            HandleSwipeUpHookInstaller(module, configuration, environment).install(classLoader)
        }
        // @author bomo 小窗数量上限与准入：只挂 system_server 的窗口裁决，不影响角区手势。
        step("ZOOM_LIMIT") {
            FlexibleWindowLimitHook(module, configuration) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }.install(classLoader)
        }
        // @author bomo 边缘拖动变全屏：把小窗 caption 的左右触摸区补上并改判动作，
        // 全屏动作仍由系统自己执行，所以撤钩后不会留中间态。
        step("EDGE_DRAG_FULL_SCREEN") {
            EdgeDragFullScreenHook(module, configuration) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }.install(classLoader)
        }
        // @author bomo 轻量打开：只改 ActivityOptions，不代劳创建窗口；任一场景关闭即不读配置。
        step("ACTIVITY_STARTER_ZOOM") {
            ActivityStarterZoomInjector(module, configuration) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }.install(classLoader)
        }
        // @author bomo 横屏小窗落点：只改算完之后那个 Rect 的 x，宽高与动画不动。
        step("ZOOM_LANDSCAPE_SIDE") { ZoomLandscapeSideHook(module, configuration).install(classLoader) }
        // @author bomo 竖屏小窗居中：只在上限=1 时接管 calcLaunchBounds 的横向落点（上游 b61afc2）。
        step("ZOOM_CENTER") { ZoomCenterHook(module, configuration).install(classLoader) }
        step("ZOOM_MULTI") { ZoomMultiWindowHook(module, configuration).install(classLoader) }
        // @author bomo 小窗叠放错开：同一处改 Rect 的 y，只在上限 ≥ 2 时介入。
        step("FLOAT_CASCADE") { FloatCascadeHook(module, configuration).install(classLoader) }
        // @author bomo 迷你浮窗停靠：收成迷你窗时按「右上角起、从右往左」落位（只改坐标）。
        step("MINI_DOCK") { MiniDockHook(module, configuration).install(classLoader) }
        // @author bomo 贴边浮标个数：getter 改返回值 + 加浮标入口改缓存字段，两条路任一生效。
        step("FLOAT_HANDLE_LIMIT") { FloatHandleLimitHook(module, configuration).install(classLoader) }
        // @author bomo 长按静音的回收事件源：任务被移除 / 浮动退场各投一次。
        step("WINDOW_MUTE") {
            WindowMuteHookInstaller(module) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }.install(classLoader)
        }
        // @author bomo 游戏内点击画面自动收起小窗的防重复触发：已收成贴边浮标的任务不再被收起。
        step("QUICK_FOLD_GUARD") { QuickFoldGuardHook(module, configuration).install(classLoader) }
        // @author bomo 自动贴边：只在「桌面成为前台」这一次切换上接管，执行器稍后回填。
        step("AUTO_DOCK") { autoDock.install(classLoader) }
        // @author bomo 剪贴板建议的来源侧：剪贴板内容只有 system_server 读得到，
        // 分类后把一小段文本广播给 SystemUI 去画气泡。
        step("CLIPBOARD_SUGGESTION") {
            ClipboardSuggestionHook(module, configuration) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }.install(classLoader)
        }
        // @author bomo 内容拖拽白名单：只给名单内应用补拖拽配置，游戏模式不接管。
        step("DRAG_UNLOCK") { DragUnlockHook(module, configuration, environment).install(classLoader) }
        // @author bomo 游戏模式里的 Aicy 建议：只改系统那个「游戏免打扰」开关，退出还原。
        step("AICY_GAME_SILENCE") { AicyGameSilenceHook(module, configuration, environment).install() }
        // @author bomo 软重启：只认快照里变大的请求号，写 ctl.restart 让 init 拉起 zygote。
        step("SOFT_REBOOT") { SoftRebootHook(module, configuration).install() }
        // @author bomo 重启后清空最近任务：开机解锁后自己跑一次，不等桌面来清。
        step("RECENTS_BOOT_CLEAR") {
            RecentsBootClear(configuration) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }.schedule(classLoader)
        }
        try {
            val controllerClass = classLoader.loadClass(FLEXIBLE_TASK_CONTROLLER_CLASS)
            val systemReady = controllerClass.getDeclaredMethod("systemReady", Boolean::class.javaPrimitiveType)
            module
                .hook(systemReady)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.flexible_ready")
                .intercept { chain ->
                    val result = chain.proceed()
                    val controller = chain.thisObject
                    if (controller != null && bound.compareAndSet(false, true)) {
                        autoDock.attach(controller)
                        ColorOsFreeformCoordinator(
                            module = module,
                            controller = controller,
                            classLoader = classLoader,
                            configuration = configuration,
                            environmentState = environment,
                            logger = { priority, code, throwable ->
                                module.log(priority, TAG, code, throwable)
                            },
                        ).start()
                    }
                    result
                }
            module.log(Log.INFO, TAG, "SYSTEM_FREEFORM_READY_HOOK_INSTALLED")
        } catch (exception: ReflectiveOperationException) {
            module.log(Log.WARN, TAG, "SYSTEM_FREEFORM_TARGET_UNAVAILABLE", exception)
        } catch (exception: LinkageError) {
            module.log(Log.WARN, TAG, "SYSTEM_FREEFORM_TARGET_LINKAGE_FAILED", exception)
        } catch (exception: Throwable) {
            module.log(Log.WARN, TAG, "SYSTEM_FREEFORM_TARGET_FAILED", exception)
        }
    }

    /**
     * @author bomo 单步安装的护栏。
     *
     * 每个钩子只认自己那套厂商签名，ColorOS 大版本一动就可能整条 `install()` 抛异常，
     * 以前一次反射 NPE 就让角区协调器从未启动、扇形彻底呼不出。这里把失败收在本步，
     * 记一行 `SYSTEM_STEP_FAILED_` 便于定位，后续步骤照常走。
     */
    private inline fun step(code: String, block: () -> Unit) {
        try {
            block()
        } catch (throwable: Throwable) {
            module.log(Log.WARN, TAG, "SYSTEM_STEP_FAILED_$code", throwable)
        }
    }

    /**
     * @author bomo 挂配置推送接收器。
     *
     * system_server 极早期 `getSystemContext()` 能拿到 Context，但里面的 ActivityManager 还没
     * 接上（`registerReceiver` 会 NPE），所以拿不到上下文或注册失败都退避重试，直到成功或次数用尽。
     */
    private fun installConfigPushReceiver(attempt: Int = 0) {
        val context = systemProcessContext()
        if (context != null &&
            ConfigPushReceiver.install(context, configuration) { priority, code, throwable ->
                module.log(priority, TAG, code, throwable)
            }
        ) {
            // @author bomo 小白条点击的接收端与配置推送共用同一个 system context，
            // 拿到上下文就顺路把桥挂上（2026-12-19）。
            ensureNavHandleBridge(context)
            return
        }
        if (attempt >= MAX_CONTEXT_ATTEMPTS) {
            module.log(Log.WARN, TAG, "CONFIG_PUSH_CONTEXT_MISSING", null)
            return
        }
        Handler(Looper.getMainLooper())
            .postDelayed({ installConfigPushReceiver(attempt + 1) }, CONTEXT_RETRY_DELAY_MS)
    }

    /**
     * @author bomo 挂小白条点击的接收端（2026-12-19）。
     *
     * 触摸判定在 SystemUI（那里才有横条 View），动作执行必须回到 system_server，
     * 两边靠 [io.github.mangi.flymefreeform.config.SharedStateProtocol.ACTION_NAV_HANDLE_TAP] 串起来。
     */
    private fun ensureNavHandleBridge(context: android.content.Context) {
        if (navHandleBridgeReady) return
        val bridge =
            ColorOsNavHandleTapBridge(
                context = context,
                handler = Handler(Looper.getMainLooper()),
                configuration = configuration,
                logger = { priority, code, throwable -> module.log(priority, TAG, code, throwable) },
                execute = { action -> outsideTap?.onNavHandleTap(action) },
            )
        bridge.register()
        navHandleBridgeReady = true
    }

    /**
     * @author bomo 资源漂移宽容：侧边栏混淆代码在无障碍/UI 查询里对不存在的资源 ID
     * 调 getText/getString 会抛 Resources$NotFoundException，且未被捕获时会把
     * system_server 主线程带崩（实测：打开自绘面板触发无障碍遍历即重启）。
     * 兜底为返回空串，保持 UI 逻辑继续跑。
     */
    private fun installResourcesFallback() {
        try {
            val resources = Class.forName("android.content.res.Resources")
            val getText = resources.getMethod("getText", Int::class.javaPrimitiveType)
            module
                .hook(getText)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.resources.gettext_fallback")
                .intercept { chain ->
                    try {
                        chain.proceed()
                    } catch (exception: android.content.res.Resources.NotFoundException) {
                        ""
                    }
                }
            module.log(Log.INFO, TAG, "RESOURCES_GETTEXT_FALLBACK_INSTALLED")
        } catch (exception: Throwable) {
            module.log(Log.WARN, TAG, "RESOURCES_GETTEXT_FALLBACK_UNAVAILABLE", exception)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val FLEXIBLE_TASK_CONTROLLER_CLASS = "com.android.server.wm.FlexibleTaskController"
        const val MAX_CONTEXT_ATTEMPTS = 30
        const val CONTEXT_RETRY_DELAY_MS = 1_000L
    }
}
