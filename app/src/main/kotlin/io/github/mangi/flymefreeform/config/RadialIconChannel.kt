package io.github.mangi.flymefreeform.config

import android.content.Context
import android.provider.Settings

/**
 * 扇形菜单图标清单的**分片**跨进程通道：`Settings.Global`。
 *
 * 为什么不用广播：带图标的整包约 34KB，system_server 侧 `sendBroadcastAsUser` 已经把广播
 * dispatch 出去了（`dumpsys activity broadcasts` 里能看到条目），但接收端 App 进程被
 * ColorOS 启动管控拦着没起来，`onReceive` 不执行 —— 实测就是「设置里有清单、图标文件始终不生成」。
 * 侧边栏工具目录那条通道（`SharedSettings.KEY_TOOL_CATALOG`）也是同一个结论。
 *
 * 分片原因：`Settings.Global` 单值上限 32KB（写入超限直接抛 IllegalArgumentException），
 * 13 项 × 72px WEBP 编码后 34KB 左右，切成 8KB 一片存。
 *
 * 键位：`..._v1_meta` 存片数，`..._v1_0..N` 存正文；每次整份重写，旧的多余片会删掉。
 *
 * @author bomo
 */
internal object RadialIconChannel {
    private const val META_KEY = "flymefreeform_radial_icons_v1_meta"
    private const val CHUNK_PREFIX = "flymefreeform_radial_icons_v1_"
    private const val CHUNK_CHARS = 8_000

    /** 写入整份图标清单（仅 system_server 调用）。 */
    fun write(
        context: Context,
        text: String,
    ) {
        val chunks = text.chunked(CHUNK_CHARS)
        runCatching {
            val resolver = context.contentResolver
            val previous = Settings.Global.getInt(resolver, META_KEY, 0)
            chunks.forEachIndexed { index, chunk ->
                Settings.Global.putString(resolver, CHUNK_PREFIX + index, chunk)
            }
            for (index in chunks.size until previous) {
                Settings.Global.putString(resolver, CHUNK_PREFIX + index, null)
            }
            Settings.Global.putInt(resolver, META_KEY, chunks.size)
        }
    }

    /** 读取整份图标清单；未写入或分片不全时返回 null。 */
    fun read(context: Context): String? =
        runCatching {
            val resolver = context.contentResolver
            val count = Settings.Global.getInt(resolver, META_KEY, 0)
            if (count <= 0) return null
            val builder = StringBuilder()
            for (index in 0 until count) {
                val chunk =
                    Settings.Global.getString(resolver, CHUNK_PREFIX + index)
                        ?: return null
                builder.append(chunk)
            }
            builder.toString().takeIf { it.isNotEmpty() }
        }.getOrNull()
}
