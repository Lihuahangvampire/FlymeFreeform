package io.github.mangi.flymefreeform.platform.coloros

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.IInterface
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.mangi.flymefreeform.window.AllAppsPanelGeometry
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

/**
 * 独立「全部」面板内容。
 *
 * 适配基线：ColorOS 16.14.6、ColorOS 17 / 侧边栏 17.9.2 与 17.13.0。
 * 17.13.0 起 SmartSideBar 大幅 R8 混淆/内联：
 * - `AllAppPanelView` 的构造器与 `showAllPanel` 被内联，改由 `UserPanelView.v0(v21, Z, Z)`
 *   创建并经 `AsyncLayoutInflater` 异步 inflate；
 * - `PanelMainView.changeState` 混淆为 `S(State)`；
 * - `ViewDataHandlerImpl` / `SearchHelper` / `AppLabelData` / `EntryBean` 的 getter 被字段化或混淆；
 * - `AllAppRecyclerAdapter` 的点击回调从 getter/setter 改为公开字段 `b(l31)`。
 *
 * 所有新路径均通过结构/类型定位并保留旧版回退，避免再次因小版本混淆漂移导致整块面板不可用。
 */
internal class ColorOsAllAppsContent(
    private val loader: ClassLoader,
    /**
     * @author bomo system_server 按手势真实方位下发的呼出侧；null 表示未下发。
     * 原厂 `MainPanelMainView.getMIsLeft()` 只在原厂自己的面板流程里被写入，
     * 本模块自建面板从不经过它 → 读到的恒为默认值（左右都贴左），故需外部覆盖。
     */
    private val leftSideOverride: Boolean? = null,
    /**
     * 「最近小窗」区块的数据源（system_server 侧写入远端配置）。
     * 仅在构造与首帧各读一次；无数据时不插入区块，保持原厂面板外观不变。
     */
    private val recentFreeform: () -> List<ComponentName> = { emptyList() },
    /** 「最近小窗」点击的启动回调（侧边栏进程无法自建小窗，交回 system_server）。 */
    private val onLaunchComponent: (ComponentName) -> Unit = {},
    /** 面板里点开的应用回调（计入「最近小窗」）。 */
    private val onRecentCandidate: (ComponentName) -> Unit = {},
    private val log: (Int, String, Throwable?) -> Unit = { _, _, _ -> },
) {
    private val allClass = loader.loadClass(ALL_CLASS)
    private val searchClass = loader.loadClass(SEARCH_CLASS)
    private val mainClass = loader.loadClass(MAIN_CLASS)
    private val userClass = loader.loadClass(USER_CLASS)
    private val cardClass = loader.loadClass("com.coui.appcompat.cardview.COUICardView")
    private val handlerClass = loader.loadClass(HANDLER_CLASS)
    private val handler: Any =
        runCatching { handlerClass.getField("INSTANCE").get(null) }.getOrNull()
            ?: runCatching {
                handlerClass.declaredFields
                    .firstOrNull { Modifier.isStatic(it.modifiers) && it.type == handlerClass }
                    ?.apply { isAccessible = true }
                    ?.get(null)
            }.getOrNull()
            ?: throw IllegalStateException("VIEW_DATA_HANDLER_UNAVAILABLE")

    private val getMainOld: Method? =
        runCatching { handlerClass.getMethod("getMPanelMainView") }.getOrNull()
    private val mainField: Field? =
        if (getMainOld == null) {
            runCatching {
                handlerClass.declaredFields
                    .firstOrNull { Modifier.isStatic(it.modifiers) && it.type == mainClass }
                    ?.apply { isAccessible = true }
            }.getOrNull()
        } else {
            null
        }
    private val getResidentOld: Method? =
        runCatching { handlerClass.getMethod("getMResidentProcessHandler") }.getOrNull()
    private val residentField: Field? =
        if (getResidentOld == null) {
            runCatching {
                // 17.13 同时有 j(ISystemUiHandler) 与 l(IResidentProcessHandler)，必须按类型名精确优先，
                // 否则可能拿到 ISystemUiHandler 导致 ready() 的 binder 存活校验永远失败。
                val candidates =
                    handlerClass.declaredFields.filter {
                        Modifier.isStatic(it.modifiers) &&
                            (IInterface::class.java.isAssignableFrom(it.type) || it.type.name.endsWith("IResidentProcessHandler"))
                    }
                (candidates.firstOrNull { it.type.name.endsWith("IResidentProcessHandler") }
                    ?: candidates.firstOrNull())
                    ?.apply { isAccessible = true }
            }.getOrNull()
        } else {
            null
        }

    private val getState = mainClass.getMethod("getMState")
    private val getUser = mainClass.getMethod("getMPanel")
    private val getLeft = mainClass.getMethod("getMIsLeft")
    private val getRadius = cardClass.getMethod("getRadius")
    private val getWeight = cardClass.getMethod("getWeight")
    private val getColor = userClass.getMethod("getUserPanelBgColor")
    private val getSearch = allClass.getMethod("getSearchHelper")

    private val getRouterOld: Method? =
        runCatching { searchClass.getMethod("getAppDataHandler") }.getOrNull()
    private val loadOld: Method? =
        runCatching { searchClass.getMethod("loadData") }.getOrNull()
    private val stopOld: Method? =
        runCatching { searchClass.getMethod("stopLoadData") }.getOrNull()
    private val getSearchStateOld: Method? =
        runCatching { searchClass.getMethod("getSearchState") }.getOrNull()
    private val getDataOld: Method? =
        runCatching { searchClass.getMethod("getCurrentDataList") }.getOrNull()
    private val searchStateField: Field? =
        if (getSearchStateOld == null) {
            runCatching { searchClass.getField("I").takeIf { it.type == Boolean::class.javaPrimitiveType } }.getOrNull()
        } else {
            null
        }
    private val getDataNew: Method? =
        if (getDataOld == null) runCatching { searchClass.getMethod("h") }.getOrNull() else null

    // ColorOS 17.13：SearchHelper.b 为 Lazy<AllAppDataHandlerImpl>（R8 将 kotlin.Lazy 重命名为
    // defpackage.zl1，不能按 kotlin.Lazy.isAssignableFrom 判断），c 为订阅回调用途的 w 消费者。
    private val searchHandlerLazyField: Field? =
        if (getRouterOld == null) {
            runCatching {
                searchClass.getDeclaredField("b").apply { isAccessible = true }
                    .takeIf { field ->
                        field.type.methods.any { it.name == "getValue" && it.parameterCount == 0 }
                    }
            }.getOrNull()
        } else {
            null
        }
    private val searchConsumerField: Field? =
        if (getRouterOld == null) {
            runCatching { searchClass.getDeclaredField("c").apply { isAccessible = true } }.getOrNull()
        } else {
            null
        }

    private val dataClass = loader.loadClass(DATA_CLASS)
    private val getKeyOld: Method? =
        runCatching { dataClass.getMethod("getKey") }.getOrNull()
    private val keyField: Field? =
        if (getKeyOld == null) {
            runCatching { dataClass.getField("b").takeIf { it.type == String::class.java } }.getOrNull()
        } else {
            null
        }
    private val getEntryOld: Method? =
        runCatching { dataClass.getMethod("getEntryBean") }.getOrNull()
    private val entryField: Field? =
        if (getEntryOld == null) {
            runCatching {
                dataClass.getField("d").takeIf { it.type.name.endsWith("EntryBean") }
            }.getOrNull()
        } else {
            null
        }
    private val getTypeOld: Method? =
        getEntryOld?.let { runCatching { it.returnType.getMethod("getType") }.getOrNull() }
    private val entryTypeField: Field? =
        if (getTypeOld == null) {
            runCatching {
                loader.loadClass(ENTRY_BEAN_CLASS).getField("m")
                    .takeIf { it.type == Int::class.javaPrimitiveType }
            }.getOrNull()
        } else {
            null
        }

    private val adapterClass = loader.loadClass(ADAPTER_CLASS)
    private val getClickOld: Method? =
        runCatching { adapterClass.getMethod("getOnItemClick") }.getOrNull()
    private val setClickOld: Method? =
        getClickOld?.let { runCatching { adapterClass.getMethod("setOnItemClick", it.returnType) }.getOrNull() }
    private val clickField: Field? =
        if (getClickOld == null) findAdapterClickField() else null
    private val clickType: Class<*>? = getClickOld?.returnType ?: clickField?.type
    private val invokeClick: Method? =
        clickType?.let { type ->
            type.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 2 }
        }

    private val nativeUnit = Unit

    // ColorOS 17.13 移除了 cancelSearchEditing 与 showAllPanel；新版取消搜索为 AllAppPanelView.b(AllAppPanelView)。
    private val cancelSearchOld: Method? =
        runCatching { allClass.getMethod("cancelSearchEditing", Boolean::class.javaPrimitiveType) }.getOrNull()
    private val cancelSearchNew: Method? =
        if (cancelSearchOld == null) {
            runCatching {
                allClass.declaredMethods.firstOrNull { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.returnType == java.lang.Void.TYPE &&
                        method.parameterCount == 1 &&
                        method.parameterTypes[0] == allClass &&
                        method.name == "b"
                }
            }.getOrNull()
        } else {
            null
        }
    private val showAllPanelMethod: Method? =
        runCatching { allClass.getMethod("showAllPanel", Boolean::class.javaPrimitiveType) }.getOrNull()
    private val legacyConstructor: java.lang.reflect.Constructor<*>? =
        runCatching { allClass.getConstructor(Context::class.java) }.getOrNull()
    private val useNativeCreator = legacyConstructor == null || showAllPanelMethod == null
    private val allAppCreator: Method? =
        if (useNativeCreator) findNativeAllAppCreator() else null
    private val allAppReadyField: Field? =
        if (useNativeCreator) runCatching { allClass.getField("d") }.getOrNull() else null
    private val userAllAppField: Field? =
        if (useNativeCreator) runCatching { userClass.getField("f0") }.getOrNull() else null
    private val userCallbackField: Field? =
        if (useNativeCreator) runCatching { userClass.getField("z1") }.getOrNull() else null

    private val sizeHelperClass =
        runCatching { loader.loadClass(SIZE_HELPER_CLASS) }.getOrNull()
    private val getPanelGapOld: Method? =
        runCatching { sizeHelperClass?.getMethod("getPanelGap") }.getOrNull()
    private val getPanelGapNew: Method? =
        if (getPanelGapOld == null) {
            runCatching {
                sizeHelperClass?.methods?.firstOrNull { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.name == "b" &&
                        method.parameterCount == 0 &&
                        method.returnType == Int::class.javaPrimitiveType
                }
            }.getOrNull()
        } else {
            null
        }

    // Service 使用平台默认主题；原厂内容依赖 App 的配置/主题包装，不能直接传 Service。
    private val context = themedContext(loader)
    private val colorOs17 = Build.VERSION.SDK_INT >= 37

    /** 「最近小窗」区块：自绘视图插到原厂 `app_list` 之前，不触碰原厂适配器。 */
    private val recentSection = ColorOsRecentSection(context, loader, log)
    private var recentAttached = false
    private var closeAction: (() -> Unit)? = null

    // ColorOS 16 的这些类仍保留旧版混淆接口；ColorOS 17 已改为独立的 BlurUtil/SidebarPlatformBlurHelper，
    // 本版本不再强行调用旧混淆方法，避免“全部”面板因视觉辅助类漂移而整体初始化失败。
    // @author bomo 2026-10 加固：侧边栏更新后混淆类（c0 / b / g0）方法签名会漂移，
    // 这里全部 runCatching 兜底 —— 失败仅意味着玻璃/阴影/模式判断降级，绝不再拖垮面板构造。
    private val resourceClass = if (colorOs17) null else runCatching { loader.loadClass("com.oplus.smartsidebar.utils.c0") }.getOrNull()
    private val resource = runCatching { resourceClass?.getField("a")?.get(null) }.getOrNull()
    private val isLandscape = runCatching { resource?.javaClass?.getMethod("k") }.getOrNull()
    private val isPortrait = runCatching { resource?.javaClass?.getMethod("s") }.getOrNull()
    private val isTabletop = runCatching { resource?.javaClass?.getMethod("n", Boolean::class.javaPrimitiveType) }.getOrNull()
    private val blurClass = if (colorOs17) null else runCatching { loader.loadClass("com.oplus.smartsidebar.utils.b") }.getOrNull()
    private val supportsBlur = runCatching { blurClass?.getMethod("k") }.getOrNull()
    private val makeBlur = runCatching { blurClass?.getMethod("q", View::class.java, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType) }.getOrNull()
    private val updateBlur = runCatching {
        blurClass?.getMethod("s", View::class.java, makeBlur!!.returnType, Float::class.javaPrimitiveType)
    }.getOrNull()
    private val shadowClass = if (colorOs17) null else runCatching { loader.loadClass("com.oplus.smartsidebar.utils.g0") }.getOrNull()
    private val setupShadow = runCatching { shadowClass?.getMethod("d", View::class.java) }.getOrNull()
    private val updateShadow = runCatching { shadowClass?.getMethod("e", View::class.java, Float::class.javaPrimitiveType) }.getOrNull()

    // ColorOS 17 原生「全部」面板的玻璃不是窗口模糊，而是 SmartSideBar 自带的
    // SidebarPlatformBlurHelper：解析视图所在窗口的 SurfaceControl，创建 posteffect 背景模糊
    // Drawable 作为视图背景，并叠加 luminosity/dodge 两层 AGSL 混合色与材质光照。
    // 我们与原生同进程同类加载器，直接反射复用即可得到 1:1 观感；任何一步失败都回退窗口模糊。
    private val glassHelperClass =
        if (colorOs17) {
            runCatching { loader.loadClass(GLASS_HELPER_CLASS) }.getOrNull()
        } else {
            null
        }
    private val glassApply: Method? = runCatching {
        glassHelperClass?.getMethod(
            "r",
            View::class.java,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
    }.getOrNull() ?: runCatching {
        glassHelperClass?.getMethod(
            "r",
            View::class.java,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
    }.getOrNull()
    // 17.13 起原 r 被合并为静态 `e(helper, view, z, i, mask)`：mask=4 表示 withMaterial=true。
    private val glassApplyNew: Method? = runCatching {
        glassHelperClass?.declaredMethods?.firstOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount == 5 &&
                method.parameterTypes[0] == glassHelperClass &&
                method.parameterTypes[1] == View::class.java &&
                method.parameterTypes[2] == Boolean::class.javaPrimitiveType &&
                method.parameterTypes[3] == Int::class.javaPrimitiveType &&
                method.parameterTypes[4] == Int::class.javaPrimitiveType
        }
    }.getOrNull()
    private val glassRelease: Method? =
        runCatching { glassHelperClass?.getMethod("H") }.getOrNull()
            ?: runCatching { glassHelperClass?.getMethod("i") }.getOrNull()
    private val glassAlpha: Method? =
        runCatching { glassHelperClass?.getMethod("S", Float::class.javaPrimitiveType) }.getOrNull()
            ?: runCatching { glassHelperClass?.getMethod("p", Float::class.javaPrimitiveType) }.getOrNull()
    private var glassHelper: Any? = null
    private var glassTried = false

    /** 平台背景模糊是否已附着成功；成功时调用方应关闭窗口级模糊避免双重模糊。 */
    var platformGlass = false
        private set

    val view = constructAllPanel()
    private val search = getSearch.call(view)!!
    val router: Any? =
        (getRouterOld?.let { runCatching { it.call(search) }.getOrNull() }) ?: runCatching { searchHandlerInstance() }.getOrNull()
    private var closed = false
    private var loading = false
    private var blur: Any? = null
    private var blurView: View? = null
    private var blurPrepared = false
    private var card: FrameLayout? = null

    init {
        // @author bomo 2026-10 加固：侧边栏更新后类名/签名可能漂移，严格的 require 会让
        // 「全部」面板整体不可用。改为宽容校验 + 诊断日志：核心类仍要求是 ViewGroup/FrameLayout
        // （连这个都变则放弃），其余只记录真实名称，后续反射失败会各自兜底降级。
        if (!ViewGroup::class.java.isAssignableFrom(allClass) || !FrameLayout::class.java.isAssignableFrom(cardClass)) {
            log(Log.WARN, "ALL_APPS_SIGNATURE_REJECTED all=${allClass.name} card=${cardClass.name}", null)
            throw IllegalStateException("ALL_APPS_SIGNATURE_REJECTED")
        }
        log(
            Log.INFO,
            "ALL_APPS_SHAPE all=${allClass.name} card=${cardClass.name} " +
                "router=${router?.javaClass?.name ?: "null"} nativeCreator=$useNativeCreator",
            null,
        )
        if (useNativeCreator) {
            log(Log.INFO, "ALL_APPS_NATIVE_CREATOR view=${view.javaClass.name} childCount=${view.childCount}", null)
        } else {
            showAllPanelMethod?.call(view, leftSide())
        }
        tryAttachRecents()
    }

    private fun mainView(): Any? {
        getMainOld?.let { method ->
            runCatching { method.call(handler) }.getOrNull()?.let { return it }
        }
        val field = mainField ?: return null
        return runCatching {
            field.get(if (Modifier.isStatic(field.modifiers)) null else handler)
        }.getOrNull()
    }

    private fun resident(): Any? {
        getResidentOld?.let { method ->
            runCatching { method.call(handler) }.getOrNull()?.let { return it }
        }
        val field = residentField ?: return null
        return runCatching {
            field.get(if (Modifier.isStatic(field.modifiers)) null else handler)
        }.getOrNull()
    }

    private fun searchHandlerInstance(): Any? {
        getRouterOld?.let { method ->
            runCatching { method.call(search) }.getOrNull()?.let { return it }
        }
        val lazyField = searchHandlerLazyField ?: return null
        val lazy = runCatching { lazyField.get(search) }.getOrNull() ?: return null
        return runCatching { lazy.javaClass.getMethod("getValue").invoke(lazy) }.getOrNull()
    }

    private fun dataObserver(handler: Any): Any? {
        handler.javaClass.fields.forEach { field ->
            val value = runCatching {
                field.isAccessible = true
                field.get(handler)
            }.getOrNull() ?: return@forEach
            if (value !== handler &&
                runCatching { value.javaClass.methods.any { it.name == "dispose" && it.parameterCount == 0 } }.getOrDefault(false)
            ) {
                return value
            }
        }
        return null
    }

    private fun observerActive(observer: Any): Boolean =
        runCatching { observer.javaClass.getMethod("isDisposed").invoke(observer) as? Boolean }
            .getOrNull()
            ?.let { !it }
            ?: true

    private fun subscribeNewIfNeeded() {
        val handler = searchHandlerInstance() ?: return
        dataObserver(handler)?.takeIf { observerActive(it) }?.let { return }
        val consumer = searchConsumerField?.let { runCatching { it.get(search) }.getOrNull() } ?: return
        val subscribe = handler.javaClass.methods.firstOrNull { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == java.lang.Void.TYPE &&
                method.parameterCount == 1 &&
                method.parameterTypes[0].isInstance(consumer)
        } ?: return
        try {
            subscribe.call(handler, consumer)
        } catch (exception: Exception) {
            log(Log.WARN, "ALL_APPS_DATA_SUBSCRIBE_FAILED", exception)
        }
    }

    private fun unsubscribeNew() {
        val handler = searchHandlerInstance() ?: return
        val observer = dataObserver(handler) ?: return
        try {
            observer.javaClass.getMethod("dispose").invoke(observer)
            log(Log.INFO, "ALL_APPS_DATA_UNSUBSCRIBED", null)
        } catch (exception: Exception) {
            log(Log.WARN, "ALL_APPS_DATA_UNSUBSCRIBE_FAILED", exception)
        }
    }

    private fun currentData(): List<*>? {
        getDataOld?.let { method ->
            return runCatching { method.call(search) as? List<*> }.getOrNull()
        }
        return getDataNew?.let { method ->
            runCatching { method.call(search) as? List<*> }.getOrNull()
        }
    }

    private fun currentSearchActive(): Boolean {
        getSearchStateOld?.let { method ->
            return runCatching { method.call(search) == true }.getOrDefault(false)
        }
        val field = searchStateField ?: return false
        return runCatching { field.getBoolean(search) }.getOrDefault(false)
    }

    private fun itemKey(data: Any): String? {
        getKeyOld?.let { method ->
            runCatching { method.call(data) as? String }.getOrNull()?.let { return it }
        }
        val field = keyField ?: return null
        return runCatching { field.get(data) as? String }.getOrNull()
    }

    private fun itemEntry(data: Any): Any? {
        getEntryOld?.let { method ->
            runCatching { method.call(data) }.getOrNull()?.let { return it }
        }
        val field = entryField ?: return null
        return runCatching { field.get(data) }.getOrNull()
    }

    private fun entryIsTool(entry: Any): Boolean {
        getTypeOld?.let { method ->
            return runCatching { (method.call(entry) as? Number)?.toInt() == 0 }.getOrDefault(false)
        }
        val field = entryTypeField ?: return false
        return runCatching { (field.get(entry) as? Number)?.toInt() == 0 }.getOrDefault(false)
    }

    private fun beanString(bean: Any, oldMethod: String, newField: String): String? {
        runCatching { bean.javaClass.getMethod(oldMethod).invoke(bean) as? String }.getOrNull()?.let { return it }
        return runCatching { bean.javaClass.getField(newField).get(bean) as? String }.getOrNull()
    }

    private fun findAdapterClickField(): Field? {
        val candidates =
            adapterClass.fields.filter { field ->
                Modifier.isPublic(field.modifiers) &&
                    !Modifier.isStatic(field.modifiers) &&
                    field.type.isInterface &&
                    !field.type.name.startsWith("java.") &&
                    !field.type.name.startsWith("kotlin.") &&
                    field.type.methods.any { it.name == "invoke" && it.parameterCount == 2 }
            }
        // 17.13：b = onItemClick、c = onItemLongClick、d/e = v21 展开/收起。
        return candidates.firstOrNull { it.name == "b" } ?: candidates.firstOrNull()
    }

    private fun findNativeAllAppCreator(): Method? {
        val candidates =
            userClass.declaredMethods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    !method.isSynthetic &&
                    method.returnType == java.lang.Void.TYPE &&
                    method.parameterCount == 3 &&
                    method.parameterTypes[0].isInterface &&
                    method.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes[2] == Boolean::class.javaPrimitiveType
            }
        return candidates.firstOrNull { it.name == "v0" } ?: candidates.firstOrNull()
    }

    /**
     * ColorOS 17.13+：`AllAppPanelView` 构造器被内联，只能借原生 `UserPanelView.v0(v21, Z, Z)`
     * 创建。创建后立刻调用原生 `H()` 取消它排队的 200ms 原生入场动画，并把 `f0` 拆离/复位，
     * 使原厂状态机不受本次自建内容影响；异步 inflate 继续在自建 view 上完成。
     */
    private fun constructAllPanel(): ViewGroup {
        if (!useNativeCreator) return construct(allClass) as ViewGroup
        val main = mainView() ?: throw IllegalStateException("ALL_APPS_MAIN_VIEW_UNAVAILABLE")
        val user = (runCatching { getUser.call(main) }.getOrNull() as? ViewGroup)
            ?: throw IllegalStateException("ALL_APPS_USER_PANEL_UNAVAILABLE")
        val creator = allAppCreator
            ?: throw IllegalStateException("ALL_APPS_NATIVE_CREATOR_UNAVAILABLE user=${userClass.name}")
        val callbackType = creator.parameterTypes[0]
        val callback = Proxy.newProxyInstance(
            callbackType.classLoader ?: javaClass.classLoader,
            arrayOf(callbackType),
        ) { proxy, method, args ->
            when (method.name) {
                "invoke" -> Unit
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "AllAppPanelCreatorCallback"
                else -> null
            }
        }
        try {
            creator.call(user, callback, false, false)
        } catch (exception: Exception) {
            throw IllegalStateException("ALL_APPS_NATIVE_CREATE_FAILED ${exception.message}", exception)
        }
        // 取消 v0 末尾 postDelayed(wi3, 200) 触发的原生入场动画/F0 状态迁移。
        runCatching { userClass.getMethod("H").invoke(user) }
            .onFailure { log(Log.WARN, "ALL_APPS_NATIVE_RESET_FAILED", it) }
        val created =
            (runCatching { userClass.getMethod("getMAllAppPanel").invoke(user) }.getOrNull()
                ?: runCatching { userAllAppField?.get(user) }.getOrNull()) as? ViewGroup
                ?: throw IllegalStateException("ALL_APPS_NATIVE_CREATE_EMPTY")
        // 拆离并复位，避免原厂之后复用/展开这个已被本窗口接管的 view。
        runCatching {
            if (created.parent === user) user.removeView(created)
        }.onFailure { log(Log.WARN, "ALL_APPS_NATIVE_DETACH_FAILED", it) }
        runCatching { userAllAppField?.set(user, null) }
        runCatching { userCallbackField?.set(user, null) }
        runCatching { userClass.getMethod("H").invoke(user) }
        created.alpha = 1f
        return created
    }

    /**
     * 插入「最近小窗」区块。构造期布局可能尚未完成（`app_list` 未就绪），
     * 因此首帧再试一次；已插入或确无数据后不再重试。
     */
    private fun tryAttachRecents() {
        if (recentAttached) return
        val recents = runCatching { recentFreeform() }.getOrDefault(emptyList())
        if (recents.isEmpty()) {
            // 配置里没有最近记录：侧边栏进程可能是首个读取方，需要能看到 App 侧的写入。
            log(Log.INFO, "RECENT_SECTION_EMPTY", null)
            return
        }
        recentAttached =
            try {
                recentSection.attach(view, recents, onLaunchComponent) { closeAction?.invoke() }
            } catch (exception: Exception) {
                log(Log.WARN, "RECENT_SECTION_UNAVAILABLE", exception)
                false
            }
        if (!recentAttached) {
            log(Log.WARN, "RECENT_SECTION_NOT_ATTACHED count=${recents.size}", null)
        }
    }

    fun ready(): Boolean {
        val initialized =
            if (useNativeCreator) {
                allAppReadyField?.let { runCatching { it.getBoolean(view) }.getOrDefault(false) } ?: true
            } else {
                true
            }
        return view.childCount > 0 && initialized && mainView() != null &&
            (resident() as? IInterface)?.asBinder()?.isBinderAlive == true
    }

    fun sidebarHidden(): Boolean = (mainView()?.let { getState.call(it) } as? Enum<*>)?.name == "FLOAT_BAR_SHOWING"

    /**
     * 面板呼出方位：优先用模块下发的真实方位；未下发时回退原厂标志位
     * （保持 ColorOS 16 等旧路径行为不变）。
     */
    fun leftSide(): Boolean =
        leftSideOverride ?: mainView()?.let { getLeft.call(it) as Boolean } ?: false

    fun startLoading() {
        if (closed || loading) return
        loading = true
        if (getRouterOld != null) {
            loadOld?.call(search)
        } else {
            // 17.13：UserPanelView.v0 创建 SearchHelper 时已自动订阅 AllAppDataHandlerImpl；
            // 仅当订阅缺失（旧订阅被释放等）时补订阅，避免重复观察导致回调重复。
            subscribeNewIfNeeded()
        }
    }

    fun refresh() {
        if (closed || !loading) return
        if (getRouterOld != null) {
            stopOld?.call(search)
            loadOld?.call(search)
        } else {
            unsubscribeNew()
            subscribeNewIfNeeded()
        }
    }

    fun bindClose(action: () -> Unit) {
        if (closed) return
        // @author bomo：给「最近小窗」区块复用同一个关闭动作，点击区块条目后与原厂条目同样收起面板。
        closeAction = action
        // @author bomo：ColorOS 17 的标题栏里「关闭」按钮 id 由 close 改成了 cancel。
        // 实测 view 树：title_layout > COUIToolbar(all_app_toolbar) > COUIActionMenuView
        // > COUIActionMenuItemView id=cancel。旧实现按 id/close 查找必然落空，
        // 按钮点击由原厂 listener 接管（驱动它自己的侧栏状态机），与模块的独立窗口无关，
        // 因此表现为"点了没反应"。这里改为按 id 名 cancel 优先、close 回退查找。
        val target =
            findByIdName(view, CANCEL_ID_NAME)
                ?: findByIdName(view, LEGACY_CLOSE_ID_NAME)
                ?: runCatching { view.findViewById<View>(resourceId(LEGACY_CLOSE_ID_NAME, "id")) }.getOrNull()
        Log.w(
            TAG,
            "ALL_APPS_CLOSE_BIND picked=${target?.javaClass?.name} clickable=${target?.isClickable} " +
                "enabled=${target?.isEnabled}",
        )
        if (target == null) dumpViewTree(view, 0)
        target?.setOnClickListener { action() }
    }

    /** @author bomo 兜底诊断：按层级打印 view 树与 id 名，定位控件真实位置。 */
    private fun dumpViewTree(node: View, depth: Int) {
        if (depth > 12) return
        val idLabel =
            if (node.id != View.NO_ID) {
                runCatching { context.resources.getResourceEntryName(node.id) }
                    .getOrDefault("0x${node.id.toString(16)}")
            } else {
                "-"
            }
        Log.w(TAG, "TREE ${"  ".repeat(depth)}${node.javaClass.simpleName} id=$idLabel")
        if (node is ViewGroup) {
            for (index in 0 until node.childCount) dumpViewTree(node.getChildAt(index), depth + 1)
        }
    }

    /** @author bomo 按资源 id 名递归匹配，避免依赖特定资源包 id 常量。 */
    private fun findByIdName(node: View, name: String): View? {
        if (node.id != View.NO_ID) {
            val entry = runCatching { context.resources.getResourceEntryName(node.id) }.getOrNull()
            if (entry == name) return node
        }
        if (node is ViewGroup) {
            for (index in 0 until node.childCount) {
                findByIdName(node.getChildAt(index), name)?.let { return it }
            }
        }
        return null
    }

    fun bindAdapter(adapter: Any, onClick: (Boolean, () -> Unit) -> Unit) {
        if (closed) return
        val field = clickField
        val getClick = getClickOld
        val original =
            if (getClick != null) {
                runCatching { getClick.call(adapter) }.getOrNull()
            } else {
                field?.let { runCatching { it.get(adapter) }.getOrNull() }
            }
        val clickClass = clickType
        val invoke = invokeClick
        if (original == null || clickClass == null || invoke == null) {
            log(Log.WARN, "ALL_APPS_ADAPTER_CLICK_UNAVAILABLE adapter=${adapter.javaClass.name}", null)
            return
        }
        val callback = Proxy.newProxyInstance(clickClass.classLoader ?: javaClass.classLoader, arrayOf(clickClass)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    if (!closed) {
                        val index = args?.getOrNull(0) as? Int
                        val clickTypeValue = args?.getOrNull(1) as? Int
                        val list = currentData()
                        val data = index?.let { list?.getOrNull(it) }
                        if (data != null && clickTypeValue != null && dataClass.isInstance(data)) {
                            val key = itemKey(data)
                            val entry = itemEntry(data)
                            val tool = entry != null && entryIsTool(entry)
                            if (!tool && entry != null) {
                                // 应用条目：计入「最近小窗」（工具不是应用，不记）。
                                runCatching {
                                    val pkg = beanString(entry, "getPkg", "p")
                                    val activity = beanString(entry, "getActivity", "q")
                                    if (!pkg.isNullOrEmpty() && !activity.isNullOrEmpty()) {
                                        onRecentCandidate(ComponentName(pkg, activity))
                                    }
                                }
                            }
                            onClick(tool) {
                                // 动画期间目录可能刷新，执行前按原条目标识重新定位，不能复用旧索引。
                                val current = currentData()
                                val targetIndex =
                                    current?.indexOfFirst { item ->
                                        item != null && dataClass.isInstance(item) && itemKey(item) == key
                                    } ?: -1
                                if (!closed && targetIndex >= 0) invoke.call(original, targetIndex, clickTypeValue)
                            }
                        }
                    }
                    nativeUnit
                }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "AllAppsClickCallback"
                else -> null
            }
        }
        try {
            if (getClickOld != null) {
                setClickOld?.call(adapter, callback)
            } else {
                field?.set(adapter, callback)
            }
        } catch (exception: Exception) {
            log(Log.WARN, "ALL_APPS_ADAPTER_BIND_FAILED adapter=${adapter.javaClass.name}", exception)
        }
    }

    fun leaveSearch(): Boolean {
        if (!currentSearchActive()) return false
        return try {
            if (cancelSearchOld != null) {
                cancelSearchOld.call(view, true)
                true
            } else if (cancelSearchNew != null) {
                cancelSearchNew.invoke(null, view)
                true
            } else {
                false
            }
        } catch (exception: Exception) {
            log(Log.WARN, "ALL_APPS_LEAVE_SEARCH_FAILED", exception)
            false
        }
    }

    fun createCard(): FrameLayout {
        val original = mainView()?.let { getUser.call(it) }
            ?: throw IllegalStateException("SIDEBAR_STYLE_NOT_READY")
        val surface = construct(cardClass) as FrameLayout
        cardClass.getMethod("setRadius", Float::class.javaPrimitiveType).call(surface, getRadius.call(original))
        cardClass.getMethod("setWeight", Float::class.javaPrimitiveType).call(surface, getWeight.call(original))
        cardClass.getMethod("setPreventCornerOverlap", Boolean::class.javaPrimitiveType).call(surface, false)
        cardClass.getMethod("setUseCompatPadding", Boolean::class.javaPrimitiveType).call(surface, false)
        // ColorOS 17 用平台窗口模糊还原玻璃质感：底色不能保留不透明原厂色（会把窗口模糊完全挡住）。
        // 原生「全部」面板的表面色是厂商资源 coui_popup_list_blend_blur_light（#BFEEEEEE，
        // 浅灰 + alpha 191），比纯白更透且带磨砂感；优先从 SmartSideBar 资源实时解析
        // （可随夜间模式取对应变体），解析失败回退到设备上抠出的同值硬编码。
        val panelColor = getColor.call(original) as Int
        val surfaceColor =
            if (colorOs17) {
                val base = glassSurfaceColor(panelColor)
                val alpha =
                    runCatching {
                        Settings.Global.getInt(
                            context.contentResolver,
                            SURFACE_ALPHA_KEY,
                            base ushr 24,
                        )
                    }.getOrDefault(base ushr 24)
                (base and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
            } else {
                panelColor
            }
        cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).call(surface, surfaceColor)
        surface.clipToOutline = true
        surface.isForceDarkAllowed = false
        if (!colorOs17) {
            setupShadow?.call(null, surface)
            updateShadow?.call(null, surface, 1f)
        } else {
            // ColorOS 17 的旧 g0 阴影辅助类已不再是工具类；使用 CardView 自带 elevation 作为安全降级。
            surface.elevation = 1f
        }
        surface.addView(view, FrameLayout.LayoutParams(-1, -1))
        card = surface
        return surface
    }

    /** 新增背景 View 后必须先完成一次布局，再让厂商模糊管理器读取其窗口坐标。 */
    fun attachBlur(): Boolean {
        // @author bomo：首帧时布局已完成，构造期未插上的「最近小窗」区块在这里补插一次。
        tryAttachRecents()
        if (colorOs17) {
            attachPlatformGlass()
            return true
        }
        val surface = card ?: return false
        if (blur != null) return true
        if (!blurPrepared) {
            blurPrepared = true
            if (supportsBlur?.call(null) != true) return true
            blurView = View(context).also { surface.addView(it, 0, FrameLayout.LayoutParams(-1, -1)) }
            return false
        }
        val background = blurView ?: return true
        if (!background.isLaidOut || background.isLayoutRequested ||
            background.width != surface.width || background.height != surface.height
        ) return false
        val manager = makeBlur?.call(null, background, false, false)
        if (manager == null) {
            surface.removeView(background)
            blurView = null
            return true
        }
        background.background?.setBounds(0, 0, background.width, background.height)
        cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).call(surface, 0)
        blur = manager
        blurView = background
        updateBlur(1f)
        return true
    }

    /**
     * 尝试用原生 SidebarPlatformBlurHelper 给卡片附着 posteffect 背景模糊。
     * 只尝试一次：类/方法缺失、系统不支持或抛错都保持窗口模糊回退方案。
     * 可用 `adb shell settings put global flymefreeform_platform_blur 0` 强制走回退方案。
     */
    private fun attachPlatformGlass() {
        if (platformGlass || glassTried) return
        glassTried = true
        val type = glassHelperClass ?: return
        val surface = card ?: return
        val enabled =
            runCatching {
                Settings.Global.getInt(context.contentResolver, PLATFORM_GLASS_KEY, 1)
            }.getOrDefault(1)
        if (enabled == 0) return
        runCatching {
            val helper = type.getConstructor().newInstance()
            // 17.9.x: r(view, true, true[, 0])；17.13: 静态 e(helper, view, true, 0, mask=4)。
            val applied: Any? = when {
                glassApply != null -> {
                    if (glassApply.parameterCount >= 4) {
                        glassApply.invoke(helper, surface, true, true, 0)
                    } else {
                        glassApply.invoke(helper, surface, true, true)
                    }
                }
                glassApplyNew != null -> glassApplyNew.invoke(null, helper, surface, true, 0, 4)
                else -> null
            }
            if (applied == true) {
                glassHelper = helper
                platformGlass = true
                log(Log.INFO, "PLATFORM_GLASS_ATTACHED", null)
                // 模糊 Drawable 即视图背景，卡片底色必须透明，否则挡住玻璃。
                cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).call(surface, 0)
                surface.elevation = 0f
            }
        }.onFailure { log(Log.WARN, "PLATFORM_GLASS_ATTACH_FAILED", it) }
    }

    fun updateBlur(alpha: Float) {
        if (colorOs17) {
            glassHelper?.let { helper ->
                runCatching { glassAlpha?.invoke(helper, alpha.coerceIn(0f, 1f)) }
            } ?: run { card?.elevation = alpha }
            return
        }
        blurView?.let { updateBlur?.call(null, it, blur, alpha) }
        card?.let { updateShadow?.call(null, it, alpha) }
    }

    private fun panelGap(): Int {
        getPanelGapOld?.let { method ->
            runCatching { method.invoke(null) as? Int }.getOrNull()?.let { return it }
        }
        getPanelGapNew?.let { method ->
            runCatching { method.invoke(null) as? Int }.getOrNull()?.let { return it }
        }
        return 0
    }

    fun dimensions() = AllAppsPanelGeometry.Dimensions(
        dimension("all_app_panel_max_width"), dimension("all_app_panel_max_height"),
        dimension("all_app_panel_height_small_portrait"), dimension("all_app_panel_margin_min"),
        dimension("all_app_panel_margin_max"), panelGap(),
    )

    fun mode(): AllAppsPanelGeometry.Mode {
        if (colorOs17) {
            return when (context.resources.configuration.orientation) {
                android.content.res.Configuration.ORIENTATION_LANDSCAPE -> AllAppsPanelGeometry.Mode.Landscape
                android.content.res.Configuration.ORIENTATION_PORTRAIT ->
                    if (isLargePortrait()) {
                        AllAppsPanelGeometry.Mode.LargePortrait
                    } else {
                        AllAppsPanelGeometry.Mode.Portrait
                    }
                else -> AllAppsPanelGeometry.Mode.LargePortrait
            }
        }
        return when {
            isTabletop?.call(resource, false) == true -> AllAppsPanelGeometry.Mode.Tabletop
            isLandscape?.call(resource) == true -> AllAppsPanelGeometry.Mode.Landscape
            isPortrait?.call(resource) == true -> AllAppsPanelGeometry.Mode.Portrait
            else -> AllAppsPanelGeometry.Mode.LargePortrait
        }
    }

    /**
     * ColorOS 17 起厂商的资源辅助类已被混淆替换，无法再询问“是否大屏竖屏”。
     * 原厂按屏幕尺寸区分：`all_app_panel_height_small_portrait`（578dp，居中短面板）用于手机，
     * 大屏才铺满 `all_app_panel_max_height`（640dp）。因此按标准的大屏阈值判断，
     * 普通手机走 Portrait，避免面板被误判成大屏而明显偏大。
     */
    private fun isLargePortrait(): Boolean =
        context.resources.configuration.smallestScreenWidthDp >= LARGE_SCREEN_WIDTH_DP

    /**
     * 解析 ColorOS 17 原生「全部」面板的玻璃表面色。
     * 优先取 SmartSideBar 资源 `coui_popup_list_blend_blur_light`（随系统夜间模式取对应变体）；
     * 资源缺失时回退到从设备 SmartSideBar.apk 资源表抠出的实测值 #BFEEEEEE。
     * 再兜底保留原厂色相，仅沿用传入色。
     */
    private fun glassSurfaceColor(fallback: Int): Int {
        val id = runCatching { resourceId(GLASS_SURFACE_COLOR_RES, "color") }.getOrDefault(0)
        if (id != 0) {
            runCatching { return context.resources.getColor(id, context.theme) }
        }
        return if (id != 0) fallback else GLASS_SURFACE_COLOR
    }

    fun close() {
        if (closed) return
        closed = true
        try {
            // ColorOS 17 已移除旧的搜索动画访问器；关闭时只需停止数据加载即可。
        } finally {
            try {
                if (getRouterOld != null) {
                    if (loading) stopOld?.call(search)
                } else {
                    unsubscribeNew()
                }
            } finally {
                try {
                    glassHelper?.let { helper -> runCatching { glassRelease?.invoke(helper) } }
                    glassHelper = null
                } finally {
                    loading = false
                    blurView?.background = null
                    blurView = null
                    blur = null
                    card = null
                }
            }
        }
    }

    private fun dimension(name: String): Int =
        runCatching { context.resources.getDimensionPixelSize(resourceId(name, "dimen")) }.getOrDefault(0)

    @Suppress("DiscouragedApi")
    private fun resourceId(name: String, type: String): Int =
        // @author bomo 2026-10 加固：侧边栏更新后资源名可能漂移（getIdentifier 返回 0）。
        // 不再 require 非 0 —— 缺失时返回 0，由调用方走「区块缺失/默认尺寸」降级路径。
        context.resources.getIdentifier(name, type, ColorOsSidebarTarget.PACKAGE_NAME)

    private fun Method.call(receiver: Any?, vararg args: Any?): Any? = try {
        invoke(receiver, *args)
    } catch (exception: InvocationTargetException) {
        val cause = exception.cause
        if (cause is Error) throw cause
        throw exception
    }

    private fun construct(type: Class<*>): Any = try {
        type.getConstructor(Context::class.java).newInstance(context)
    } catch (exception: InvocationTargetException) {
        val cause = exception.cause
        if (cause is Error) throw cause
        throw exception
    }

    @Suppress("DiscouragedApi")
    private fun themedContext(loader: ClassLoader): Context {
        val native = (mainView() as? View)?.context
            ?: loader.loadClass("com.coloros.common.App").getField("sContext").get(null) as? Context
            ?: throw IllegalStateException("ALL_APPS_THEME_CONTEXT_UNAVAILABLE")
        // @author bomo 2026-10 加固：主题属性随侧边栏版本可能漂移，改为宽容校验（记录日志，
        // 不再 check 抛异常拖垮面板）。原厂面板外观属性缺失时回退默认主题即可。
        for (name in listOf("couiColorPrimaryTextOnPopup", "couiColorPrimaryNeutral", "couiColorSurfaceWithCard")) {
            val id = native.resources.getIdentifier(name, "attr", ColorOsSidebarTarget.PACKAGE_NAME)
            val value = TypedValue()
            val ok =
                id != 0 &&
                    native.theme.resolveAttribute(id, value, true) &&
                    value.type != TypedValue.TYPE_ATTRIBUTE &&
                    value.type != TypedValue.TYPE_NULL
            if (!ok) log(Log.WARN, "ALL_APPS_THEME_ATTR_MISSING $name", null)
        }
        return native
    }

    companion object {
        /** @author bomo logcat 标签；「全部」面板运行在 `com.coloros.smartsidebar:ui` 进程。 */
        const val TAG = "FlymeFreeformAllApps"

        /** @author bomo ColorOS 17 标题栏「关闭」按钮的资源 id 名（实测 view 树）。 */
        const val CANCEL_ID_NAME = "cancel"

        /** @author bomo ColorOS 16 及更早版本的「关闭」按钮 id 名，作为回退。 */
        const val LEGACY_CLOSE_ID_NAME = "close"

        const val ALL_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.allpanel.AllAppPanelView"
        const val ADAPTER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.allpanel.AllAppRecyclerAdapter"
        const val ROUTER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.viewdatahandlers.AllAppDataHandlerImpl"
        const val DATA_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.AppLabelData"
        const val SEARCH_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.utils.SearchHelper"
        const val HANDLER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.viewdatahandlers.ViewDataHandlerImpl"
        const val MAIN_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.PanelMainView"
        const val USER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.mainpanel.UserPanelView"
        const val ENTRY_BEAN_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.models.beans.EntryBean"
        const val SIZE_HELPER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.utils.MainPanelSizeHelper"

        /** ColorOS 17 原生玻璃：posteffect 背景模糊附着辅助类。 */
        const val GLASS_HELPER_CLASS = "com.oplus.smartsidebar.utils.SidebarPlatformBlurHelper"

        /** 覆盖键：`adb shell settings put global flymefreeform_platform_blur 0` 关闭平台模糊。 */
        const val PLATFORM_GLASS_KEY = "flymefreeform_platform_blur"

        /** 原生「全部」面板的玻璃表面色资源名（SmartSideBar 资源表内）。 */
        const val GLASS_SURFACE_COLOR_RES = "coui_popup_list_blend_blur_light"

        /** 资源解析失败时的回退值：设备 SmartSideBar.apk 资源表实测 #BFEEEEEE。 */
        const val GLASS_SURFACE_COLOR = 0xBFEEEEEE.toInt()

        /** Android 标准大屏阈值；低于该值按手机竖屏处理。 */
        const val LARGE_SCREEN_WIDTH_DP = 600

        /** 玻璃面板底色不透明度默认值；越低越透出背后的窗口模糊。 */
        const val GLASS_SURFACE_ALPHA = 0xCC

        /** 覆盖键：`adb shell settings put global flymefreeform_surface_alpha 230` */
        const val SURFACE_ALPHA_KEY = "flymefreeform_surface_alpha"
    }
}