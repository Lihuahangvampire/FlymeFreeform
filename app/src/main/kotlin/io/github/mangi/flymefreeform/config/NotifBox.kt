package io.github.mangi.flymefreeform.config

/**
 * @author bomo 通知收纳箱（P4-D）：被模块按掉的横幅收在这里，事后还能翻回来。
 *
 * 为什么要有：屏蔽悬浮通知一旦生效，通知就只剩通知栏里一条，用户「刚才好像弹过什么」时
 * 没有任何入口回看。收纳箱只记**我们亲手按掉的那几条**，不接管系统通知库，也不做已读同步。
 *
 * 编码：一条一行，字段用 `\u0001` 分隔 —— 标题与正文里的换行、逗号都很常见，
 * 用 `,` 或 `\t` 都会把结构撑坏；`\u0001` 是控制字符，[sanitize] 会把它从文本里剔掉。
 *
 * 全部是纯函数，方便单测（不碰 Settings、不碰通知对象）。
 */
internal data class NotifBoxEntry(
    /** 收到时间（毫秒）；列表按它倒序。 */
    val timeMs: Long,
    /** 来源包名。 */
    val pkg: String,
    /** 通知标题；可能为空（有些通知只有正文）。 */
    val title: String,
    /** 通知正文；可能为空。 */
    val text: String,
)

internal object NotifBox {

    /** 最多留几条：再多也没人翻，且整份内容要塞进一条 Settings 值里。 */
    const val MAX_ENTRIES = 20

    /** 保留 3 天：过期的横幅再点回去也没意义，顺便防止长期不清越堆越多。 */
    const val RETENTION_MS = 3L * 24 * 60 * 60 * 1000

    /** 单个字段的长度上限：够认出是哪条通知，又不至于把一条 Settings 撑爆。 */
    const val MAX_TITLE_LENGTH = 80
    const val MAX_TEXT_LENGTH = 200
    const val MAX_PACKAGE_LENGTH = 120

    private const val FIELD_SEPARATOR = '\u0001'
    private const val LINE_SEPARATOR = "\n"
    private const val FIELD_COUNT = 4

    /**
     * 规整一条待存的记录：字段裁长 + 去掉所有控制字符（含我们自己的分隔符与换行）。
     *
     * `pkg` 为空的那条直接丢（[record] 会返回原列表）—— 读不出包名的通知既不能点开应用，
     * 也没法说清是谁发的。
     */
    fun entry(timeMs: Long, pkg: String?, title: String?, text: String?): NotifBoxEntry =
        NotifBoxEntry(
            timeMs = timeMs,
            pkg = sanitize(pkg, MAX_PACKAGE_LENGTH),
            title = sanitize(title, MAX_TITLE_LENGTH),
            text = sanitize(text, MAX_TEXT_LENGTH),
        )

    /**
     * 把一条塞进列表：先按时间淘汰，再去重（同包 + 同标题 + 同正文只留最新），最后截断。
     *
     * 正文也算进去：同一个应用连发几条、标题都是「新消息」时，那是几条不同的消息，
     * 只按标题去重会把前几条悄悄吃掉。
     */
    fun record(
        existing: List<NotifBoxEntry>,
        entry: NotifBoxEntry,
        nowMs: Long = entry.timeMs,
    ): List<NotifBoxEntry> {
        if (entry.pkg.isEmpty()) return existing
        val kept = prune(existing, nowMs)
        val head = listOf(entry)
        val rest =
            kept.filterNot { item ->
                item.pkg == entry.pkg && item.title == entry.title && item.text == entry.text
            }
        return (head + rest).take(MAX_ENTRIES)
    }

    /**
     * 撤销清空时把旧快照并回当前列表：清空后新到的通知不能被覆盖，过期记录顺手淘汰，
     * 同包同标题同正文只留时间更新的一条，最多仍留 [MAX_ENTRIES] 条。
     */
    fun merge(
        existing: List<NotifBoxEntry>,
        restored: List<NotifBoxEntry>,
        nowMs: Long,
    ): List<NotifBoxEntry> {
        if (restored.isEmpty()) return prune(existing, nowMs).take(MAX_ENTRIES)
        val floor = nowMs - RETENTION_MS
        return (existing + restored)
            .filter { it.pkg.isNotEmpty() && it.timeMs >= floor }
            .sortedByDescending { it.timeMs }
            .distinctBy { Triple(it.pkg, it.title, it.text) }
            .take(MAX_ENTRIES)
    }

    /** 丢掉超过保留期的记录（按 [nowMs] 判断）。 */
    fun prune(entries: List<NotifBoxEntry>, nowMs: Long): List<NotifBoxEntry> {
        val floor = nowMs - RETENTION_MS
        return entries.filter { it.timeMs >= floor }
    }

    /** 编码成一行 Settings 值；空列表也要有表示（空串即「没有」，读侧按空处理）。 */
    fun encode(entries: List<NotifBoxEntry>): String =
        entries.joinToString(LINE_SEPARATOR) { entry ->
            listOf(entry.timeMs.toString(), entry.pkg, entry.title, entry.text)
                .joinToString(FIELD_SEPARATOR.toString())
        }

    /** 解码；任何一行结构不对就整行丢掉，不因为一条脏数据让整个收纳箱读不出来。 */
    fun decode(raw: String?): List<NotifBoxEntry> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(LINE_SEPARATOR)
            .mapNotNull(::decodeLine)
            .take(MAX_ENTRIES)
    }

    private fun decodeLine(line: String): NotifBoxEntry? {
        if (line.isEmpty()) return null
        val fields = line.split(FIELD_SEPARATOR)
        if (fields.size != FIELD_COUNT) return null
        val timeMs = fields[0].toLongOrNull() ?: return null
        if (timeMs <= 0) return null
        val pkg = fields[1]
        if (pkg.isEmpty()) return null
        return NotifBoxEntry(timeMs = timeMs, pkg = pkg, title = fields[2], text = fields[3])
    }

    private fun sanitize(value: String?, maxLength: Int): String {
        if (value.isNullOrEmpty()) return ""
        val builder = StringBuilder(value.length.coerceAtMost(maxLength))
        for (char in value) {
            if (builder.length >= maxLength) break
            // 控制字符（换行、制表、分隔符）统一换空格，保住可读性又不破坏编码结构。
            builder.append(if (char < ' ') ' ' else char)
        }
        return builder.toString().trim()
    }
}
