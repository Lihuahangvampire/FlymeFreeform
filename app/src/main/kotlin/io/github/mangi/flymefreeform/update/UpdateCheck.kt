/*
 * FlymeFreeform — 更新检查（通用页）。
 *
 * 只用 `HttpURLConnection` + 手写一小段 JSON 取值，不引入网络库：
 * 这个功能一次请求、两个字段，加一个 OkHttp 不值得（APK 也不该为它多 800KB）。
 *
 * 解析刻意不用 `org.json`：它只在 Android 运行时可用，JVM 单测里是桩实现，
 * 用了就等于「这段逻辑测不了」。手写扫描虽然土，但可以拿真实 gh 响应直接喂单测。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.update

import java.net.HttpURLConnection
import java.net.URL

/** 一次发布信息；只取本功能真正用到的两个字段。 */
data class ReleaseInfo(val tag: String, val pageUrl: String, val notes: String = "")

internal object UpdateCheck {
    /** 仓库 owner/name 与发布页前缀。 */
    const val RELEASE_API = "https://api.github.com/repos/Lihuahangvampire/FlymeFreeform/releases/latest"

    /**
     * 从 GitHub releases 响应里取 `tag_name` / `html_url` / `body`。
     *
     * 扫描规则：找 `"键"` 之后最近的 `:`，再取后面那对引号里的内容。
     *
     * `html_url` 在这份响应里**至少出现三次**（发布页、assets 里的每个文件、upload_url 相关），
     * 所以不能「从 tag 之后开始找」—— tag 文本本身就出现在第一个 `html_url` 里，
     * 那样会一路走到 assets 的下载链接（实测踩过）。
     * 这里固定取**第一个** `html_url`（GitHub 的字段顺序是顶层在前、assets 在后），
     * 并校验它确实是发布页；不像发布页就直接给仓库 releases 列表兜底。
     */
    fun parse(json: String): ReleaseInfo? {
        val tag = value(json, "tag_name", 0) ?: return null
        val candidate = value(json, "html_url", 0)
        val url =
            if (candidate != null && candidate.contains("/releases/tag/")) {
                candidate
            } else {
                "https://github.com/Lihuahangvampire/FlymeFreeform/releases"
            }
        val body = value(json, "body", json.indexOf("\"body\"").coerceAtLeast(0))
            ?.take(400)
            .orEmpty()
        return ReleaseInfo(tag, url, body)
    }

    fun fetch(): ReleaseInfo? {
        val connection =
            runCatching { URL(RELEASE_API).openConnection() as HttpURLConnection }.getOrNull()
                ?: return null
        return runCatching {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "FlymeFreeform-UpdateCheck")
            if (connection.responseCode !in 200..299) return null
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            parse(text)
        }.getOrNull().also { runCatching { connection.disconnect() } }
    }

    /**
     * 版本比较：只看「数字段 + p 序号」，忽略前缀 `v` 和后缀描述。
     *
     * 本地是 `0.3.0-p3.33`，远端 tag 可能是 `v0.3.0-p3.33`、`0.3.0`、
     * `0.3.1-p4.2`。返回 >0 表示远端更新。
     */
    fun compare(remoteTag: String, localVersion: String): Int {
        val remote = split(remoteTag)
        val local = split(localVersion)
        val length = maxOf(remote.size, local.size)
        for (index in 0 until length) {
            val left = remote.getOrElse(index) { 0 }
            val right = local.getOrElse(index) { 0 }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    /** `v0.3.1-p4.2` → [0, 3, 1, 4, 2]；非数字字符一律当分隔符。 */
    internal fun split(tag: String): List<Int> =
        tag.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split(Regex("[^0-9]+"))
            .mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(0) }

    private fun value(json: String, key: String, from: Int): String? {
        val keyIndex = json.indexOf("\"$key\"", from).takeIf { it >= 0 } ?: return null
        val colon = json.indexOf(':', keyIndex + key.length + 2).takeIf { it >= 0 } ?: return null
        val open = json.indexOf('"', colon + 1).takeIf { it >= 0 } ?: return null
        val builder = StringBuilder()
        var cursor = open + 1
        while (cursor < json.length) {
            val ch = json[cursor]
            when {
                ch == '\\' && cursor + 1 < json.length -> {
                    val next = json[cursor + 1]
                    // 只还原影响可读性的转义；其余原样保留，给用户看的文本不需要完美。
                    when (next) {
                        'n', 'r', 't' -> builder.append(' ')
                        '"', '\\', '/' -> builder.append(next)
                        'u' -> {
                            val hex = json.substring(cursor + 2, (cursor + 6).coerceAtMost(json.length))
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                builder.append(code.toChar())
                                cursor += 4
                            }
                        }
                        else -> builder.append(next)
                    }
                    cursor += 2
                }
                ch == '"' -> return builder.toString()
                else -> {
                    builder.append(ch)
                    cursor++
                }
            }
        }
        return null
    }
}
