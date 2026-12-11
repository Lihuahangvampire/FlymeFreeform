package io.github.mangi.flymefreeform.config

import android.content.Context
import java.io.File

/**
 * 扇形真机清单「带图标副本」的本地缓存（App 私有目录，单文件）。
 *
 * system_server 目录每次刷新都会广播一份 72px WEBP 的清单（`ToolCatalogCodec` 文本），
 * App 收到后落到这里；预览读它画图标 —— 于是图标与真机是同一套 PNG/WEBP，
 * 不再依赖本机 `PackageManager`，换机器、换系统版本都不会退化成灰圆。
 *
 * 顺序 / 内外圈划分仍以 `SharedSettings` 的 `flymefreeform_radial_catalog_v1` 为准。
 *
 * @author bomo
 */

/**
 * 扇形真机清单「带图标副本」的读取入口。
 *
 * 两条来源，都指向同一份 72px WEBP 清单（`ToolCatalogCodec` 文本）：
 * 1. **主通道** `RadialIconChannel`（`Settings.Global` 分片）—— system_server 直接写，
 *    App 随时读得到，不依赖进程被拉起，实测可靠；
 * 2. 附通道：定向广播到达时落盘的私有文件（广播本身会被 ColorOS 启动管控吞掉，只作兜底）。
 *
 * 顺序 / 内外圈划分仍以 `SharedSettings` 的 `flymefreeform_radial_catalog_v1` 为准。
 *
 * @author bomo
 */
internal object RadialIconCache {
    private const val FILE_NAME = "radial_icon_catalog_v1.txt"

    fun write(
        context: Context,
        catalog: String,
    ) {
        if (catalog.isBlank()) return
        runCatching { file(context).writeText(catalog) }
    }

    fun read(context: Context): String? = RadialIconChannel.read(context) ?: readFile(context)

    private fun readFile(context: Context): String? =
        runCatching {
            file(context).takeIf(File::isFile)?.readText()?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)
}
