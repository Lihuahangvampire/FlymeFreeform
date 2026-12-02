/*
 * FlymeFreeform — 配置备份与恢复（通用页）。
 *
 * 格式刻意用「一行一个键」的纯文本，而不是 JSON：
 *   - 用户能直接看懂、能手工改一个值再导回去；
 *   - 解析不需要任何 JSON 库，单测里可以脱离 Android 跑；
 *   - 出问题时最坏只丢一行，不会整份报废。
 *
 * 编解码不另起一套：直接复用 [ConfigSnapshotCodec]（也就是 `writeTo` / `readFrom`）。
 * 这样备份文件与「App 推给 Hook 的那份快照」语义完全一致，
 * 默认值、coerce、pins 的编解码规则都只有一份实现，不会出现「备份里存的数超范围但恢复后不纠正」。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.config

internal object SettingsBackup {
    /** 首行标记：既用于识别文件，也用于挡掉「随便挑个文本文件导入」。 */
    const val HEADER = "# FlymeFreeform 配置备份 v1"

    private const val LINE = "\u0001"
    private const val PAIR = "\u0002"

    /** 备份结果：文本 + 写出去的条目数（给 UI 文案用）。 */
    data class Export(val text: String, val keys: Int)

    /** 恢复结果：解析出的快照 + 条目数；解析失败为 null。 */
    data class Import(val settings: ModuleSettingsSnapshot, val keys: Int)

    fun export(settings: ModuleSettingsSnapshot, timestamp: String): Export {
        val encoded = ConfigSnapshotCodec.encode(settings)
        val builder = StringBuilder()
        builder.append(HEADER).append('\n')
        builder.append("# 导出时间：").append(timestamp).append('\n')
        builder.append("# 格式：<类型>:<键>=<值>；B 布尔 / I 整数 / L 长整 / F 小数 / S 文本\n")
        var count = 0
        for (line in encoded.split(LINE)) {
            if (line.isEmpty()) continue
            val parts = line.split(PAIR, limit = 3)
            if (parts.size != 3) continue
            builder.append(parts[0]).append(':').append(parts[1]).append('=').append(parts[2])
                .append('\n')
            count++
        }
        return Export(builder.toString(), count)
    }

    /**
     * 解析备份文本。**不做任何字段级校验** —— 交给 `ModuleSettingsSnapshot.readFrom`，
     * 它本来就会钳制越界值、把脏枚举回落到默认。
     */
    fun decode(text: String): Import? {
        val values = LinkedHashMap<String, Any?>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) continue
            val equals = line.indexOf('=')
            if (equals <= 1) continue
            val head = line.substring(0, equals)
            val separator = head.indexOf(':')
            if (separator != 1) continue
            val key = head.substring(2)
            if (key.isEmpty()) continue
            val raw = line.substring(equals + 1)
            val value: Any? =
                when (head[0]) {
                    'B' -> raw.toBooleanStrictOrNull()
                    'I' -> raw.toIntOrNull()
                    'L' -> raw.toLongOrNull()
                    'F' -> raw.toFloatOrNull()
                    'S' -> raw
                    else -> null
                }
            if (value != null) values[key] = value
        }
        if (values.isEmpty()) return null
        val settings =
            runCatching { ModuleSettingsSnapshot.readFrom(MemoryPreferences(values)) }.getOrNull()
                ?: return null
        return Import(settings, values.size)
    }
}
