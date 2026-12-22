package io.github.mangi.flymefreeform.hook.notify

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * @author bomo 通知收纳箱的「长按收纳」（ColorOS 16/17 通知长按菜单）。
 *
 * 与 Oupao 原版同一套思路：
 * 1. 在系统通知长按菜单里插一项「收纳 / 移出收纳」；
 * 2. 收纳 = 记 key + 把该条通知从 SystemUI 的 pre-group 过滤里隐藏 + 写入通知收纳箱；
 * 3. 恢复 = 移出 key 并重建通知列表；
 * 4. 持久化 key 到 SystemUI 自己的 filesDir（模块 App 写不进去，SystemUI 可写）。
 *
 * 这里的类名 / 方法名以 C16 与 C17 的 SystemUI 实测包为准（见 Oupao `NotifBox` / `NotifBoxUi`）。
 */
internal class NotifBoxCollectHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
    private val recorder: NotifBoxRecorder,
) {

    private val handler = Handler(Looper.getMainLooper())
    private val keys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val looseByKey: MutableMap<String, String> = ConcurrentHashMap()
    private val looseIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var loaded = false

    @Volatile private var pipeline: Any? = null

    @Volatile private var rebuildMethod: Method? = null

    @Volatile private var rebuildTarget: Any? = null

    /** 1 = requestListRebuild(String)；2 = rebuildListIfBefore(int)；3 = dispatchEventsAndRebuildList(String) */
    @Volatile private var rebuildKind = 0

    @Volatile private var rebuildResolved = false

    private val saveExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "flymefreeform-notifbox-save").apply { isDaemon = true }
        }

    // ---------------- 安装 ----------------

    fun install(classLoader: ClassLoader) {
        loadPersisted()
        var hooked = 0
        hooked += hookAttach(classLoader)
        hooked += hookHideFilter(classLoader)
        hooked += hookRemoval(classLoader)
        hooked += hookLongPress(classLoader)
        module.log(Log.INFO, TAG, "NOTIF_BOX_COLLECT_INSTALLED_n" + hooked + "_keys" + keys.size, null)
    }

    private fun active(): Boolean {
        val snapshot = configuration.snapshot
        return snapshot.enabled && snapshot.categoryNotifyEnabled
    }

    // ---------------- 通知隐藏（pre-group filter） ----------------

    private fun hookAttach(classLoader: ClassLoader): Int {
        val pipelineClass =
            runCatching {
                Class.forName("com.android.systemui.statusbar.notification.collection.NotifPipeline", false, classLoader)
            }.getOrNull() ?: return 0
        var count = 0
        val pkg = "com.android.systemui.statusbar.notification.collection.coordinator."
        for (shortName in arrayOf("RankingCoordinator", "DataStoreCoordinator", "BubbleCoordinator")) {
            val coordinator =
                runCatching { Class.forName(pkg + shortName, false, classLoader) }.getOrNull() ?: continue
            val method = OemReflect.method(coordinator, "attach", pipelineClass) ?: continue
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.notifbox.attach.$shortName")
                    .intercept { chain ->
                        val result = chain.proceed()
                        onPipeline(chain.getArg(0), shortName)
                        result
                    }
                count++
            }
        }
        return count
    }

    private fun onPipeline(value: Any?, source: String) {
        if (value == null || pipeline != null) return
        pipeline = value
        resolveRebuild(value)
        module.log(Log.INFO, TAG, "NOTIF_BOX_PIPELINE_READY_$source", null)
    }

    private fun hookHideFilter(classLoader: ClassLoader): Int {
        var count = 0
        val pkg = "com.android.systemui.statusbar.notification.collection.coordinator."
        for (shortName in arrayOf("RankingCoordinator\$4", "RankingCoordinator\$5")) {
            val filterClass =
                runCatching { Class.forName(pkg + shortName, false, classLoader) }.getOrNull() ?: continue
            val method = OemReflect.method(filterClass, "shouldFilterOut", 2) ?: continue
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.notifbox.filter.$shortName")
                    .intercept { chain ->
                        val entry = chain.getArg(0)
                        if (active() && isArchived(entry)) true else chain.proceed()
                    }
                count++
            }
        }
        if (count == 0) module.log(Log.WARN, TAG, "NOTIF_BOX_FILTER_MISSING", null)
        return count
    }

    private fun hookRemoval(classLoader: ClassLoader): Int {
        val collectionClass =
            runCatching {
                Class.forName(
                    "com.android.systemui.statusbar.notification.collection.NotifCollection",
                    false,
                    classLoader,
                )
            }.getOrNull() ?: return 0
        val method = OemReflect.method(collectionClass, "tryRemoveNotification", 1) ?: return 0
        return runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.notifbox.removal")
                .intercept { chain ->
                    val result = chain.proceed()
                    val key = keyOf(chain.getArg(0))
                    if (key != null) handler.postDelayed({ purgeIfGone(key) }, 300L)
                    result
                }
            1
        }.getOrDefault(0)
    }

    private fun isArchived(entry: Any?): Boolean {
        val key = keyOf(entry) ?: return false
        if (keys.contains(key)) return true
        val loose = looseOf(entry) ?: return false
        return looseIds.contains(loose)
    }

    private fun archive(key: String, entry: Any?) {
        if (key.isEmpty()) return
        ensureLoaded()
        keys.add(key)
        looseOf(entry)?.let { loose ->
            looseByKey[key] = loose
            looseIds.add(loose)
        }
        save()
        val sbn = OemReflect.callNoArg(entry, "getSbn") as? StatusBarNotification
        if (sbn != null) recorder.recordManual(sbn)
        rebuild("archive")
        module.log(Log.INFO, TAG, "NOTIF_BOX_ARCHIVED_n${keys.size}", null)
    }

    private fun restore(key: String) {
        if (key.isEmpty()) return
        ensureLoaded()
        val removed = keys.remove(key)
        looseByKey.remove(key)?.let { looseIds.remove(it) }
        if (!removed) return
        save()
        rebuild("restore")
        module.log(Log.INFO, TAG, "NOTIF_BOX_UNARCHIVED_n${keys.size}", null)
    }

    /** 清空收纳箱时调用：把仍藏在收纳里的通知放回通知栏。 */
    fun restoreAllArchived() {
        ensureLoaded()
        if (keys.isEmpty() && looseIds.isEmpty()) return
        val count = keys.size
        keys.clear()
        looseByKey.clear()
        looseIds.clear()
        save()
        rebuild("clear")
        module.log(Log.INFO, TAG, "NOTIF_BOX_ARCHIVE_RESTORED_n$count", null)
    }

    private fun purgeIfGone(key: String) {
        ensureLoaded()
        if (stillPresent(key)) return
        val removed = keys.remove(key)
        looseByKey.remove(key)?.let { looseIds.remove(it) }
        if (removed) {
            save()
            module.log(Log.INFO, TAG, "NOTIF_BOX_PURGED_GONE", null)
        }
    }

    private fun stillPresent(key: String): Boolean {
        val current = pipeline ?: return false
        return runCatching {
            val list =
                OemReflect.callNoArg(current, "getAllNotifs") as? Collection<*> ?: return@runCatching false
            list.any { item -> keyOf(item) == key }
        }.getOrDefault(false)
    }

    // ---------------- 重建通知列表（跨版本） ----------------

    private fun resolveRebuild(value: Any) {
        if (rebuildResolved) return
        rebuildResolved = true
        val listBuilder = OemReflect.readField(value, "mShadeListBuilder")
        OemReflect.method(listBuilder, "rebuildListIfBefore", 1)?.let { method ->
            rebuildMethod = method
            rebuildTarget = listBuilder
            rebuildKind = 2
            module.log(Log.INFO, TAG, "NOTIF_BOX_REBUILD_CHANNEL_list_builder", null)
            return
        }
        OemReflect.method(value, "requestListRebuild", 1)?.let { method ->
            rebuildMethod = method
            rebuildTarget = value
            rebuildKind = 1
            module.log(Log.INFO, TAG, "NOTIF_BOX_REBUILD_CHANNEL_request", null)
            return
        }
        val collection = OemReflect.readField(value, "mNotifCollection")
        OemReflect.method(collection, "dispatchEventsAndRebuildList", 1)?.let { method ->
            rebuildMethod = method
            rebuildTarget = collection
            rebuildKind = 3
            module.log(Log.INFO, TAG, "NOTIF_BOX_REBUILD_CHANNEL_dispatch", null)
            return
        }
        module.log(Log.WARN, TAG, "NOTIF_BOX_REBUILD_CHANNEL_MISSING", null)
    }

    private fun rebuild(why: String) {
        val current = pipeline ?: return
        handler.post { doRebuild(current, why, 0) }
    }

    private fun doRebuild(current: Any, why: String, attempt: Int) {
        val method = rebuildMethod
        val target = rebuildTarget
        if (method == null || target == null) return
        val reason = "flymefreeform-nb-$why#$attempt"
        runCatching {
            if (rebuildKind == 2) {
                method.invoke(target, Integer.valueOf(0))
            } else {
                method.invoke(target, reason)
            }
        }.onFailure { module.log(Log.WARN, TAG, "NOTIF_BOX_REBUILD_FAILED_$why", it) }
        if (attempt >= REBUILD_MAX) return
        handler.postDelayed({ verifyBuilt(current, why, attempt) }, if (attempt == 0) 450L else 350L)
    }

    private fun verifyBuilt(current: Any, why: String, attempt: Int) {
        if (!runCatching { active() }.getOrDefault(true)) return
        runCatching {
            val builder = OemReflect.readField(current, "mShadeListBuilder")
            val built =
                (OemReflect.readField(builder, "mNotifList")
                    ?: OemReflect.readField(builder, "mNotifListContainer")) as? Collection<*>
                    ?: return@runCatching
            val hit = built.count { item -> isArchived(item) }
            if (hit == 0) return@runCatching
            doRebuild(current, why, attempt + 1)
        }
    }

    // ---------------- 长按菜单「收纳 / 移出收纳」 ----------------

    private val ourItems: MutableMap<Any, String> =
        Collections.synchronizedMap(WeakHashMap<Any, String>())

    @Volatile private var opSetting: Any? = null

    @Volatile private var itemCtor: Constructor<*>? = null

    @Volatile private var menuItemClass: Class<*>? = null

    @Volatile private var pendingRow: Any? = null

    @Volatile private var pendingAt = 0L

    private fun hookLongPress(classLoader: ClassLoader): Int {
        val pkg = MENU_PACKAGE
        val opClass =
            runCatching {
                Class.forName(pkg + "NotificationPopupMenuOperation\$Operation", false, classLoader)
            }.getOrNull()
        val itemClass =
            runCatching { Class.forName(pkg + "NotificationPopupMenu\$MenuItem", false, classLoader) }
                .getOrNull()
        val creator =
            runCatching { Class.forName(pkg + "NotificationPopupMenuItemCreatorImpl", false, classLoader) }
                .getOrNull()
        val impl =
            runCatching { Class.forName(pkg + "NotificationPopupMenuImpl", false, classLoader) }
                .getOrNull()

        if (opClass != null) {
            opSetting =
                runCatching { opClass.getField("NOTIFICATION_SETTING").get(null) }
                    .recoverCatching { opClass.getDeclaredField("NOTIFICATION_SETTING").apply { isAccessible = true }.get(null) }
                    .getOrNull()
        }
        if (itemClass != null && opClass != null) {
            menuItemClass = itemClass
            itemCtor =
                runCatching {
                    itemClass.getDeclaredConstructor(opClass, String::class.java, Drawable::class.java).apply {
                        isAccessible = true
                    }
                }.getOrNull()
        }

        var count = 0
        val createMenu = OemReflect.method(creator, "createMenuList", 3)
        if (createMenu != null && itemCtor != null) {
            count +=
                hookMethod(createMenu, "menu_create") { chain ->
                    val row = chain.getArg(1)
                    if (row != null) rememberRow(row, "createMenuList")
                    val result = chain.proceed()
                    val list = result as? MutableList<Any?>
                    if (list != null) {
                        insertIntoList(list, row ?: pendingRow, chain.getArg(0) as? Context)
                    }
                    result
                }
        }

        val prepare = OemReflect.method(impl, "prepare", 5)
        if (prepare != null) {
            count +=
                hookMethod(prepare, "menu_prepare") { chain ->
                    val row = chain.getArg(0)
                    if (row != null) rememberRow(row, "prepare")
                    chain.proceed()
                }
        }

        val rowClass =
            runCatching {
                Class.forName(
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
                    false,
                    classLoader,
                )
            }.getOrNull()
        val setListener = OemReflect.method(rowClass, "setLongPressListener", 1)
        if (setListener != null) {
            count +=
                hookMethod(setListener, "menu_long_press_listener") { chain ->
                    val original = chain.getArg(0) ?: return@hookMethod chain.proceed()
                    if (Proxy.isProxyClass(original.javaClass)) return@hookMethod chain.proceed()
                    val listenerInterface =
                        original.javaClass.interfaces.firstOrNull { it.name.endsWith("LongPressListener") }
                            ?: return@hookMethod chain.proceed()
                    val proxy =
                        runCatching {
                            Proxy.newProxyInstance(
                                listenerInterface.classLoader,
                                arrayOf(listenerInterface),
                            ) { _, method, args ->
                                if (method.name == "onLongPress") {
                                    args?.getOrNull(0)?.let { rememberRow(it, "onLongPress") }
                                }
                                try {
                                    method.invoke(original, *(args ?: emptyArray()))
                                } catch (error: InvocationTargetException) {
                                    throw error.targetException ?: error
                                }
                            }
                        }.getOrNull() ?: return@hookMethod chain.proceed()
                    // 注意 libxposed 的 proceedWith(Object) 替换的是 thisObject，
                    // 替换参数必须走 proceed(Object[])；传错会把 setLongPressListener
                    // 的 this 换成 listener，通知行绑定直接失败、通知栏整页空白。
                    chain.proceed(arrayOf<Any?>(proxy))
                }
        }

        val popupWindowClass =
            runCatching { Class.forName("com.coui.appcompat.poplist.COUIPopupListWindow", false, classLoader) }
                .getOrNull()
        val setItemList = OemReflect.method(popupWindowClass, "setItemList", 1)
        if (setItemList != null) {
            count +=
                hookMethod(setItemList, "menu_set_item_list") { chain ->
                    val list = chain.getArg(0) as? MutableList<Any?>
                    if (list != null) {
                        var row = pendingRow
                        if (row != null && android.os.SystemClock.elapsedRealtime() - pendingAt > 8_000L) {
                            row = null
                        }
                        val use = row ?: rowFromWindow(chain.thisObject)
                        if (use != null || looksLikeNotifMenu(list)) {
                            runCatching { insertIntoList(list, use, null) }
                            if (use != null) {
                                pendingRow = use
                                pendingAt = android.os.SystemClock.elapsedRealtime()
                            }
                        }
                    }
                    chain.proceed()
                }
        }

        val newClick = OemReflect.method(impl, "performItemAction", 2)
        if (newClick != null) {
            count +=
                hookMethod(newClick, "menu_click_new") { chain ->
                    if (dispatchItemClick(chain, 2)) {
                        null
                    } else {
                        chain.proceed()
                    }
                }
        }
        val oldClick = OemReflect.method(impl, "access\$onClick", 3)
        if (oldClick != null) {
            // C16 实包签名：access$onClick(ExpandableNotificationRow row, MenuItem item, NotificationPopupMenuImpl impl)
            // 各版本参数顺序不一致，按对象类型识别 row / 我们自己的 item，不依赖固定下标。
            count +=
                hookMethod(oldClick, "menu_click_old") { chain ->
                    if (dispatchItemClick(chain, 3)) {
                        null
                    } else {
                        chain.proceed()
                    }
                }
        }
        return count
    }

    private fun hookMethod(
        method: Method,
        suffix: String,
        handler: (XposedInterface.Chain) -> Any?,
    ): Int =
        runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.notifbox.$suffix")
                .intercept { chain -> handler(chain) }
            1
        }.getOrElse {
            module.log(Log.WARN, TAG, "NOTIF_BOX_HOOK_FAILED_$suffix", it)
            0
        }

    private fun rememberRow(row: Any, from: String) {
        pendingRow = row
        pendingAt = android.os.SystemClock.elapsedRealtime()
    }

    private fun insertIntoList(
        list: MutableList<Any?>,
        row: Any?,
        ctxArg: Context?,
    ) {
        if (list.isEmpty()) return
        if (list.any { ourItems.containsKey(it) }) return
        if (!active()) return
        val ctor = itemCtor ?: return
        val ctx = ctxArg ?: (row as? View)?.context ?: context
        val entry = row?.let { OemReflect.callNoArg(it, "getEntry") }
        val key = keyOf(entry).orEmpty()
        val deferred = key.isEmpty()
        val archived = !deferred && runCatching { keys.contains(key) }.getOrDefault(false)
        val locale = ctx.resources.configuration.locales[0]
        val zh = locale?.language?.startsWith("zh") == true
        val label =
            when {
                archived && zh -> "移出收纳"
                archived -> "Remove from box"
                zh -> "收纳"
                else -> "Collect"
            }
        val item =
            runCatching { ctor.newInstance(opSetting, label, menuIcon(archived)) }.getOrNull() ?: return
        ourItems[item] = key
        var index = -1
        for (i in list.indices) {
            if (isSettingItem(list[i])) {
                index = i
                break
            }
        }
        if (index < 0) index = (list.size - 2).coerceAtLeast(1)
        runCatching { list.add(index, item) }
        module.log(
            Log.INFO,
            TAG,
            "NOTIF_BOX_MENU_INSERTED_" +
                (if (archived) "remove" else "collect") +
                "_deferred" + deferred + "_n" + list.size,
            null,
        )
    }

    /**
     * 长按菜单点击分发：不同 ColorOS 版本里 `access$onClick` / `performItemAction`
     * 的参数顺序不同（C16 row,item,impl；旧版 impl,item,row），
     * 因此按“是否是我们插入的 item 实例 / 是否带 getEntry()”识别，兼容两个版本。
     * @return true = 这是我们的 item，默认点击动作要拦掉。
     */
    private fun dispatchItemClick(chain: XposedInterface.Chain, argc: Int): Boolean {
        val args = (0 until argc).map { chain.getArg(it) }
        val item = args.firstOrNull { it != null && ourItems.containsKey(it) } ?: return false
        val row = args.firstOrNull { it != null && it !== item && hasGetEntry(it) }
        return handleItemClick(item, row)
    }

    /** @return true = 这是我们的 item，默认点击动作要拦掉。 */
    private fun handleItemClick(item: Any?, rowArg: Any?): Boolean {
        val storedKey = ourItems[item] ?: return false
        var row = rowArg
        if (row == null && pendingRow != null) {
            val age = android.os.SystemClock.elapsedRealtime() - pendingAt
            if (age in 0..8_000L) row = pendingRow
        }
        val entry = row?.let { OemReflect.callNoArg(it, "getEntry") }
        val key = storedKey.ifEmpty { keyOf(entry).orEmpty() }
        if (key.isEmpty()) {
            module.log(Log.WARN, TAG, "NOTIF_BOX_CLICK_KEY_MISSING", null)
            return true
        }
        if (keys.contains(key)) {
            restore(key)
        } else {
            archive(key, entry)
        }
        return true
    }

    private fun looksLikeNotifMenu(list: MutableList<Any?>): Boolean {
        val itemClass = menuItemClass ?: return false
        return list.any { item -> item != null && itemClass.isInstance(item) }
    }

    private fun isSettingItem(item: Any?): Boolean {
        val setting = opSetting ?: return false
        if (item == null) return false
        val operation =
            runCatching { OemReflect.callNoArg(item, "getMenuOperation") }.getOrNull()
                ?: OemReflect.readField(item, "menuOperation")
        return operation === setting || operation == setting
    }

    private fun rowFromWindow(window: Any?): Any? {
        if (window == null) return null
        for (name in arrayOf("menuAnchorView", "mAnchorView", "anchorView")) {
            val view = OemReflect.readField(window, name) as? View ?: continue
            findRowInTree(view)?.let { return it }
        }
        return null
    }

    private fun findRowInTree(view: View): Any? {
        if (hasGetEntry(view)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i) ?: continue
                findRowInTree(child)?.let { return it }
            }
        }
        var parent: Any? = view.parent
        var guard = 0
        while (parent != null && guard++ < 12) {
            if (parent is View && hasGetEntry(parent)) return parent
            parent = (parent as? View)?.parent
        }
        return null
    }

    private fun hasGetEntry(view: Any): Boolean =
        runCatching { OemReflect.method(view.javaClass, "getEntry", 0) != null }.getOrDefault(false)

    private fun menuIcon(archived: Boolean): Drawable {
        // 不复用系统的 notification_popup_menu_setting_icon（那是「更多设置」的齿轮），
        // 否则「收纳」和「更多设置」图标一模一样；始终用托盘形状、深色描边。
        return ArchiveIconDrawable(0x99000000.toInt())
    }

    // ---------------- 持久化 ----------------

    private fun ensureLoaded() {
        if (!loaded) loadPersisted()
    }

    private fun loadPersisted() {
        if (loaded) return
        loaded = true
        runCatching {
            val keyFile = File(context.filesDir, FILE_KEYS)
            if (keyFile.exists()) {
                keyFile.readLines().forEach { if (it.isNotEmpty()) keys.add(it) }
            }
            val looseFile = File(context.filesDir, FILE_LOOSE)
            if (looseFile.exists()) {
                looseFile.readLines().forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab > 0 && tab < line.length - 1) {
                        val key = line.substring(0, tab)
                        val loose = line.substring(tab + 1)
                        looseByKey[key] = loose
                        looseIds.add(loose)
                    }
                }
            }
            module.log(Log.INFO, TAG, "NOTIF_BOX_ARCHIVE_LOADED_n${keys.size}", null)
        }.onFailure { module.log(Log.WARN, TAG, "NOTIF_BOX_ARCHIVE_LOAD_FAILED", it) }
    }

    private fun save() {
        runCatching {
            saveExecutor.execute {
                runCatching {
                    writeAtomic(FILE_KEYS, keys.joinToString("\n"))
                    writeAtomic(FILE_LOOSE, looseByKey.entries.joinToString("\n") { it.key + "\t" + it.value })
                }.onFailure { module.log(Log.WARN, TAG, "NOTIF_BOX_ARCHIVE_SAVE_FAILED", it) }
            }
        }.onFailure { module.log(Log.WARN, TAG, "NOTIF_BOX_ARCHIVE_SAVE_SCHEDULE_FAILED", it) }
    }

    private fun writeAtomic(name: String, content: String) {
        val target = File(context.filesDir, name)
        val tmp = File(context.filesDir, name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    private fun keyOf(entry: Any?): String? =
        runCatching { OemReflect.callNoArg(entry, "getKey") as? String }.getOrNull()

    private fun looseOf(entry: Any?): String? {
        val sbn = OemReflect.callNoArg(entry, "getSbn") as? StatusBarNotification ?: return null
        val pkg = sbn.packageName ?: return null
        val user = OemReflect.callNoArg(sbn, "getUser")
        val userId =
            OemReflect.readField(user, "mHandle") as? Int
                ?: OemReflect.callNoArg(user, "getIdentifier") as? Int
                ?: 0
        return "$pkg|${sbn.id}|$userId"
    }

    /** 菜单图标兜底：一个向下收纳的托盘，跟 Oupao 的入口图标同一形状。 */
    private class ArchiveIconDrawable(
        private val tint: Int,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = tint
        }

        override fun draw(canvas: Canvas) {
            val bounds = bounds
            val s = minOf(bounds.width(), bounds.height()).toFloat()
            if (s <= 0f) return
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            paint.strokeWidth = s * 0.08f
            val left = cx - s * 0.30f
            val right = cx + s * 0.30f
            val top = cy - s * 0.10f
            val bottom = cy + s * 0.28f
            val radius = s * 0.10f
            val path =
                Path().apply {
                    moveTo(left, top)
                    lineTo(left, bottom - radius)
                    quadTo(left, bottom, left + radius, bottom)
                    lineTo(right - radius, bottom)
                    quadTo(right, bottom, right, bottom - radius)
                    lineTo(right, top)
                }
            canvas.drawPath(path, paint)
            canvas.drawLine(cx, cy - s * 0.30f, cx, cy + s * 0.04f, paint)
            canvas.drawLine(cx - s * 0.10f, cy - s * 0.06f, cx, cy + s * 0.05f, paint)
            canvas.drawLine(cx + s * 0.10f, cy - s * 0.06f, cx, cy + s * 0.05f, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getIntrinsicWidth(): Int = (24 * 3.5f).toInt()

        override fun getIntrinsicHeight(): Int = (24 * 3.5f).toInt()
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val MENU_PACKAGE = "com.oplus.systemui.statusbar.notification.row.menupanel.popupmenu."
        const val FILE_KEYS = "flymefreeform_notifbox_keys.txt"
        const val FILE_LOOSE = "flymefreeform_notifbox_loose.txt"
        const val REBUILD_MAX = 3
    }
}