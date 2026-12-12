/*
 * 侧边栏面板里「点工具」那一下的原厂路径改道。
 *
 * ## 为什么需要它
 * 侧边栏面板自己的点击链路是：
 *   `UserPanelView.onItemClick(EntryBean)` → `PageRoutUtils.startSysTool(EntryBean, ...)`。
 * 我们此前只在「扇形侧转交过来的工具执行」（[io.github.mangi.flymefreeform.platform.coloros.ColorOsToolCatalog.run]）
 * 里做了 `recent_files` 改道，所以**从面板直接点这个工具时**根本进不到我们的代码 ——
 * 实测日志就是原厂自己那条：
 *   `D/SmartSidebar.PageRoutUtils: startSysTool() ... mAlias = recent_files`
 * 而 `RecentFilesTool` 不 override `handle()`，于是面板虽然被顶到「最近文件」页签，
 * 内容区却是空的（透明，能透出后面的应用）。
 *
 * ## 做法
 * 在侧边栏进程挂 `PageRoutUtils.startSysTool` 的**所有重载**，只认一个条件：
 * 参数里那个 `EntryBean` 的 `getAlias()` == `recent_files`。命中就改调原厂真正的入口
 * `UserPanelView.userPanelRecentFiles(false)`（实现见 `ColorOsToolCatalog.openRecentPanel`），
 * 并且**不执行原方法**；其它别名一律 `proceed()`，行为完全不变。
 *
 * 拿不到面板（机型上没有那几个原厂类）时返回 false 并继续走原方法 ——
 * 最坏等于没改，不会比改动前更差。
 *
 * 来源：上游 Free `afd8b1f`（其修复点在工具执行路径；本仓多一条面板点击路径，故补这里）。
 */

package io.github.mangi.flymefreeform.platform.coloros

import android.content.Context
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

internal class SidebarToolClickRedirect(
    private val module: XposedModule,
    private val loader: ClassLoader,
    private val contextProvider: () -> Context?,
    private val log: (Int, String, Throwable?) -> Unit,
) {
    fun install() {
        val rout =
            runCatching { loader.loadClass(PAGE_ROUT_CLASS) }.getOrNull()
                ?: run {
                    log(Log.WARN, "SIDEBAR_TOOL_REDIRECT_NO_CLASS", null)
                    return
                }
        var installed = 0
        rout.declaredMethods
            .filter { it.name == START_SYS_TOOL && it.parameterCount >= 1 }
            .forEach { method ->
                method.isAccessible = true
                val parameters = method.parameterCount
                val booleanResult = method.returnType == Boolean::class.javaPrimitiveType
                val hooked =
                    runCatching {
                        module
                            .hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .setId("flymefreeform.sidebar.tool_redirect." + installed)
                            .intercept { chain ->
                                val alias = aliasOf(chain, parameters)
                                if (alias == RECENT_FILES_ALIAS && openRecentPanel()) {
                                    log(Log.INFO, "TOOL_INVOKED alias=recent_files via=oemPanelClick", null)
                                    // 不跑原方法：原方法对 recent_files 只会落到空实现。
                                    if (booleanResult) true else null
                                } else {
                                    chain.proceed()
                                }
                            }
                        true
                    }
                        .getOrDefault(false)
                if (hooked) installed++
            }
        log(Log.INFO, "SIDEBAR_TOOL_REDIRECT_INSTALLED count=$installed", null)
    }

    /** 从参数里找那个带 `getAlias()` 的条目；找不到返回 null（一律放行）。 */
    private fun aliasOf(chain: XposedInterface.Chain, parameters: Int): String? {
        for (index in 0 until parameters) {
            val arg = runCatching { chain.getArg(index) }.getOrNull() ?: continue
            val alias =
                runCatching {
                    arg.javaClass.getMethod("getAlias").invoke(arg) as? String
                }
                    .getOrNull()
            if (!alias.isNullOrEmpty()) return alias
        }
        return null
    }

    private fun openRecentPanel(): Boolean {
        val context = contextProvider() ?: return false
        return runCatching { ColorOsToolCatalog(context, loader, log).openRecentPanel() }
            .onFailure { log(Log.WARN, "SIDEBAR_TOOL_REDIRECT_OPEN_FAILED", it) }
            .getOrDefault(false)
    }

    private companion object {
        const val PAGE_ROUT_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.utils.PageRoutUtils"
        const val START_SYS_TOOL = "startSysTool"
        const val RECENT_FILES_ALIAS = "recent_files"
    }
}
