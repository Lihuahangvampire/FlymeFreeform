package io.github.mangi.flymefreeform.platform.coloros

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.UserHandle
import android.util.Log
import io.github.mangi.flymefreeform.config.RadialIconChannel
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.config.ToolCatalogCodec

private const val RELAY_ICON_PX = 72

/**
 * 把**扇形菜单真实渲染清单**下发给模块 App，三路：
 *
 * - `Settings.Global` 纯文本：外圈数 + 每项 `flatten 组件 \t 名称`，作顺序与内外圈划分的权威副本；
 * - `Settings.Global` 分片（[RadialIconChannel]）：每项 72px WEBP（base64），整包约 34KB，
 *   单值上限 32KB 存不下所以切 8KB 一片 —— **主通道**，不依赖 App 进程被拉起；
 * - 定向广播：同一份带图标文本再发一遍，App 在跑时顺手落个私有文件缓存（附通道）。
 *
 * 目的只有一个：模拟器预览与真机同一份清单、同一套图标，不依赖本机 `PackageManager`
 * 也能画出来（换机器 / 换系统版本时不会变灰圆）。App 侧取不到才回落到本地图标。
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
    // 图标走「分片 Settings.Global」主通道：广播会被 ColorOS 启动管控吞掉（实测 dispatch 了但 App 进程没起来），
    // 只有落进 Settings 才保证 App 随时读得到。广播保留作附通道（App 侧文件兜底）。
    val encoded = encodeCatalog(snapshot)
    RadialIconChannel.write(context, encoded)
    broadcastRadialIcons(context, encoded, logger)
    logger(
        Log.INFO,
        "RADIAL_CATALOG_RELAYED outer=${snapshot.outerCount} " +
            "total=${snapshot.radialApps.size} bytes=${encoded.length}",
        null,
    )
}

/** 带图标的清单文本（`ToolCatalogCodec` 协议，每项 72px WEBP）。 */
private fun encodeCatalog(snapshot: AppCatalogSnapshot): String =
    ToolCatalogCodec.encode(
        snapshot.radialApps.map { entry ->
            ToolCatalogCodec.Record(
                alias = entry.component.flattenToString(),
                label = entry.label,
                available = true,
                iconPng = encodeWebp(entry.icon),
            )
        },
    )

/**
 * 定向广播带图标的清单副本（显式 setPackage，system_server 发出的广播不受后台启动管控拦截）。
 *
 * 必须走 `sendBroadcastAsUser(intent, UserHandle.SYSTEM)`：在 system_server 里直接用
 * `sendBroadcast` 会以「未指定用户」的身份发出（logcat 会报
 * `Calling a method in the system process without a qualified user`），广播不会落到 App 的
 * 接收器上——实测表现就是 `Settings.Global` 有值、图标文件始终不生成。
 *
 * 只作附通道：ColorOS 启动管控会吞掉「给未运行 App 的广播」，主通道是 [RadialIconChannel] 分片写入。
 */
private fun broadcastRadialIcons(
    context: Context,
    encoded: String,
    logger: (Int, String, Throwable?) -> Unit,
) {
    val intent =
        Intent(SharedStateProtocol.ACTION)
            .setPackage(SharedStateProtocol.MODULE_PACKAGE)
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            .putExtra(SharedStateProtocol.EXTRA_KIND, SharedStateProtocol.KIND_RADIAL_CATALOG)
            .putExtra(SharedStateProtocol.EXTRA_CATALOG, encoded)
    runCatching { context.sendBroadcastAsUser(intent, mainUserHandle()) }
        .recoverCatching { context.sendBroadcast(intent) }
        .onFailure { exception ->
            logger(Log.WARN, "RADIAL_CATALOG_BROADCAST_FAILED", exception)
        }
}

/** 主用户（user 0）的 [UserHandle]：`UserHandle.SYSTEM` 是隐藏 API，用反射取，取不到返回 null 走降级。 */
private fun mainUserHandle(): UserHandle? =
    runCatching {
        UserHandle::class
            .java
            .getMethod("getUserHandleForUid", Int::class.javaPrimitiveType)
            .invoke(null, 0) as UserHandle
    }.getOrNull()

private fun encodeWebp(bitmap: Bitmap): ByteArray? =
    runCatching {
        val scaled =
            if (bitmap.width == RELAY_ICON_PX && bitmap.height == RELAY_ICON_PX) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, RELAY_ICON_PX, RELAY_ICON_PX, true)
            }
        java.io.ByteArrayOutputStream().use { stream ->
            scaled.compress(Bitmap.CompressFormat.WEBP, 82, stream)
            stream.toByteArray()
        }
    }.getOrNull()
