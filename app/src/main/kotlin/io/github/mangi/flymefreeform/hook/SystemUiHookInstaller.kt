package io.github.mangi.flymefreeform.hook

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.back.SideSwipeHook
import io.github.mangi.flymefreeform.hook.keyguard.KeyguardSlideHook
import io.github.mangi.flymefreeform.hook.notify.HeadsUpSilenceHook
import io.github.mangi.flymefreeform.hook.notify.NotifBoxCollectHook
import io.github.mangi.flymefreeform.hook.notify.NotifBoxRecorder
import io.github.mangi.flymefreeform.hook.notify.NotifyTickerInstaller
import io.github.mangi.flymefreeform.hook.notify.contacts.ContactBarController
import io.github.mangi.flymefreeform.hook.notify.contacts.ContactBarHook
import io.github.mangi.flymefreeform.hook.sidebarpause.SidebarPauseSystemUiHook
import io.github.mangi.flymefreeform.hook.zoom.FloatHandleMuteHook
import java.util.concurrent.atomic.AtomicBoolean

@SuppressLint("PrivateApi")
internal class SystemUiHookInstaller(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val bound = AtomicBoolean(false)
    private var inputMonitor: SystemUiCornerInputMonitor? = null

    fun install(classLoader: ClassLoader) {
        try {
            // ColorOS 17 把 SystemUI 的 Application 迁到 application.impl 包下；
            // 按候选顺序解析，并用 getMethod 沿层次查找 onCreate。
            val applicationClass =
                SYSTEM_UI_APPLICATION_CLASSES
                    .firstNotNullOfOrNull { name ->
                        runCatching { classLoader.loadClass(name) }.getOrNull()
                    }
                    ?: throw ClassNotFoundException(SYSTEM_UI_APPLICATION_CLASSES.first())
            val onCreate = applicationClass.getMethod("onCreate")
            module
                .hook(onCreate)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.systemui.corner_spy_owner")
                .intercept { chain ->
                    val context = chain.thisObject as? Context
                    if (context == null || !bound.compareAndSet(false, true)) {
                        return@intercept chain.proceed()
                    }
                    // @author bomo 通知收纳箱的早期钩子：NotifPipeline.attach 在
                    // SystemUI Application.onCreate 里就会跑，必须赶在 proceed 之前挂上；
                    // 其余钩子仍然等 onCreate 完成后再装。
                    val notifBox =
                        NotifBoxRecorder(context) { priority, code, throwable ->
                            module.log(priority, TAG, code, throwable)
                        }
                    notifBox.install()
                    val notifBoxCollect =
                        NotifBoxCollectHook(module, configuration, context, notifBox)
                    notifBox.onClear = { notifBoxCollect.restoreAllArchived() }
                    runCatching { notifBoxCollect.install(classLoader) }
                        .onFailure { module.log(Log.WARN, TAG, "NOTIF_BOX_COLLECT_FAILED", it) }

                    val result = chain.proceed()

                    // @author bomo 配置热生效：App 改完设置推过来的整份快照得有人接，
                    // 否则本进程一直用开机时那份（「改回关闭还压横幅」就是这么来的）。
                    ConfigPushReceiver.install(context, configuration) { priority, code, throwable ->
                        module.log(priority, TAG, code, throwable)
                    }
                    // @author bomo 轻量打开·通知路径：需要 Context 查 KeyguardManager，
                    // 所以必须等 SystemUI 的 Application 起来才装。
                    SystemUiNotificationZoomHook(module, configuration, context).install(classLoader)
                    // @author bomo 状态栏滚动通知（通知域首个功能）：挂在 SystemUI 自己的
                    // NotificationListener 上，需要一个 Context 查应用名与锁屏状态。
                    NotifyTickerInstaller(module, configuration, context).install(classLoader)
                    // @author bomo 屏蔽悬浮通知：挂 17 的横屏裁决入口
                    // VisualInterruptionDecisionProviderImpl（旧的 shouldHeadsUp 已不存在）。
                    HeadsUpSilenceHook(module, configuration, context, notifBox).install(classLoader)
                    // @author bomo 长按侧边收起的小条静音：浮标的触摸在 SystemUI 进程里，
                    // 只有这里能收到「按住了那条」，静音本身仍由 system_server 落账。
                    FloatHandleMuteHook(module, configuration, context).install(classLoader)
                    // @author bomo 侧滑扩展：返回手势的每一帧都在 wm.shell 的 BackAnimationController 里，
                    // 只有 SystemUI 进程能观察；动作本身交回 system_server 执行。
                    SideSwipeHook(module, configuration, context).install(classLoader)
                    // SidebarPause 移植：边缘内滑后停顿呼出智能侧边栏（替换原返回手势）。
                    SidebarPauseSystemUiHook(module, configuration, context).install(classLoader)
                    // @author bomo 小窗底部联系人条：几何取自 C17 的 FlexibleController
                    // 任务回调（onTaskAppeared/onTaskInfoChanged），条子本身是 SystemUI
                    // 里的 OVERLAY 窗口，和悬浮气泡同一套做法。
                    runCatching {
                        val bar =
                            ContactBarController(context) { priority, code, throwable ->
                                module.log(priority, TAG, code, throwable)
                            }
                        // 外观 / 打开方式走快照下发：设置进程写不进 SystemUI 的私有目录。
                        val applyBar = { snapshot: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot ->
                            runCatching {
                                bar.applyBarConfig(
                                    snapshot.categoryNotifyEnabled && snapshot.contactBarEnabled,
                                    snapshot.contactBarShape,
                                    snapshot.contactBarCornerDp,
                                    snapshot.contactBarOpenInWindow,
                                    snapshot.contactBarKeepAfterOpen,
                                    snapshot.contactBarAutoHideMs,
                                )
                            }
                        }
                        applyBar(configuration.snapshot)
                        configuration.observe { applyBar(it) }
                        ContactBarHook(module, bar, context).install(classLoader)
                    }.onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_HOOK_INSTALL_FAILED", it) }
                    // @author bomo 小白条单击/双击：横条 View 只在 SystemUI 里，
                    // 动作交给 system_server 的接收端（见 ColorOsNavHandleTapBridge）。
                    NavHandleTapHook(module, configuration, context).install(classLoader)
                    // @author bomo ColorOS 17 起主链路改为 system_server 的 gesture monitor +
                    // 系统手势抑制：SPY 窗口（type=2024）在 17 上收不到事件，却仍会盖住应用
                    // 底部按钮，属于纯副作用，默认不再启用；保留实现供旧版本回退。
                    if (ENABLE_SPY_FALLBACK) {
                        startInputMonitor(context)
                    } else {
                        module.log(Log.INFO, TAG, "SYSTEMUI_CORNER_SPY_DISABLED", null)
                    }
                    result
                }
            module.log(Log.INFO, TAG, "SYSTEMUI_CORNER_SPY_HOOK_INSTALLED")
            // @author bomo 横条沉浸：只碰家条 View 的 onDraw / handleValidTouchEvent，
            // 与角区链路无关，独立安装在 SystemUI 进程里。
            NavigationHandleImmersiveHook(module, configuration).install(classLoader)
            // @author bomo 锁屏数字键盘滑动输入：密码盘（PasswordDialKeyView）在 SystemUI 进程，
            // 只挂它自己的 dispatchTouchEvent，不依赖私有方法名。
            KeyguardSlideHook(module, configuration).install(classLoader)
        } catch (exception: ReflectiveOperationException) {
            module.log(Log.WARN, TAG, "SYSTEMUI_APPLICATION_TARGET_UNAVAILABLE", exception)
        } catch (exception: LinkageError) {
            module.log(Log.WARN, TAG, "SYSTEMUI_APPLICATION_TARGET_LINKAGE_FAILED", exception)
        }
    }

    private fun startInputMonitor(context: Context) {
        try {
            val monitor = SystemUiCornerInputMonitor(context, module, configuration)
            inputMonitor = monitor
            monitor.start()
            module.log(Log.INFO, TAG, "SYSTEMUI_CORNER_SPY_READY")
        } catch (exception: ReflectiveOperationException) {
            module.log(Log.WARN, TAG, "SYSTEMUI_CORNER_SPY_API_UNAVAILABLE", exception)
        } catch (exception: RuntimeException) {
            module.log(Log.WARN, TAG, "SYSTEMUI_CORNER_SPY_START_FAILED", exception)
        } catch (exception: LinkageError) {
            module.log(Log.WARN, TAG, "SYSTEMUI_CORNER_SPY_LINKAGE_FAILED", exception)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /** 旧链路（SystemUI SPY 窗口）总闸；仅在 gesture monitor 完全不可用时才需要打开。 */
        const val ENABLE_SPY_FALLBACK = false
        val SYSTEM_UI_APPLICATION_CLASSES =
            listOf(
                // ColorOS 17
                "com.android.systemui.application.impl.SystemUIApplicationImpl",
                // ColorOS 16 及更早
                "com.android.systemui.SystemUIApplication",
            )
    }
}
