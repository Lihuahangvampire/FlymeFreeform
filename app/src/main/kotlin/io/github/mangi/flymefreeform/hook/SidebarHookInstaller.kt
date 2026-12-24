package io.github.mangi.flymefreeform.hook

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.config.ToolCatalogCodec
import io.github.mangi.flymefreeform.platform.coloros.ColorOsAllAppsContent
import io.github.mangi.flymefreeform.platform.coloros.ColorOsAllAppsEndpoint
import io.github.mangi.flymefreeform.platform.coloros.ColorOsSidebarTarget
import io.github.mangi.flymefreeform.platform.coloros.ColorOsToolCatalog
import io.github.mangi.flymefreeform.hook.sidebarpause.SidebarPauseSidebarHook

/** 只注入侧边栏 UI 进程；服务方法照常执行一次，应用/工具的启动仍交给原厂路由。 */
internal class SidebarHookInstaller(private val module: XposedModule, private val configuration: ProcessConfiguration) {
    private var endpoint: ColorOsAllAppsEndpoint? = null

    fun install(loader: ClassLoader) {
        installResourcesFallback()
        installConfigPush()
        SidebarPauseSidebarHook(module, configuration).install(loader)
        val handles = mutableListOf<XposedInterface.HookHandle>()
        try {
            val serviceClass = loader.loadClass(ColorOsSidebarTarget.SERVICE_CLASS)
            require(Service::class.java.isAssignableFrom(serviceClass))
            val bind = serviceClass.getDeclaredMethod("onBind", Intent::class.java)
            val unbind = serviceClass.getDeclaredMethod("onUnbind", Intent::class.java)
            val destroy = serviceClass.getDeclaredMethod("onDestroy")
            require(bind.returnType == IBinder::class.java)
            val allClass = loader.loadClass(ColorOsAllAppsContent.ALL_CLASS)
            val adapter = allClass.getDeclaredMethod("getAllAppAdapter")
            require(adapter.returnType.name == ColorOsAllAppsContent.ADAPTER_CLASS)
            val mainClass = loader.loadClass(ColorOsAllAppsContent.MAIN_CLASS)
            val stateClass = loader.loadClass("${ColorOsAllAppsContent.MAIN_CLASS}\$State")
            // ColorOS 17 / SmartSideBar 17.13 起 changeState 被 R8 混淆（17.13 为 S(State)V）；
            // 按参数类型定位唯一的非静态 void(State) 方法，兼容新旧侧边栏。
            val changeState =
                runCatching { mainClass.getDeclaredMethod("changeState", stateClass) }.getOrElse {
                    mainClass.declaredMethods.firstOrNull { method ->
                        !java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                            method.returnType == Void.TYPE &&
                            method.parameterCount == 1 &&
                            method.parameterTypes[0] == stateClass &&
                            !method.isSynthetic &&
                            !method.name.contains("$")
                    } ?: throw NoSuchMethodException("PanelMainView changeState(State) unavailable")
                }

            handles += module.hook(bind).setId("flymefreeform.allapps.bind")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val original = chain.proceed()
                    val service = chain.thisObject as? Service
                    val intent = chain.getArg(0) as? Intent
                    if (service != null && intent?.action == ColorOsSidebarTarget.BIND_ACTION) {
                        if (endpoint == null && ColorOsSidebarTarget.supportedUid(service) == Process.myUid()) {
                            endpoint = ColorOsAllAppsEndpoint(service, loader, configuration, ::log)
                        }
                        endpoint?.takeIf { it.service === service }?.binder ?: original
                    } else original
                }
            handles += module.hook(unbind).setId("flymefreeform.allapps.unbind")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val original = chain.proceed()
                    val intent = chain.getArg(0) as? Intent
                    if (intent?.action == ColorOsSidebarTarget.BIND_ACTION) endpoint?.onUnbound(intent.identifier)
                    original
                }
            handles += module.hook(destroy).setId("flymefreeform.allapps.destroy")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    if (endpoint?.service === chain.thisObject) {
                        val previous = endpoint
                        endpoint = null
                        previous?.dispose()
                    }
                    chain.proceed()
                }
            handles += module.hook(adapter).setId("flymefreeform.allapps.adapter")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val original = chain.proceed()
                    endpoint?.onAdapterCreated(chain.thisObject, original)
                    original
                }
            handles += module.hook(changeState).setId("flymefreeform.allapps.native_state")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val original = chain.proceed()
                    endpoint?.onNativeSidebarState((chain.getArg(0) as? Enum<*>)?.name)
                    original
                }
            log(Log.INFO, "ALL_APPS_BRIDGE_INSTALLED", null)
            // 工具目录与面板会话无关：进程就绪即发布一次，设置界面的「添加应用」立刻能列出工具。
            publishToolCatalog(loader)
        } catch (exception: ReflectiveOperationException) {
            handles.forEach { it.unhook() }
            log(Log.WARN, "ALL_APPS_SIGNATURE_UNAVAILABLE", exception)
        } catch (exception: RuntimeException) {
            handles.forEach { it.unhook() }
            log(Log.WARN, "ALL_APPS_HOOK_INSTALL_FAILED", exception)
        } catch (error: LinkageError) {
            handles.forEach { it.unhook() }
            log(Log.WARN, "ALL_APPS_LINKAGE_FAILED", error)
        }
    }

    /**
     * 枚举侧边栏工具并广播给模块 App 落盘（Hook 进程的远端配置只读，App 才能写）。
     *
     * 时机：本 Hook 安装在 `onPackageReady` 阶段，此时 `ActivityThread.currentApplication()`
     * 可能尚未就绪（实测该情况下会静默拿不到上下文），因此按秒重试若干次；
     * 仍失败则留诊断码，面板打开时 [ColorOsAllAppsEndpoint] 还会再发一次。
     */
    private fun publishToolCatalog(loader: ClassLoader, attempt: Int = 0) {
        try {
            val context = currentApplication()
            if (context == null) {
                if (attempt < CONTEXT_RETRY_LIMIT) {
                    Handler(Looper.getMainLooper()).postDelayed(
                        { publishToolCatalog(loader, attempt + 1) },
                        CONTEXT_RETRY_INTERVAL_MS,
                    )
                } else {
                    log(Log.WARN, "TOOL_CATALOG_CONTEXT_UNAVAILABLE", null)
                }
                return
            }
            val records = ColorOsToolCatalog(context, loader, ::log).build()
            if (records.isEmpty()) {
                // 进程刚起时原厂 ToolEntryHelper 可能尚未 init；按原重试节奏稍后再枚举，
                // 避免首次 TOOL_CATALOG_EMPTY 后就永久漏发（面板打开时仍会兜底重发）。
                if (attempt < CONTEXT_RETRY_LIMIT) {
                    Handler(Looper.getMainLooper()).postDelayed(
                        { publishToolCatalog(loader, attempt + 1) },
                        CONTEXT_RETRY_INTERVAL_MS,
                    )
                } else {
                    log(Log.WARN, "TOOL_CATALOG_EMPTY", null)
                }
                return
            }
            context.sendBroadcast(
                Intent(SharedStateProtocol.ACTION)
                    .setPackage(SharedStateProtocol.MODULE_PACKAGE)
                    // App 装完处于 stopped 状态时普通广播不会唤醒它，必须显式包含。
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra(SharedStateProtocol.EXTRA_KIND, SharedStateProtocol.KIND_TOOL_CATALOG)
                    .putExtra(SharedStateProtocol.EXTRA_CATALOG, ToolCatalogCodec.encode(records)),
            )
            log(Log.INFO, "TOOL_CATALOG_PUBLISHED count=${records.size}", null)
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_CATALOG_PUBLISH_FAILED", exception)
        }
    }

    /**
     * @author bomo 资源漂移宽容（:ui 进程同样生效）：侧边栏混淆代码对不存在的资源 ID
     * 调 getText 会抛 Resources$NotFoundException，面板打开触发无障碍遍历时会把
     * system_server 主线程带崩。兜底返回空串。
     */
    private fun installResourcesFallback() {
        try {
            val resources = Class.forName("android.content.res.Resources")
            val getText = resources.getMethod("getText", Int::class.javaPrimitiveType)
            module
                .hook(getText)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.resources.gettext_fallback_ui")
                .intercept { chain ->
                    try {
                        chain.proceed()
                    } catch (exception: android.content.res.Resources.NotFoundException) {
                        ""
                    }
                }
            log(Log.INFO, "RESOURCES_GETTEXT_FALLBACK_INSTALLED", null)
        } catch (exception: Throwable) {
            log(Log.WARN, "RESOURCES_GETTEXT_FALLBACK_UNAVAILABLE", exception)
        }
    }

    /** 侧边栏进程也要接 App 推来的配置（隐藏浮标、停顿时长改完立即生效）。 */
    private fun installConfigPush(attempt: Int = 0) {
        val context = currentApplication()
        if (context == null) {
            if (attempt < CONTEXT_RETRY_LIMIT) {
                Handler(Looper.getMainLooper()).postDelayed(
                    { installConfigPush(attempt + 1) },
                    CONTEXT_RETRY_INTERVAL_MS,
                )
            }
            return
        }
        if (ConfigPushReceiver.install(context, configuration, ::log)) return
        if (attempt < CONTEXT_RETRY_LIMIT) {
            Handler(Looper.getMainLooper()).postDelayed(
                { installConfigPush(attempt + 1) },
                CONTEXT_RETRY_INTERVAL_MS,
            )
        }
    }

    private fun currentApplication(): android.content.Context? =
        runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? android.content.Context
        }.getOrNull()

    private fun log(priority: Int, code: String, throwable: Throwable?) = module.log(priority, "FlymeFreeform", code, throwable)

    private companion object {
        const val CONTEXT_RETRY_LIMIT = 8
        const val CONTEXT_RETRY_INTERVAL_MS = 1_000L
    }
}
