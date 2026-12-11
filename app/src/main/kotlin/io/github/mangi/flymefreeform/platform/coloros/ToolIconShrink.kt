package io.github.mangi.flymefreeform.platform.coloros

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.mangi.flymefreeform.config.ToolCatalogCodec

private const val TOOL_BROADCAST_ICON_PX = 72

/**
 * 广播侧的目录副本压缩：图标统一压到 72px WEBP（每枚约 2-3KB，总量 60-110KB），
 * 广播 Intent 与 App 侧远端配置（SharedPreferences）均可承载。
 *
 * @author bomo
 */
internal fun shrinkToolCatalogIcons(catalog: String): String =
    ToolCatalogCodec.encode(
        ToolCatalogCodec.decode(catalog).map { record ->
            record.copy(iconPng = record.iconPng?.let(::shrinkToWebp))
        },
    )

private fun shrinkToWebp(bytes: ByteArray): ByteArray? =
    runCatching {
        val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val scaled =
            Bitmap.createScaledBitmap(source, TOOL_BROADCAST_ICON_PX, TOOL_BROADCAST_ICON_PX, true)
        java.io.ByteArrayOutputStream().use { stream ->
            scaled.compress(Bitmap.CompressFormat.WEBP, 85, stream)
            stream.toByteArray()
        }
    }.getOrNull()
