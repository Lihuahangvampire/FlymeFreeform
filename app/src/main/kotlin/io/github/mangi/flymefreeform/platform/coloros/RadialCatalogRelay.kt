package io.github.mangi.flymefreeform.platform.coloros

import android.content.Context
import android.util.Log
import io.github.mangi.flymefreeform.config.SharedSettings

/**
 * 把**扇形菜单真实渲染清单**下发给模块 App（`Settings.Global`，纯文本、无图标）。
 *
 * 目的只有一个：模拟器预览与真机同一份清单。预览读到的组件顺序、内外圈划分
 * 与浮层完全一致，不再由 App 自己按设置重建（App 进程拿不到 framework 那份
 * 最近任务，自己重建必然对不上）。
 *
 * 文本格式：首行 = 外圈数，之后每行 `flatten 组件 \t 名称`。
 *
 * @author bomo
 */
internal fun publishRadialCatalog(
    context: Context,
    snapshot: AppCatalogSnapshot,
    logger: (Int, String, Throwable?) -> Unit,
) {
    val text =
        buildString {
            append(snapshot.outerCount).append('\n')
            snapshot.radialApps.forEach { entry ->
                append(entry.component.flattenToString())
                append('\t')
                append(entry.label)
                append('\n')
            }
        }
    SharedSettings.writeRadialCatalog(context, text)
    logger(
        Log.INFO,
        "RADIAL_CATALOG_RELAYED outer=${snapshot.outerCount} total=${snapshot.radialApps.size}",
        null,
    )
}
