/*
 * FlymeFreeform — 通知域：小窗底部联系人条的数据模型与策略（P4-17 第一步）。
 *
 * 只解决「记哪些人、怎么排序、怎么存」，不碰窗口也不碰 View —— 宿主在 C17 上和
 * Oupao 那套 FlexibleTaskExtraViewManager 不一样（那个类在 17 上已经没了），
 * 所以数据层单独抽出来，先能单测、先能落盘，宿主换了也不用重写。
 *
 * 编码沿用收纳箱那一套：一条一行、字段用 `\u0001` 分隔。会话名里逗号、竖线、
 * 制表符都常见，唯一能保证不冲突的是控制字符。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

/** 一条「最近会话」：谁、哪个应用、什么时候、最后说了什么、点开用什么 uri。 */
internal data class RecentContact(
    /** 最后一次收到这条会话通知的时间（毫秒）；列表按它倒序。 */
    val timeMs: Long,
    val pkg: String,
    /**
     * 发通知的进程 uid。主应用和「应用分身」包名相同、uid 不同，只有它能区分两者：
     * 同一个微信里两个空间都叫「文件传输助手」，少了这个维度会被当成同一个会话。
     */
    val uid: Int = 0,
    /** 多开/分身的分用户；单开恒为 0。 */
    val user: Int,
    /** 会话标识：优先取通知里的会话名，退到 uri，再退到标题。 */
    val chat: String,
    /** 展示名（头像下面不显示，气泡/无障碍用）。 */
    val name: String,
    /** 最后一条正文，只用于提示，不上屏时可以留空。 */
    val text: String,
    /** 打开这条会话的 data uri；拿不到就是空串（点击退化成启动应用）。 */
    val uri: String,
) {
    val key: String
        get() = RecentContacts.keyOf(pkg, uid, user, chat)
}

internal object RecentContacts {

    /**
     * 认这些聊天应用：国内主流 + 国外主流。
     *
     * 判据只看包名 —— 会话能不能点得开由 PendingIntent 决定，跟应用是谁无关。
     */
    val CHAT_PACKAGES = setOf(
        // 国内
        "com.tencent.mobileqq", // QQ
        "com.tencent.mm", // 微信
        "com.tencent.tim", // TIM
        "com.tencent.wework", // 企业微信
        "com.alibaba.android.rimet", // 钉钉
        "com.ss.android.lark", // 飞书
        "com.immomo.momo", // 陌陌
        "com.sina.weibo", // 微博私信
        // 国外
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "jp.naver.line.android", // LINE
        "com.facebook.orca", // Messenger
        "com.facebook.katana", // Facebook
        "com.instagram.android",
        "org.thoughtcrime.securesms", // Signal
        "com.discord",
        "com.slack",
        "com.microsoft.teams",
        "com.kakao.talk",
        "com.viber.voip",
        "com.skype.raider",
        "com.google.android.apps.messaging", // Google 信息
        "com.android.mms",
    )

    /** 最多留几条：条子默认一行 5 个、可折两行，留 10 条够用且不至于无限长。 */
    const val MAX_CONTACTS = 10

    /** 保留 7 天：一周没说过话的会话没有「最近」的意义。 */
    const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000

    /** 气泡在「通知被读掉」之后还能留多久：方便来回切，又不会长期赖着。 */
    const val LIVE_WINDOW_MS = 90L * 1000

    const val MAX_CHAT_LENGTH = 60
    const val MAX_NAME_LENGTH = 40
    const val MAX_TEXT_LENGTH = 80
    const val MAX_URI_LENGTH = 400

    private const val FIELD_SEPARATOR = '\u0001'
    private const val LINE_SEPARATOR = "\n"
    private const val FIELD_COUNT = 8

    fun wanted(pkg: String?): Boolean = pkg != null && pkg in CHAT_PACKAGES

    /**
     * 会话名等于应用名时不算「某个会话」。
     *
     * 真机实测：微信里系统级聚合通知的 title 就是「微信」，QQ 偶尔也会用应用名兜底。
     * 这种条目挂到头像条上就是一颗永远打不开具体会话的「应用图标」，直接不要。
     */
    fun isGenericName(name: String, appName: String): Boolean =
        name.isEmpty() || name.equals(appName, ignoreCase = true)

    /**
     * 会话的稳定身份：应用 + uid + 用户 + 会话名。
     *
     * uid 用来区分「应用分身」：分身与主应用包名相同，只有 uid 不同，
     * 少了它两个空间里的同名联系人会互相顶掉。
     */
    fun keyOf(pkg: String, uid: Int, user: Int, chat: String): String = "$pkg#$uid|$user|$chat"

    /**
     * 从 contentIntent 的 data uri 里判断「这条能不能直接进会话」。
     *
     * 三个应用的通知都带 data uri，但同一应用里既有会话（`mqq://im/chat?...`、
     * `weixin://...`）也有「打开朋友圈 / 打开小程序 / 打开网页」这类。这里只放行
     * 明显是会话的，其余当作打不开会话 —— 点下去退化成启动应用，至少不会跳错页面。
     */
    fun chatUriOf(raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        val uri = raw.trim()
        if (uri.isEmpty() || uri.length > MAX_URI_LENGTH) return null
        val lower = uri.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return null
        val looksLikeChat =
            CHAT_URI_HINTS.any { lower.contains(it) } &&
                NON_CHAT_URI_HINTS.none { lower.contains(it) }
        return if (looksLikeChat) uri else null
    }

    /**
     * 把一条塞进列表：过期先清，同 key 覆盖（时间更新），再按时间倒序、截断。
     *
     * 用 key 而不是「名字」去重：同一个名字在不同应用、不同分身里是不同会话；
     * 反过来同一个会话改名了也应该覆盖旧条目，所以 key 用应用 + 用户 + 会话标识。
     */
    fun record(
        existing: List<RecentContact>,
        contact: RecentContact,
        nowMs: Long = contact.timeMs,
    ): List<RecentContact> {
        if (contact.pkg.isEmpty() || contact.chat.isEmpty()) return existing
        val kept = existing.filter { it.timeMs >= nowMs - RETENTION_MS }
        val merged = kept.filterNot { it.key == contact.key } + contact
        return merged.sortedByDescending { it.timeMs }.take(MAX_CONTACTS)
    }

    /** 给 UI 判断「要不要重画」：条目或顺序变了才算变。 */
    fun signature(contacts: List<RecentContact>): String =
        contacts.joinToString(";") { "${it.key}@${it.timeMs}" }

    /** 头像文件名：用 key 的稳定 hash，改名也能复用旧图。 */
    fun avatarName(contact: RecentContact): String = "avatar_" + stableHash(contact.key) + ".png"

    /** 会话名归一化：去掉尾部的未读数/括号后缀，用来认出「同一个会话」。 */
    fun normalizeChat(chat: String): String =
        chat
            .replace(Regex("\\(\\s*\\d+\\s*条?.*\\)$"), "")
            .replace(Regex("（\\s*\\d+\\s*条?.*）$"), "")
            .trim()

    /**
     * 从「聚合通知」正文里抽发送者。微信/企业微信在 title 恒为应用名时会把发送者写进正文：
     * 「张三发来 3 条消息」「张三给你发来 1 条新消息」「张三: 你好」。
     *
     * 顺序不能换：「发来 N 条」限定得最死，先试它；再退到通用的「名字：」。
     * 「你收到一条新消息」这类没有名字的文案抽不出东西，返回 null，由调用方退回应用名。
     */
    fun senderFromText(body: String): String? =
        SENDER_PATTERNS.firstNotNullOfOrNull { it.find(body)?.groupValues?.getOrNull(1) }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun sanitize(value: String?, maxLength: Int): String {
        if (value.isNullOrEmpty()) return ""
        val builder = StringBuilder(value.length.coerceAtMost(maxLength))
        for (char in value) {
            if (builder.length >= maxLength) break
            builder.append(if (char < ' ') ' ' else char)
        }
        return builder.toString().trim()
    }

    fun encode(contacts: List<RecentContact>): String =
        contacts.joinToString(LINE_SEPARATOR) { contact ->
            listOf(
                contact.timeMs.toString(),
                contact.pkg,
                contact.uid.toString(),
                contact.user.toString(),
                contact.chat,
                contact.name,
                contact.text,
                contact.uri,
            ).joinToString(FIELD_SEPARATOR.toString())
        }

    fun decode(raw: String?): List<RecentContact> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(LINE_SEPARATOR).mapNotNull(::decodeLine).take(MAX_CONTACTS)
    }

    private fun decodeLine(line: String): RecentContact? {
        if (line.isEmpty()) return null
        val fields = line.split(FIELD_SEPARATOR)
        // 老版本（没有 uid 维度）是 7 段，升级后仍要能读：uid 补 0。
        if (fields.size != FIELD_COUNT && fields.size != FIELD_COUNT - 1) return null
        val timeMs = fields[0].toLongOrNull() ?: return null
        if (timeMs <= 0) return null
        val pkg = fields[1]
        // 这里只做结构校验：应用范围改成可配之后，内置清单之外的应用也要能读回来，
        // 是否认识这个包由 RecentContactsStore 按配置过滤。
        if (pkg.isEmpty() || !pkg.contains('.')) return null
        val hasUid = fields.size == FIELD_COUNT
        val uid = if (hasUid) fields[2].toIntOrNull() ?: return null else 0
        val offset = if (hasUid) 1 else 0
        val user = fields[2 + offset].toIntOrNull() ?: return null
        val chat = fields[3 + offset]
        if (chat.isEmpty()) return null
        return RecentContact(
            timeMs = timeMs,
            pkg = pkg,
            uid = uid,
            user = user,
            chat = chat,
            name = fields[4 + offset],
            text = fields[5 + offset],
            uri = fields[6 + offset],
        )
    }

    /** FNV-1a：只需要稳定，不需要安全，避免为了一个文件名引入依赖。 */
    private fun stableHash(value: String): String {
        var hash = 0x811C9DC5u
        for (char in value) {
            hash = (hash xor char.code.toUInt()) * 0x01000193u
        }
        return hash.toString(16)
    }

    private val SENDER_PATTERNS =
        listOf(
            Regex("^(.{1,24}?)(?:给你)?发来\\s*\\d+\\s*条(?:新)?消息"),
            Regex("^(.{1,24}?)[:：]"),
        )

    private val CHAT_URI_HINTS =
        listOf("chat", "conversation", "session", "talk", "im/", "msg")

    private val NON_CHAT_URI_HINTS =
        listOf("webview", "sns", "moments", "miniprogram", "mini_program", "article", "video")
}
