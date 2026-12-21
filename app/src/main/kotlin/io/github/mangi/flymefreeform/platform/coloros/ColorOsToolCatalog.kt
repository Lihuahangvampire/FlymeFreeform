package io.github.mangi.flymefreeform.platform.coloros

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.mangi.flymefreeform.config.ToolCatalogCodec
import java.io.ByteArrayOutputStream
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier

/**
 * 侧边栏工具的枚举与执行（只在侧边栏进程内使用）。
 *
 * 实测结论（ColorOS 17 / 侧边栏 17.9.2、17.13.0）：工具不是独立 App，而是
 * `com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.models.tools.AbsTool` 的子类
 * （如 `BreenoScreenIdentifyTool` = 小布识屏、`GlobalTranslationTool` = 屏幕翻译），
 * 由 `ToolEntryHelper` 统一持有，执行入口是各自的 `handle()`（17.13 混淆为 `k()`）。
 * 因此：
 * - 枚举必须在侧边栏进程做，导出的别名/名称/图标经框架远端配置给 App 与 system_server；
 * - 执行也必须回到侧边栏进程（扇形侧通过 [SidebarProtocol.RUN_TOOL] 转交）。
 *
 * 17.13.0 R8 漂移映射（旧 → 新）：
 * - ToolEntryHelper: getActiveInstance → 静态字段 `b`；mTools → `a`；getToolByAlias → `a(String)`。
 * - EntryBeanHelper: getActiveInstance → 静态字段 `c`；getShownTools/getAllAppListForTool → 静态 `d()`/`e()`。
 * - AbsTool: getAlias → `b()`；getLabel/getChineseName → 字段 `d`；getIconRes → `e()`；
 *   isToolAvailable → `m()`；getValidPkg → `j()`；handle → `k()`。
 * - EntryBean: getAlias → 字段 `a`；getPkg → `p`；getActivity → `q`；getType → `m`；getClickType → `o`。
 * - ViewDataHandlerImpl: INSTANCE → 静态字段 `a`；getMPanelMainView → 静态字段 `b`；
 *   getMResidentProcessHandler → 静态字段 `l`；toShowUserPanel → 静态 `j(SingleStateType)`。
 * - UserPanelView: changePanelWidth(Z,I,Z,Z) → `I(I,Z,Z,Z)`；userPanelRecentFiles → `J0(Z)`；
 *   MainPanelSizeHelper.getUserPanelWidth(Z,Z) → `i(I,Z,Z)`（首参为 Kotlin 默认参数掩码，传 0）。
 * - PageRoutUtils: setENTRY_CLICK_X/Y → 静态 float `a`/`b`；工具点击改为
 *   `ToolEntryHelper.b.a(alias).k()`（原厂 p8 / j32 路径），startSysTool 已被移除。
 *
 * @author bomo
 * @param context 侧边栏主题 Context
 * @param loader 侧边栏 ClassLoader
 * @param log 诊断日志
 */
internal class ColorOsToolCatalog(
    private val context: Context,
    private val loader: ClassLoader,
    private val log: (Int, String, Throwable?) -> Unit,
) {
    private var helper: Any? = null
    private var helperClass: Class<*>? = null

    /** 原厂工具路由与条目类型（按需加载，失败在调用处降级）。 */
    private val pageRoutClass: Class<*> by lazy { loader.loadClass(PAGE_ROUT_CLASS) }
    private val entryBeanClass: Class<*> by lazy { loader.loadClass(ENTRY_BEAN_CLASS) }

    /**
     * 枚举当前设备上实际可用的工具。
     * 任何反射失败都退化为空列表（不抛异常），由调用方决定是否重试。
     */
    fun build(): List<ToolCatalogCodec.Record> {
        val instance = ensureHelper() ?: return emptyList()
        val tools = readTools(instance, helperClass ?: return emptyList()) ?: return emptyList()
        cacheEntryBeans()
        return tools.mapNotNull { tool -> toRecord(tool) }
    }

    /** alias → 原厂 EntryBean 缓存；执行时优先走旧版 startSysTool / 新版 clickType 原厂路径。 */
    private val entryBeansByAlias = mutableMapOf<String, Any>()
    private var entryBeansCached = false

    /** 把原厂工具条目列表按别名建立索引（工具条目的 activity 字段恒为空串，alias 才是工具别名）。 */
    private fun cacheEntryBeans() {
        entryBeansCached = true
        try {
            entryBeanLists().flatten().filterNotNull().forEach { bean ->
                runCatching {
                    val alias = beanAlias(bean)
                    if (!alias.isNullOrEmpty()) entryBeansByAlias[alias] = bean
                }
            }
            log(Log.INFO, "TOOL_BEAN_CACHE count=${entryBeansByAlias.size}", null)
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_BEAN_CACHE_FAILED", unwrap(exception))
        }
    }

    private fun ensureEntryBeans() {
        if (!entryBeansCached || entryBeansByAlias.isEmpty()) cacheEntryBeans()
    }

    private fun entryBeanLists(): List<List<*>> {
        val type = loader.loadClass(ENTRY_HELPER_CLASS)
        val lists = mutableListOf<List<*>>()
        val legacyHelper = runCatching { type.getMethod("getActiveInstance").invoke(null) }.getOrNull()
        if (legacyHelper != null) {
            listOf("getShownTools", "getAllAppListForTool").forEach { name ->
                runCatching { type.getMethod(name).invoke(legacyHelper) as? List<*> }
                    .getOrNull()
                    ?.let { lists += it }
            }
        }
        // 17.13：静态 d()=getShownTools、e()=getUserList；无参且返回 List/CopyOnWriteArrayList。
        type.declaredMethods
            .filter {
                Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    List::class.java.isAssignableFrom(it.returnType)
            }
            .forEach { method ->
                runCatching { method.invoke(null) as? List<*> }.getOrNull()?.let { lists += it }
            }
        if (lists.isEmpty()) {
            val instance = findHelperInstance(type)
            if (instance != null) {
                type.declaredFields
                    .filter { !Modifier.isStatic(it.modifiers) && List::class.java.isAssignableFrom(it.type) }
                    .forEach { field ->
                        runCatching {
                            field.isAccessible = true
                            field.get(instance) as? List<*>
                        }.getOrNull()?.let { lists += it }
                    }
            }
        }
        return lists
    }

    private fun beanAlias(bean: Any): String? {
        runCatching { bean.javaClass.getMethod("getAlias").invoke(bean) as? String }.getOrNull()?.let { return it }
        return readStringField(bean, "a")
    }

    /**
     * 执行指定别名的工具。
     *
     * 优先走原厂点击路径：
     * - 旧版（≤17.9.x）：`PageRoutUtils.startSysTool(entryBean)`；
     * - 新版（17.13+）：`ToolEntryHelper.a(alias)` 取 AbsTool，按原厂 j32 行为写入
     *   `clickType`（字段 `g`）后调用 `k()`（原 `handle()`）。
     * 找不到条目时退回 handle/k 兜底。
     *
     * **例外**：`recent_files`（最近文件）压根不在执行链上，走 [openRecentPanel]
     * 由原厂展开面板；失败才继续下面的普通路径。
     *
     * @param alias [build] 导出的别名
     * @return 是否成功调用到执行入口
     */
    fun run(alias: String, clickX: Float, clickY: Float): Boolean {
        val instance = ensureHelper() ?: return false
        // 0) PageRout 坐标记账：识屏等工具依赖点击坐标，扇形触发时传手势位置。
        applyClickCoords(clickX, clickY)
        // 0.5) 「最近文件」不在工具执行链上：原厂由 UserPanelView.userPanelRecentFiles()/J0()
        //      在侧边栏内展开 RecentFilePanel。调原厂工具入口只会落到空 handle。
        if (alias == RECENT_FILES_ALIAS) {
            val opened =
                runCatching { openRecentPanel() }
                    .onFailure { log(Log.WARN, "RECENT_FILES_PANEL_FAILED", unwrap(it)) }
                    .getOrDefault(false)
            if (opened) {
                log(Log.INFO, "TOOL_INVOKED $alias via=userPanelRecentFiles", null)
                return true
            }
            log(Log.WARN, "RECENT_FILES_PANEL_UNAVAILABLE", null)
        }
        ensureEntryBeans()
        val bean = entryBeansByAlias[alias] ?: findToolBean(alias)
        // 1) 旧版原厂路径：用缓存的 EntryBean 交给 PageRoutUtils.startSysTool。
        val legacyStart = runCatching { pageRoutClass.getMethod(PAGE_ROUT_METHOD, entryBeanClass) }.getOrNull()
        if (legacyStart != null && bean != null) {
            try {
                legacyStart.invoke(null, bean)
                log(Log.INFO, "TOOL_INVOKED $alias via=${PAGE_ROUT_METHOD}", null)
                return true
            } catch (exception: Exception) {
                log(Log.WARN, "TOOL_PAGE_ROUT_FAILED $alias", unwrap(exception))
            }
        }
        // 2) 新版原厂路径 / 兜底：直接调用工具自身入口。
        //    17.13 原厂 p8→j32：absTool.g = entryBean.o; absTool.k()。
        val tool = findTool(instance, alias) ?: return false
        if (bean != null) {
            runCatching {
                val clickType = entryClickType(bean)
                val field = tool.javaClass.getField("g")
                if (field.type == Int::class.javaPrimitiveType) field.setInt(tool, clickType)
            }
        }
        return try {
            val methodName = invokeToolHandle(tool)
            log(Log.INFO, "TOOL_INVOKED $alias via=$methodName", null)
            true
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_INVOKE_FAILED $alias", unwrap(exception))
            false
        }
    }

    private fun applyClickCoords(clickX: Float, clickY: Float) {
        var xDone = false
        var yDone = false
        try {
            pageRoutClass.getMethod("setENTRY_CLICK_X", Float::class.javaPrimitiveType).invoke(null, clickX)
            xDone = true
        } catch (exception: Exception) {
            // 17.13: 方法被字段化，下面写静态字段 a/b。
        }
        try {
            pageRoutClass.getMethod("setENTRY_CLICK_Y", Float::class.javaPrimitiveType).invoke(null, clickY)
            yDone = true
        } catch (exception: Exception) {
            // 同上。
        }
        if (!xDone || !yDone) {
            if (!xDone) {
                xDone =
                    runCatching {
                        val field = pageRoutClass.getField("a")
                        if (field.type != Float::class.javaPrimitiveType) return@runCatching false
                        field.setFloat(null, clickX)
                        true
                    }.getOrDefault(false)
            }
            if (!yDone) {
                yDone =
                    runCatching {
                        val field = pageRoutClass.getField("b")
                        if (field.type != Float::class.javaPrimitiveType) return@runCatching false
                        field.setFloat(null, clickY)
                        true
                    }.getOrDefault(false)
            }
            if (!xDone || !yDone) {
                log(Log.WARN, "TOOL_PAGE_ROUT_COORDS_UNAVAILABLE", null)
            }
        }
    }

    private fun entryClickType(bean: Any): Int {
        runCatching { (bean.javaClass.getMethod("getClickType").invoke(bean) as? Number)?.toInt() }
            .getOrNull()
            ?.let { return it }
        return runCatching {
            val value = bean.javaClass.getField("o").get(bean) as? Number
            value?.toInt() ?: 0
        }.getOrDefault(0)
    }

    /**
     * 打开原厂「最近文件」（文件袋）面板。
     *
     * 反编译实证：`RecentFilesTool` 只定义 6 个 getter，**不 override `handle()`**，
     * `getPkgs()` 也返回空数组 —— 真正的入口是 `UserPanelView.userPanelRecentFiles(boolean)`
     * （17.13 混淆为 `J0(boolean)`），由它在侧边栏内部展开 `RecentFilePanel`。
     *
     * 面板未展开时先调 `ViewDataHandlerImpl.toShowUserPanel(PANEL_SHOW_STATE)`（17.13：`j`）
     * 请原厂唤起面板，等它连展开动画一起跑完后再挂子面板（见 [isPanelReady]）。
     *
     * @return 是否成功把调用交给原厂；拿不到面板实例时返回 false，由调用方回退
     */
    internal fun openRecentPanel(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                runCatching { openRecentPanelOnMain() }
                    .onFailure { log(Log.WARN, "RECENT_FILES_PANEL_FAILED", unwrap(it)) }
            }
            return true
        }
        return runCatching { openRecentPanelOnMain() }
            .onFailure { log(Log.WARN, "RECENT_FILES_PANEL_FAILED", unwrap(it)) }
            .getOrDefault(false)
    }

    /** [openRecentPanel] 的主线程主体；所有 View 调用都必须在主线程执行。 */
    private fun openRecentPanelOnMain(): Boolean {
        val handlerClass = loader.loadClass(VIEW_DATA_HANDLER_CLASS)
        val handler = findHandlerInstance(handlerClass)
        if (handler == null) {
            log(Log.WARN, "RECENT_FILES_PANEL_NO_HANDLER", null)
            return false
        }
        val panelMainView =
            runCatching { handlerClass.getMethod(GET_PANEL_MAIN_VIEW).invoke(handler) }.getOrNull()
                ?: findStaticOrInstanceFieldValue(handlerClass, handler, PANEL_MAIN_VIEW_CLASS) { it.endsWith("PanelMainView") }
        if (panelMainView == null) {
            log(Log.WARN, "RECENT_FILES_PANEL_NO_MAIN", null)
            return false
        }
        val panel = panelMainView.javaClass.getMethod(GET_PANEL).invoke(panelMainView)
        if (panel == null) {
            log(Log.WARN, "RECENT_FILES_PANEL_NO_USER_PANEL", null)
            return false
        }
        if (isPanelShowing(panelMainView)) {
            enterRecentPanel(panel)
            return true
        }
        // 侧边栏面板本身没显示（扇形路径的常态）：只负责展开「最近文件」子面板，
        // 不负责把面板显示出来 —— 那是 PanelMainView 的职责。
        val stateType = loader.loadClass(STATE_TYPE_CLASS)
        val showState = stateType.getField(STATE_SHOW).get(null)
        val showMethod =
            runCatching { handlerClass.getMethod(SHOW_USER_PANEL, stateType) }.getOrNull()
                ?: handlerClass.declaredMethods.firstOrNull { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.returnType == java.lang.Void.TYPE &&
                        method.parameterCount == 1 &&
                        method.parameterTypes[0] == stateType
                }
        if (showMethod == null) {
            log(Log.WARN, "RECENT_FILES_PANEL_NO_SHOW_METHOD", null)
            return false
        }
        log(Log.INFO, "RECENT_FILES_PANEL_SHOW via=${showMethod.name} state=${isPanelShowing(panelMainView)}", null)
        showMethod.invoke(if (Modifier.isStatic(showMethod.modifiers)) null else handler, showState)
        awaitPanelThenEnterRecent(panelMainView, panel, PANEL_SHOW_POLLS)
        return true
    }

    private fun findHelperInstance(type: Class<*>): Any? =
        runCatching { type.getMethod("getActiveInstance").invoke(null) }.getOrNull()
            ?: runCatching { type.getMethod("createAndGetInstance").invoke(null) }.getOrNull()
            ?: type.declaredFields
                .firstOrNull { Modifier.isStatic(it.modifiers) && it.type == type }
                ?.let { field ->
                    runCatching {
                        field.isAccessible = true
                        field.get(null)
                    }.getOrNull()
                }

    private fun findHandlerInstance(type: Class<*>): Any? =
        runCatching { type.getField(VIEW_DATA_HANDLER_INSTANCE).get(null) }.getOrNull()
            ?: type.declaredFields
                .firstOrNull { Modifier.isStatic(it.modifiers) && it.type == type }
                ?.let { field ->
                    runCatching {
                        field.isAccessible = true
                        field.get(null)
                    }.getOrNull()
                }

    private fun findStaticOrInstanceFieldValue(
        type: Class<*>,
        instance: Any,
        expectedClass: String,
        nameSuffix: (String) -> Boolean,
    ): Any? {
        val field = type.declaredFields.firstOrNull { field ->
            field.type.name == expectedClass || nameSuffix(field.type.name)
        } ?: return null
        return runCatching {
            field.isAccessible = true
            field.get(if (Modifier.isStatic(field.modifiers)) null else instance)
        }.getOrNull()
    }

    /**
     * 轮询等待侧边栏面板进入 EDGE_PANEL_SHOWING 后再展开「最近文件」子面板。
     * 用主线程 postDelayed 递归，不阻塞；轮询次数用尽时只记诊断码。
     */
    private fun awaitPanelThenEnterRecent(panelMainView: Any, panel: Any, remaining: Int) {
        Handler(Looper.getMainLooper()).postDelayed(
            {
                val ready = isPanelReady(panelMainView)
                if (!ready && remaining > 1) {
                    awaitPanelThenEnterRecent(panelMainView, panel, remaining - 1)
                    return@postDelayed
                }
                // 轮询用尽仍没等到稳定态时尽力试一次，不把功能卡死。
                if (!ready) {
                    log(
                        Log.WARN,
                        "RECENT_FILES_PANEL_TIMEOUT showing=${isPanelShowing(panelMainView)}" +
                            " anim=${panelAnimRunning(panelMainView)}",
                        null,
                    )
                }
                runCatching {
                    // 先把面板撑到正常侧边栏宽度，再挂子面板 —— 顺序对齐原厂 transfer 面板的做法。
                    applyPanelWidth(panel)
                    enterRecentPanel(panel)
                }.onFailure { log(Log.WARN, "RECENT_FILES_ENTER_FAILED", unwrap(it)) }
            },
            PANEL_SHOW_POLL_MS,
        )
    }

    /**
     * 面板是否「已展开且展开 spring 动画已结束」。
     *
     * `EDGE_PANEL_SHOWING` 是展开动画**开始时**就翻转的状态，动画还要再跑几百毫秒；
     * 只等状态就挂子面板，子面板会按动画中间态的宽度测量 —— 表现为面板「只展开一半」。
     * 17.13 中 `isUserPanelExcessAnimRunning` 被混淆为 `b0()`（nw 动画集合 running 判据）。
     */
    private fun isPanelReady(panelMainView: Any): Boolean =
        isPanelShowing(panelMainView) && !panelAnimRunning(panelMainView)

    private fun panelAnimRunning(panelMainView: Any): Boolean =
        runCatching { panelMainView.javaClass.getMethod(IS_PANEL_EXCESS_ANIM_RUNNING).invoke(panelMainView) as? Boolean }
            .getOrNull()
            ?: runCatching { panelMainView.javaClass.getMethod("b0").invoke(panelMainView) as? Boolean }.getOrNull()
            ?: false

    /** 侧边栏面板是否已展开（比枚举 name，避免额外加载原厂 State 类）。 */
    private fun isPanelShowing(panelMainView: Any): Boolean =
        runCatching {
            panelMainView.javaClass.getMethod(GET_M_STATE).invoke(panelMainView)?.toString() ==
                STATE_EDGE_PANEL_SHOWING
        }.getOrDefault(false)

    /** 交给原厂展开「最近文件」子面板（17.13 为 J0(Z)）。 */
    private fun enterRecentPanel(panel: Any) {
        val enter =
            runCatching { panel.javaClass.getMethod(RECENT_FILES_ENTER, Boolean::class.javaPrimitiveType) }.getOrNull()
                ?: runCatching { panel.javaClass.getMethod(RECENT_FILES_ENTER_NEW, Boolean::class.javaPrimitiveType) }.getOrNull()
                ?: throw NoSuchMethodException("UserPanelView recent files entry unavailable")
        enter.invoke(panel, false)
    }

    /**
     * 把面板从「悬浮条宽度」撑到能容纳「最近文件」的宽度。
     *
     * 宽度取 dual 档（与单/双列设置无关），应用方式照抄原厂：
     * 旧版 `changePanelWidth(true, w, false, false)`，17.13 `I(w, true, false, false)` + `measure(0,0)`。
     */
    private fun applyPanelWidth(panel: Any) {
        val width = resolveUserPanelWidth()
        val before =
            runCatching { panel.javaClass.getMethod(GET_M_PANEL_WIDTH).invoke(panel) as? Int }
                .getOrNull()
        log(Log.INFO, "RECENT_FILES_PANEL_WIDTH before=$before target=$width", null)
        if (width <= 0) {
            log(Log.WARN, "RECENT_FILES_PANEL_WIDTH_UNAVAILABLE", null)
            return
        }
        val legacy =
            runCatching {
                panel.javaClass.getMethod(
                    CHANGE_PANEL_WIDTH,
                    Boolean::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                )
            }.getOrNull()
        if (legacy != null) {
            legacy.invoke(panel, true, width, false, false)
        } else {
            val modern =
                panel.javaClass.declaredMethods.firstOrNull { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnType == java.lang.Void.TYPE &&
                        method.parameterCount == 4 &&
                        method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                        method.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                        method.parameterTypes[2] == Boolean::class.javaPrimitiveType &&
                        method.parameterTypes[3] == Boolean::class.javaPrimitiveType
                } ?: run {
                    log(Log.WARN, "RECENT_FILES_CHANGE_WIDTH_UNAVAILABLE", null)
                    return
                }
            modern.invoke(panel, width, true, false, false)
        }
        runCatching {
            panel.javaClass
                .getMethod(MEASURE, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(panel, 0, 0)
        }.onFailure { log(Log.WARN, "RECENT_FILES_MEASURE_FAILED", unwrap(it)) }
    }

    private fun resolveUserPanelWidth(): Int {
        val sizeClass = loader.loadClass(SIZE_HELPER_CLASS)
        runCatching {
            sizeClass
                .getMethod(
                    GET_USER_PANEL_WIDTH,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                )
                .invoke(null, true, false) as? Int
        }.getOrNull()?.let { return it }
        val modern =
            sizeClass.declaredMethods.firstOrNull { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Int::class.javaPrimitiveType &&
                    method.parameterCount == 3 &&
                    method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    method.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes[2] == Boolean::class.javaPrimitiveType
            } ?: return 0
        // 17.13: i(int mask, boolean dual, boolean ...) — mask=0 表示显式传参，不用默认值。
        return modern.invoke(null, 0, true, false) as? Int ?: 0
    }

    /** 在原厂工具条目列表里按别名找 EntryBean（工具条目的 activity 字段恒为空串，alias 才是工具别名）。 */
    private fun findToolBean(alias: String): Any? =
        try {
            entryBeanLists().flatten().filterNotNull().firstOrNull { bean ->
                runCatching {
                    beanAlias(bean) == alias ||
                        bean.javaClass.getMethod("getIntentString").invoke(bean) == alias ||
                        readStringField(bean, "x") == alias
                }.getOrDefault(false)
            }
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_BEAN_LOOKUP_FAILED", unwrap(exception))
            null
        }

    private fun ensureHelper(): Any? {
        helper?.let { return it }
        return try {
            val type = loader.loadClass(TOOL_HELPER_CLASS)
            val instance = findHelperInstance(type) ?: return null
            // 旧版首次创建后 init(Context)；17.13 单例已由 EntryBeanHelper.init 初始化过，
            // 仅在工具表为空时补一次 init，避免重复 new 工具造成观察者重复注册。
            if (readToolMap(instance, type).isNullOrEmpty()) {
                runCatching { type.getMethod("init", Context::class.java).invoke(instance, context) }
                    .onFailure { exception -> log(Log.WARN, "TOOL_HELPER_INIT_FAILED", unwrap(exception)) }
            }
            helperClass = type
            helper = instance
            instance
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_HELPER_UNAVAILABLE", unwrap(exception))
            null
        }
    }

    private fun readToolMap(instance: Any, type: Class<*>): Map<*, *>? {
        val field =
            runCatching { type.getDeclaredField(TOOLS_FIELD) }.getOrNull()
                ?: type.declaredFields.firstOrNull { Map::class.java.isAssignableFrom(it.type) }
                ?: return null
        field.isAccessible = true
        return runCatching { field.get(instance) as? Map<*, *> }.getOrNull()
    }

    @Suppress("UNCHECKED_CAST")
    private fun readTools(instance: Any, type: Class<*>): List<Any>? =
        try {
            val map = readToolMap(instance, type)
            if (map == null) {
                log(Log.WARN, "TOOL_TABLE_UNAVAILABLE", null)
                null
            } else {
                map.values.filterNotNull()
            }
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_TABLE_UNAVAILABLE", unwrap(exception))
            null
        }

    private fun findTool(instance: Any, alias: String): Any? {
        val type = helperClass ?: return null
        runCatching {
            type.getMethod("getToolByAlias", String::class.java).invoke(instance, alias)
        }.getOrNull()?.let { return it }
        val map = readToolMap(instance, type)
        map?.get(alias)?.let { return it }
        return map?.values?.filterNotNull()?.firstOrNull { toolAlias(it) == alias }
    }

    private fun toolAlias(tool: Any): String? {
        val type = tool.javaClass
        runCatching { type.getMethod("getAlias").invoke(tool) as? String }.getOrNull()?.let { return it }
        return runCatching { type.getMethod("b").invoke(tool) as? String }.getOrNull()
    }

    private fun toolLabel(tool: Any): String? {
        val type = tool.javaClass
        runCatching { type.getMethod("getLabel").invoke(tool) as? String }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.let { return it }
        runCatching { type.getMethod("getChineseName").invoke(tool) as? String }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.let { return it }
        // 17.13: AbsTool.d = 由构造器从名称资源解析出的显示名。
        return readStringField(tool, "d")?.takeIf { it.isNotBlank() }
    }

    private fun toolAvailable(tool: Any): Boolean {
        val type = tool.javaClass
        runCatching { type.getMethod("isToolAvailable").invoke(tool) as? Boolean }.getOrNull()?.let { return it }
        return runCatching { type.getMethod("m").invoke(tool) as? Boolean }.getOrNull() ?: false
    }

    private fun toolIconRes(tool: Any): Int {
        val type = tool.javaClass
        runCatching { (type.getMethod("getIconRes").invoke(tool) as? Number)?.toInt() }.getOrNull()?.let { return it }
        return runCatching { (type.getMethod("e").invoke(tool) as? Number)?.toInt() }.getOrNull() ?: 0
    }

    private fun toolValidPkg(tool: Any): String? {
        val type = tool.javaClass
        runCatching { type.getMethod("getValidPkg").invoke(tool) as? String }.getOrNull()?.let { return it }
        return runCatching { type.getMethod("j").invoke(tool) as? String }.getOrNull()
    }

    private fun invokeToolHandle(tool: Any): String {
        val type = tool.javaClass
        val legacy = runCatching { type.getMethod("handle") }.getOrNull()
        if (legacy != null) {
            legacy.invoke(tool)
            return "handle"
        }
        // 17.13: AbsTool.k() = 原 handle()。
        val modern = type.getMethod("k")
        modern.invoke(tool)
        return "k"
    }

    private fun readStringField(target: Any, name: String): String? {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            val value = runCatching {
                val field: Field = type!!.getDeclaredField(name)
                field.isAccessible = true
                field.get(target) as? String
            }.getOrNull()
            if (value != null) return value
            type = type.superclass
        }
        return null
    }

    private fun toRecord(tool: Any): ToolCatalogCodec.Record? =
        try {
            val type = tool.javaClass
            val alias = toolAlias(tool) ?: return null
            if (alias.isEmpty()) return null
            val label = toolLabel(tool) ?: return null
            val available = toolAvailable(tool)
            ToolCatalogCodec.Record(
                alias = alias,
                label = label.trim(),
                available = available,
                iconPng = loadIcon(tool, type),
            )
        } catch (exception: Exception) {
            log(Log.WARN, "TOOL_ENTRY_SKIPPED", unwrap(exception))
            null
        }

    /**
     * 优先用工具自带图标资源，缺失时回退到它依赖的应用图标；再失败则不带图标。
     * 任一环节失败都打诊断码（此前 runCatching 静默，目录曾出现 22 条全无图标且无线索）。
     */
    private fun loadIcon(tool: Any, type: Class<*>): ByteArray? {
        val drawable =
            runCatching {
                val iconRes = toolIconRes(tool)
                if (iconRes != 0) context.resources.getDrawable(iconRes, context.theme) else null
            }.recoverCatching { exception ->
                log(Log.WARN, "TOOL_ICON_RES_FAILED ${type.simpleName}", unwrap(exception))
                null
            }.getOrNull() ?: fallbackIcon(tool, type)
        if (drawable == null) {
            log(Log.WARN, "TOOL_ICON_LOAD_FAILED ${type.simpleName}", null)
            return null
        }
        return encodePng(drawable) ?: run {
            log(Log.WARN, "TOOL_ICON_ENCODE_FAILED ${type.simpleName}", null)
            null
        }
    }

    private fun fallbackIcon(tool: Any, type: Class<*>): Drawable? =
        runCatching {
            val pkg = toolValidPkg(tool) ?: return null
            context.packageManager.getApplicationIcon(pkg)
        }.getOrNull()

    private fun encodePng(drawable: Drawable): ByteArray? =
        runCatching {
            val size = TOOL_ICON_PX
            val bitmap =
                if (drawable is BitmapDrawable && drawable.bitmap != null) {
                    Bitmap.createScaledBitmap(drawable.bitmap, size, size, true)
                } else {
                    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { target ->
                        val canvas = Canvas(target)
                        drawable.setBounds(0, 0, canvas.width, canvas.height)
                        drawable.draw(canvas)
                    }
                }
            ByteArrayOutputStream().use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                stream.toByteArray()
            }
        }.getOrNull()

    private fun unwrap(exception: Throwable): Throwable =
        (exception as? InvocationTargetException)?.cause ?: exception

    private companion object {
        const val PAGE_ROUT_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.utils.PageRoutUtils"
        const val PAGE_ROUT_METHOD = "startSysTool"
        const val ENTRY_BEAN_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.models.beans.EntryBean"
        const val ENTRY_HELPER_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.EntryBeanHelper"
        const val TOOL_HELPER_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.ToolEntryHelper"

        /** 原厂 ToolEntryHelper 内部持有全部工具的 Map 字段名。 */
        const val TOOLS_FIELD = "mTools"

        /** 原厂「最近文件」（文件袋）别名；该工具不在执行链上，见 [openRecentPanel]。 */
        const val RECENT_FILES_ALIAS = "recent_files"

        /** 原厂面板实例的取用链：ViewDataHandlerImpl.INSTANCE → PanelMainView → UserPanelView。 */
        const val VIEW_DATA_HANDLER_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.data.viewdatahandlers.ViewDataHandlerImpl"
        const val VIEW_DATA_HANDLER_INSTANCE = "INSTANCE"
        const val GET_PANEL_MAIN_VIEW = "getMPanelMainView"
        const val PANEL_MAIN_VIEW_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.PanelMainView"
        const val GET_PANEL = "getMPanel"

        /** 原厂展开「最近文件」面板的真实入口方法（17.13 混淆为 J0）。 */
        const val RECENT_FILES_ENTER = "userPanelRecentFiles"
        const val RECENT_FILES_ENTER_NEW = "J0"

        /** 面板宽度：取原厂尺寸工具，再交给 UserPanelView.changePanelWidth/I 应用。 */
        const val SIZE_HELPER_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.utils.MainPanelSizeHelper"
        const val GET_USER_PANEL_WIDTH = "getUserPanelWidth"
        const val CHANGE_PANEL_WIDTH = "changePanelWidth"
        const val GET_M_PANEL_WIDTH = "getMPanelWidth"
        const val MEASURE = "measure"

        /** 面板未展开时先唤起的入口：ViewDataHandlerImpl.toShowUserPanel(SingleStateType)。 */
        const val STATE_TYPE_CLASS = "com.oplus.smartsidebar.aidl.SingleStateType"
        const val STATE_SHOW = "PANEL_SHOW_STATE"
        const val SHOW_USER_PANEL = "toShowUserPanel"

        /** PanelMainView 状态读取；[STATE_EDGE_PANEL_SHOWING] 是枚举 name，用字符串比较。 */
        const val GET_M_STATE = "getMState"
        const val STATE_EDGE_PANEL_SHOWING = "EDGE_PANEL_SHOWING"

        /**
         * 展开 spring 动画是否在跑（`PanelMainView.isUserPanelExcessAnimRunning()`，17.13: `b0()`）。
         * 为 false = 动画结束、面板尺寸已定型；**不能**用 `isUserPanelAnimToShowing()` 代替。
         */
        const val IS_PANEL_EXCESS_ANIM_RUNNING = "isUserPanelExcessAnimRunning"

        /** 面板唤起的轮询参数：100ms × 12 ≈ 1.2s 上限（满足即提前退出）。 */
        const val PANEL_SHOW_POLL_MS = 100L
        const val PANEL_SHOW_POLLS = 12

        /** 图标上限；目录要经框架配置搬运，过大会拖慢写入与读取。 */
        const val TOOL_ICON_PX = 72
    }
}