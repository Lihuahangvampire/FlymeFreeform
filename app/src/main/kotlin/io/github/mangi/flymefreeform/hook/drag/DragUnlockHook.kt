package io.github.mangi.flymefreeform.hook.drag

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ModuleEnvironmentState
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.ConcurrentHashMap

/**
 * @author bomo 内容拖拽白名单（系统域，移植 Free `DragUnlockHookInstaller`）。
 *
 * ## 为什么默认关、且只对名单生效
 *
 * 「内容传送门」（长按文本/图片拖出、拖到侧边或另一应用）的准入在 system_server：
 * 应用进程 bind 时 `OplusViewDragSystemServer#preBindApplication` 会向
 * `OplusViewDragRusHelper#getPackageDragConfig(pkg)` 取配置，取到 null 直接 return，
 * 应用侧 `OplusViewDragManager#init` 随之提前结束 —— 于是长按完全不接管。
 *
 * 用户打开的配置项是「应用级白名单」：给名单里的包补一份通用配置。
 * 全局补会让条目随 ContentProvider 数量放大 binder 载荷，部分应用在 bind 阶段直接崩，
 * 所以宁可按应用来，也不要一次全开。
 *
 * ## 配置对象与 XML 的分工（两条都要挂，缺一个都不行）
 *
 * - 配置对象（`PackageDragConfigInfo`）负责**匹配**：通用条目的 activityName 直接用包名，
 *   应用侧是「窗口标题 contains」，标题形如 `包名/Activity`，必然命中；`ViewDragInfo`
 *   只填 viewName + type，其余字段为空时 isEntryNameMatch / isParentMatch 都返回 true。
 * - 原始 XML（`getPackageRawConfigXml`）负责**让 init 别提前 return**，并让系统算出拖拽阴影
 *   尺寸（阴影 static size 为 0 时拖起来看不见东西）。
 *
 * 应用侧对原始 XML 有一条分界：长度 ≥ 0x2000 会被压成 gz 下发，应用解压后**重新解析并覆盖**
 * 注入的配置对象。所以 XML 必须保持短小（这里只写一个 activity 名），匹配交给配置对象。
 *
 * ## 两道硬限制（应用进程内判定，system_server 改不了）
 *
 * - Compose / 自绘页面没有标准控件，按 getSimpleName() 匹配不到；
 * - 图片必须能从 ImageView 的 drawable 取到，取不到会被静默丢弃。
 */
internal class DragUnlockHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val environment: ModuleEnvironmentState,
) {
    private var packageClass: Class<*>? = null
    private var activityClass: Class<*>? = null
    private var viewClass: Class<*>? = null
    private var genericViews: List<Any> = emptyList()
    private var webViews: List<Any> = emptyList()
    private val reported = ConcurrentHashMap<String, Boolean>()

    fun install(classLoader: ClassLoader) {
        val helper = runCatching { classLoader.loadClass(HELPER_CLASS) }.getOrNull()
        if (helper == null) {
            module.log(Log.WARN, TAG, "DRAG_UNLOCK_NO_HELPER", null)
            return
        }
        packageClass = load(classLoader, PACKAGE_CLASS)
        activityClass = load(classLoader, ACTIVITY_CLASS)
        viewClass = load(classLoader, VIEW_CLASS)
        if (packageClass == null || activityClass == null || viewClass == null) {
            module.log(Log.WARN, TAG, "DRAG_UNLOCK_NO_BEAN", null)
            return
        }
        genericViews = buildViews(CORE_VIEWS)
        webViews = buildViews(APPEND_VIEWS)
        if (genericViews.isEmpty()) {
            module.log(Log.WARN, TAG, "DRAG_UNLOCK_NO_VIEW", null)
            return
        }
        val installed = hookConfigProvider(helper) + hookRawXmlProvider(helper)
        if (installed == 0) {
            module.log(Log.WARN, TAG, "DRAG_UNLOCK_NO_METHOD", null)
        } else {
            module.log(Log.INFO, TAG, "DRAG_UNLOCK_INSTALLED_$installed")
        }
    }

    /** 配置读取入口：名单内的包补一份通用白名单。 */
    private fun hookConfigProvider(helper: Class<*>): Int {
        val method = OemReflect.method(helper, "getPackageDragConfig", String::class.java) ?: return 0
        return runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.drag.config")
                .intercept { chain ->
                    val original = chain.proceed()
                    val packageName = chain.getArg(0) as? String
                    if (!shouldRewrite(packageName)) return@intercept original
                    runCatching { withGenericEntry(packageName!!, original) }
                        .getOrElse { exception ->
                            report("DRAG_UNLOCK_BUILD_FAILED", exception)
                            original
                        }
                }
            1
        }.getOrElse { exception ->
            report("DRAG_UNLOCK_CONFIG_HOOK_FAILED", exception)
            0
        }
    }

    /** 原始 XML：只保证「应用侧 init 不提前 return」并让阴影尺寸有值。 */
    private fun hookRawXmlProvider(helper: Class<*>): Int {
        val method = OemReflect.method(helper, "getPackageRawConfigXml", String::class.java) ?: return 0
        return runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.drag.rawxml")
                .intercept { chain ->
                    val original = chain.proceed() as? String
                    if (!original.isNullOrEmpty()) return@intercept original
                    val packageName = chain.getArg(0) as? String
                    if (!shouldRewrite(packageName)) return@intercept original
                    buildGenericXml(packageName!!)
                }
            1
        }.getOrElse { exception ->
            report("DRAG_UNLOCK_RAWXML_HOOK_FAILED", exception)
            0
        }
    }

    /**
     * 三重门禁 + 排除包。
     *
     * 游戏模式下一律不补配置：游戏里的长按（技能/瞄准）比拖拽值钱；横屏不算。
     */
    private fun shouldRewrite(packageName: String?): Boolean {
        if (packageName.isNullOrEmpty()) return false
        if (packageName in EXCLUDED_PACKAGES) return false
        val settings = configuration.snapshot
        if (!configuration.isAvailable || !settings.enabled || !settings.dragUnlockActive) return false
        if (environment.inGameMode()) return false
        return packageName in settings.dragUnlockPackages
    }

    /**
     * 在原有白名单末尾追加通用条目。
     *
     * 应用侧 findViewDragList 命中第一条即返回，所以「追加在末尾」等于原厂精确规则优先、
     * 没覆盖到的页面才走通用规则，不会打乱已经调优过的应用。
     */
    private fun withGenericEntry(packageName: String, original: Any?): Any? {
        val packageType = packageClass ?: return original
        val activityType = activityClass ?: return original
        val merged = packageType.getDeclaredConstructor().newInstance()
        packageType.getMethod("setPackageName", String::class.java).invoke(merged, packageName)

        val originalWhite =
            original?.let {
                runCatching { it.javaClass.getMethod("getWhiteList").invoke(it) as? List<*> }
                    .getOrNull()
            }
        // 原厂把这个包登记得很全（大型应用常有 30 多个 Activity）时不再追加：追加是
        // 「每个 Activity 补一份 web 控件 + 末尾再挂一份通用条目」，条目数随 Activity 线性膨胀，
        // 而条目随 ApplicationInfo 进 binder，MB 级会让应用在 bindApplication 阶段反复被杀。
        if (originalWhite != null && originalWhite.size > MAX_APPEND_ACTIVITIES) return original

        val whiteList = ArrayList<Any?>()
        if (originalWhite != null) {
            // 原厂条目克隆后补 web 控件：findViewDragList 命中第一条即返回，
            // 只靠末尾通用条目救不了「原厂登记了 Activity、却没写 WebView」的页面（浏览器典型）。
            for (entry in originalWhite) whiteList.add(withWebViews(entry, activityType))
        }
        whiteList.add(buildGenericActivity(packageName, activityType))
        packageType.getMethod("setWhiteList", List::class.java).invoke(merged, whiteList)

        if (original != null) {
            runCatching {
                val black = original.javaClass.getMethod("getBlackList").invoke(original) as? List<*>
                if (black != null) {
                    packageType.getMethod("setBlackList", List::class.java)
                        .invoke(merged, ArrayList<Any?>(black))
                }
                val global = original.javaClass.getMethod("getConfigDragInfo").invoke(original)
                if (global != null) {
                    packageType.getMethod("setConfigDragInfo", global.javaClass).invoke(merged, global)
                }
            }
        }
        return merged
    }

    /** 克隆原厂 Activity 条目，只在其控件列表末尾补网页控件；已有规则优先级不变。 */
    private fun withWebViews(entry: Any?, activityType: Class<*>): Any? {
        if (entry == null) return null
        val existing =
            runCatching { entry.javaClass.getMethod("getViewDragInfoList").invoke(entry) as? List<*> }
                .getOrNull() ?: return entry
        val merged = ArrayList<Any?>(existing)
        merged.addAll(webViews)
        return runCatching {
            activityType.getDeclaredConstructor().newInstance().also { copy ->
                val name = entry.javaClass.getMethod("getActivityName").invoke(entry) as? String
                activityType.getMethod("setActivityName", String::class.java).invoke(copy, name)
                activityType.getMethod("setViewDragInfoList", List::class.java).invoke(copy, merged)
            }
        }.getOrNull() ?: entry
    }

    private fun buildGenericActivity(packageName: String, activityType: Class<*>): Any {
        val activity = activityType.getDeclaredConstructor().newInstance()
        // 用包名而不是空串：应用侧判的是「activityName 是否出现在窗口标题里」，
        // 标题形如 "包名/Activity"，包名必然命中。空串在 XML 重解析时会退化成 null，
        // findViewDragList 里 title.contains(null) 会直接 NPE（触摸即崩）。
        activityType.getMethod("setActivityName", String::class.java).invoke(activity, packageName)
        activityType.getMethod("setViewDragInfoList", List::class.java)
            .invoke(activity, ArrayList<Any?>(genericViews))
        return activity
    }

    private fun buildViews(source: List<Pair<String, String>>): List<Any> {
        val viewType = viewClass ?: return emptyList()
        val constructor = runCatching { viewType.getDeclaredConstructor() }.getOrNull() ?: return emptyList()
        val nameSetter =
            runCatching { viewType.getMethod("setViewName", String::class.java) }.getOrNull()
                ?: return emptyList()
        val typeSetter =
            runCatching { viewType.getMethod("setType", String::class.java) }.getOrNull()
                ?: return emptyList()
        return source.mapNotNull { (name, type) ->
            runCatching {
                constructor.newInstance().also {
                    nameSetter.invoke(it, name)
                    typeSetter.invoke(it, type)
                }
            }.getOrNull()
        }
    }

    /**
     * 合成原始 XML：**只用来让应用侧 init 跑起来**，不参与匹配。
     *
     * 刻意不把控件表写进去：写进去必然超过 8KB，等于把匹配交给解析器（属性缺失会被解析成
     * null，匹配必然失效）。保持短小，匹配交给配置对象。
     */
    private fun buildGenericXml(packageName: String): String =
        "<packageConfig><whiteList><package name=\"$packageName\">" +
            "<activity name=\"$packageName\"/></package></whiteList></packageConfig>"

    private fun load(loader: ClassLoader, name: String): Class<*>? =
        runCatching { loader.loadClass(name) }.getOrNull()
            ?: runCatching { Class.forName(name, false, loader) }.getOrNull()

    private fun report(code: String, exception: Throwable?) {
        if (reported.put(code, true) != null) return
        module.log(Log.WARN, TAG, code, exception as? Throwable)
    }

    private companion object {
        const val TAG = "FreeformDrag"
        const val HELPER_CLASS = "com.android.server.viewdrag.OplusViewDragRusHelper"
        const val PACKAGE_CLASS = "android.view.viewdrag.bean.PackageDragConfigInfo"
        const val ACTIVITY_CLASS = "android.view.viewdrag.bean.ActivityDragInfo"
        const val VIEW_CLASS = "android.view.viewdrag.bean.ViewDragInfo"

        /** 原厂 Activity 条目超过这个数就不再追加（见 withGenericEntry 的 binder 载荷说明）。 */
        const val MAX_APPEND_ACTIVITIES = 8

        /**
         * 不参与内容拖拽的包：桌面/系统界面的长按承担排序、编辑，纳入白名单会互相打架；
         * 设置页同理，长按条目容易被误触。
         */
        val EXCLUDED_PACKAGES =
            setOf(
                "android",
                "com.android.systemui",
                "com.android.settings",
                "com.android.launcher",
                "com.android.launcher3",
                "com.oplus.launcher",
            )

        /**
         * 核心控件表（类名 → 拖拽类型）。
         *
         * **不要往这里堆长尾类名**：这份表随 ApplicationInfo 进 binder，会被「provider 数」
         * 放大；284 条通用控件 × 多个 provider 就超过 1MB，应用在 onCreate 直接 abort。
         * 只保留覆盖面最高的文本/图片/网页控件。
         */
        val CORE_VIEWS =
            listOf(
                "TextView" to "text",
                "AppCompatTextView" to "text",
                "ImageView" to "image",
                "AppCompatImageView" to "image",
                "WebView" to "web",
                "X5WebView" to "web",
                "SimpleDraweeView" to "image",
                "CircleImageView" to "image",
                "ReactTextView" to "text",
                "ReactImageView" to "image",
            )

        /** 追加到原厂 Activity 条目里的网页控件（浏览器文章页缺的正是它），保持个位数。 */
        val APPEND_VIEWS =
            listOf(
                "WebView" to "web",
                "X5WebView" to "web",
                "WebViewAndroid" to "web",
                "BrowserWebViewEx" to "web",
            )
    }
}
