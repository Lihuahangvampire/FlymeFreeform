/*
 * FlymeFreeform — 通知域：最近会话的采集与落盘（P4-17 第一步，跑在 SystemUI 进程）。
 *
 * 复用通知管线那一个监听（[io.github.mangi.flymefreeform.hook.notify.NotifyTickerInstaller]
 * 里 onNotificationPosted 的分发点），不额外常驻 NotificationListenerService ——
 * 那会多一个前台服务、多一步授权，且拿不到「已经挂着的历史通知」。
 *
 * 只读不写别人的东西：通知内容只用来做「哪个会话最近说了什么」，头像落成本进程私有目录的
 * png，删掉文件等于清空，不影响任何系统数据。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import java.io.File
import java.util.concurrent.Executors

internal class RecentContactsStore(
    private val context: Context,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->

        Thread(runnable, "flymefreeform-contacts").apply { isDaemon = true }
    }

    private val payloadFactory = NotifyPayloadFactory(context)
    private val avatarDir = File(context.filesDir, "contact_avatars")
    private val storeFile = File(context.filesDir, "recent_contacts_v1.txt")

    /** 只在主线程读；写盘在 executor 上，写完把新列表换进来。 */
    @Volatile
    private var contacts: List<RecentContact> = emptyList()

    /**
     * 会话 → 通知自带的 PendingIntent。
     *
     * 这是「点头像直接进那个会话」的关键：真机上两个应用都不肯把 contentIntent 里的
     * Intent 交出来（`PendingIntent#getIntent` 拿不到、`mIntent` 字段是 null，
     * 因为那是别人创建的 immutable PI），但**直接 send 这个 PI 就等于点这条通知**，
     * 落到的正是那个会话。所以 uri 只当补充，真正的跳转靠这里。
     *
     * 只存在内存里：SystemUI 一重启就没了，下一条通知会重新灌进来 —— 相比把 PI 序列化
     * 到处传，这个代价可以接受。
     */
    private val pendingByKey = HashMap<String, PendingIntent>()

    /** 通知里那条「浮窗回复」action 的 PendingIntent（由 SystemUI 自己创建）。 */
    private val replyByKey = HashMap<String, PendingIntent>()

    /** SystemUI 的通知监听实例；只在内存里，用来在点击时回到「现有通知」里找 PI。 */
    @Volatile
    private var listener: Any? = null

    /** 有新会话进来时喊一声，联系人条据此刷新头像（不必等小窗再动一次）。 */
    @Volatile
    var onChanged: (() -> Unit)? = null

    private var seenCount = 0
    private var postSamples = 0
    private var actionNotes = 0
    /** 认哪些聊天应用：默认内置清单，用户配了就以配置为准（见 [applyPackages]）。 */
    private var allowedPackages: Set<String> = RecentContacts.CHAT_PACKAGES

    private var extrasNotes = 0
    private var uriSamples = 0
    private var targetSamples = 0
    private var resolveSamples = 0
    /** 会话名认不出来时打几条原始 extras 样本，用来补规则（只打前几条，不刷日志）。 */
    private var genericSamples = 0

    fun install() {
        contacts = runCatching { RecentContacts.decode(storeFile.takeIf { it.isFile }?.readText()) }
            .getOrElse { emptyList() }
            .filter { it.pkg in allowedPackages }
        instance = this
        runCatching { onChanged?.invoke() }
        log(Log.INFO, "CONTACT_BAR_STORE_INSTALLED_n" + contacts.size, null)
    }

    /**
     * 应用范围（p4.17）：用户没配时用内置聊天应用清单，配了就以配置为准。
     *
     * 配置里可能包含内置清单之外的应用（比如某个小众 IM），所以这里不再拿 CHAT_PACKAGES 过滤。
     */
    fun applyPackages(packages: List<String>) {
        allowedPackages = if (packages.isEmpty()) RecentContacts.CHAT_PACKAGES else packages.toSet()
        val kept = contacts.filter { it.pkg in allowedPackages }
        if (kept.size != contacts.size) {
            contacts = kept
            runCatching { writeNow(kept) }
            runCatching { onChanged?.invoke() }
        }
        log(Log.INFO, "CONTACT_BAR_ALLOWED_n" + allowedPackages.size, null)
    }

    fun snapshot(): List<RecentContact> = contacts

    /**
     * 这个应用下「点得动」的会话：内存里有 PI，或者现有通知里还能找回来。
     *
     * 已经从通知栏消失的旧会话不再上头像 —— 否则点下去只能干巴巴拉起应用，
     * 给人的反馈是「这个按钮坏了」。
     */
    fun liveFor(pkg: String): List<RecentContact> =
        contacts.filter { it.pkg == pkg }.filter { contact ->
            resolveFromActive(contact) != null
        }

    /**
     * 跨应用聚合：所有聊天应用里「点得动」的最近会话，按时间新到旧排。
     *
     * 这是条子真正的用处 —— 不区分 QQ/微信/TIM，把最近有消息的会话合成一排气泡，
     * 一次点进任意一个，省掉「回桌面 → 找应用 → 翻会话列表」那一串。
     */
    /** 条子收起来（退出小窗形态）时清空：下一轮小窗只认这一轮收到的通知。 */
    fun clearAll() {
        contacts = emptyList()
        pendingByKey.clear()
        replyByKey.clear()
        runCatching { storeFile.delete() }
        runCatching { onChanged?.invoke() }
    }

    /**
     * 本轮的起点（毫秒）。小窗每次打开重设一次：只展示这一轮里到达的会话，
     * 窗口关掉就清空，不再靠固定时间窗兜。
     */
    private var sessionStartMs = -1L
    private val sessionGraceMs = 120_000L

    /** 小窗刚打开：开新一轮，带上打开前一分钟内的消息（避免刚发完就开窗看不到）。 */
    fun beginSession() {
        sessionStartMs = System.currentTimeMillis() - sessionGraceMs
    }

    /** 小窗关闭：本轮结束，旧会话不再展示。 */
    fun endSession() {
        sessionStartMs = 0L
    }

    fun liveAll(limit: Int): List<RecentContact> {
        // 就一条规则：本轮（小窗打开之后）收到的会话，按联系人去重，最新的排前面。
        // 不再叠加“活跃通知匹配 / 应用名兜底剔除 / 名字前缀合并”这些层层过滤 ——
        // 它们互相打架，出现过「第二条消息一来气泡全消失」。
        if (sessionStartMs <= 0L) return emptyList()
        return contacts
            .asReversed()
            .distinctBy { it.pkg + "#" + it.uid + "|" + RecentContacts.normalizeChat(it.chat) }
            .filter { it.timeMs >= sessionStartMs }
            .take(limit)
    }

    /** 应用显示名，用来识别「以应用名当会话名」的兜底条目。 */
    private fun appLabel(pkg: String): String =
        runCatching {
            RecentContacts.normalizeChat(
                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString(),
            )
        }.getOrDefault("")

    fun onConnected(alive: List<StatusBarNotification>) {
        // 进程晚于通知到达时才连上：补扫一遍历史，联系人条开机后立刻就有内容。
        alive.forEach(::onPosted)
    }

    fun onPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (postSamples < 200) {
            postSamples++
            log(Log.INFO, "CONTACT_BAR_POST_" + pkg + "_wanted" + (pkg in allowedPackages), null)
        }
        if (pkg !in allowedPackages) return
        val notification = sbn.notification ?: return
        noteActions(pkg, notification)
        noteExtras(pkg, notification)
        runCatching { collect(sbn, pkg, notification, sbn.userId, sbn.uid) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_COLLECT_FAILED", it) }
    }

    /**
     * 探针：把通知里的 action 结构打出来（一次性，抓样本用）。
     *
     * 目标是找到 ColorOS 的「浮窗回复」action —— 它带 RemoteInput，send 之后由系统直接把
     * 对应会话拉成小窗，既不弹分身选择器，也能落到具体会话。
     */
    /**
     * 记住这条通知的「浮窗回复」action。
     *
     * ColorOS 把「浮窗回复」做成一个由 SystemUI 创建的 PendingIntent（标题「浮窗回复」、
     * creatorPackage=com.android.systemui）。send 它等价于点通知上的浮窗回复：系统自己拉起
     * 目标会话的小窗，既不会弹分身选择器，也不会退化成全屏主页。
     */
    private fun rememberReplyAction(pkg: String, uid: Int, userId: Int, notification: Notification) {
        val action =
            notification.actions?.firstOrNull { item ->
                val title = item.title?.toString().orEmpty()
                title.contains("浮窗") || title.contains("回复") ||
                    runCatching { item.actionIntent?.creatorPackage }.getOrNull() == "com.android.systemui"
            }?.actionIntent ?: return
        val chat = notification.extras?.getCharSequence("android.conversationTitle")?.toString()
            ?: notification.extras?.getCharSequence("android.title")?.toString().orEmpty()
        replyByKey[RecentContacts.keyOf(pkg, uid, userId, RecentContacts.normalizeChat(chat))] = action
        if (replyByKey.size > 64) replyByKey.keys.take(replyByKey.size - 64).forEach { replyByKey.remove(it) }
    }

    /** 某条会话的「浮窗回复」action；没有就是 null。 */
    fun replyAction(contact: RecentContact): PendingIntent? =
        replyByKey[RecentContacts.keyOf(contact.pkg, contact.uid, contact.user, contact.chat)]

    /** 探针：dump 通知 extras 的键值，用来找微信把“哪个会话”藏在哪个键里。 */
    private fun noteExtras(pkg: String, notification: Notification) {
        if (extrasNotes >= 12) return
        extrasNotes++
        val bundle = notification.extras ?: return
        val parts = ArrayList<String>()
        if (bundle.containsKey(Notification.EXTRA_MESSAGES)) {
            val messages = bundle.getParcelableArray(Notification.EXTRA_MESSAGES)
            parts.add("messages=" + (messages?.size ?: 0))
        }
        for (key in bundle.keySet()) {
            val value =
                runCatching {
                    when (val raw = bundle.get(key)) {
                        null -> ""
                        is CharSequence -> raw.toString()
                        else -> raw.toString()
                    }
                }.getOrDefault("")
            if (value.isEmpty()) continue
            if (key == Notification.EXTRA_MESSAGES || key == Notification.EXTRA_LARGE_ICON) continue
            parts.add(key.replace("android.", "") + "=" + value.take(28))
        }
        log(Log.INFO, "CONTACT_BAR_EXTRAS_" + pkg + "_" + parts.joinToString(" | "), null)
    }

    private fun noteActions(pkg: String, notification: Notification) {
        if (actionNotes >= 20) return
        actionNotes++
        val actions = notification.actions ?: emptyArray()
        val summary =
            actions.mapIndexed { index, action ->
                val hasRemote =
                    runCatching {
                        action.remoteInputs?.isNotEmpty() == true
                    }.getOrDefault(false)
                val target =
                    runCatching { action.actionIntent?.creatorPackage ?: "" }.getOrDefault("")
                index.toString() + ":" + (action.title?.toString() ?: "") + "/ri" + hasRemote + "/" + target
            }.joinToString(" | ")
        log(
            Log.INFO,
            "CONTACT_BAR_ACTIONS_" + pkg + "_n" + actions.size + "_" + summary,
            null,
        )
    }

    /** 头像文件；没有就是 null（UI 退化成纯色底 + 名字首字）。 */
    fun avatarFile(contact: RecentContact): File? =
        File(avatarDir, RecentContacts.avatarName(contact)).takeIf { it.isFile }

    /**
     * 点一下头像要做的事：优先 send 那条通知自己的 PendingIntent（等于点通知，正好进那个会话）；
     * 没有就返回 null，由 UI 退化成「启动应用」。
     *
     * 内存里没有 PI 很常见（SystemUI 刚重启、那条通知是之前就挂着的）：这时现去问一遍
     * SystemUI 的通知监听「现在还活着哪些通知」，按包名 + 会话名对上再把 PI 捞出来。
     */
    fun openTarget(contact: RecentContact): PendingIntent? {
        pendingByKey[contact.key]?.let { return it }
        val resolved = resolveFromActive(contact) ?: run {
            log(Log.INFO, "CONTACT_BAR_TARGET_RESOLVE_none", null)
            return null
        }
        pendingByKey[contact.key] = resolved
        log(Log.INFO, "CONTACT_BAR_TARGET_RESOLVE_ok", null)
        return resolved
    }

    /**
     * 这个会话已经点开看过了，从条子上摘掉。
     *
     * 点开 = 那条通知已经被消费，留着只会让用户重复点进同一个会话；
     * 下一次这个会话再来新消息会重新 record 进来。
     */
    fun markOpened(contact: RecentContact) {
        pendingByKey.remove(contact.key)
        val left = contacts.filterNot { it.key == contact.key }
        if (left.size == contacts.size) return
        contacts = left
        runCatching { writeNow(left) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_WRITE_FAILED", it) }
        log(Log.INFO, "CONTACT_BAR_OPENED_DROP_" + contact.chat + "_n" + left.size, null)
        runCatching { onChanged?.invoke() }
    }

    /** 让采集端把 SystemUI 的通知监听递进来，点的时候好在「现有通知」里找回 PI。 */
    fun attachListener(target: Any?) {
        listener = target
        log(
            Log.INFO,
            "CONTACT_BAR_LISTENER_" + (target?.javaClass?.name ?: "none"),
            null,
        )
    }

    private fun resolveFromActive(contact: RecentContact): PendingIntent? {
        val target = listener ?: run {
            noteResolve("NO_LISTENER")
            return null
        }
        val active =
            runCatching {
                var type: Class<*>? = target.javaClass
                var method: java.lang.reflect.Method? = null
                while (type != null && method == null) {
                    method = type.declaredMethods.firstOrNull {
                        it.name == "getActiveNotifications" && it.parameterCount == 0
                    }
                    type = type.superclass
                }
                val found = method ?: return@runCatching null
                found.isAccessible = true
                (found.invoke(target) as? Array<*>)?.mapNotNull { it as? StatusBarNotification }
            }.getOrNull() ?: run {
                noteResolve("NO_ACTIVE")
                return null
            }
        if (active.isEmpty()) {
            noteResolve("EMPTY")
            return null
        }
        val hit =
            active.firstOrNull { sbn ->
                if (sbn.packageName != contact.pkg) return@firstOrNull false
                // 分身的包名和主应用一样，必须再比 uid，否则会把分身的气泡指向主应用。
                if (contact.uid != 0 && sbn.uid != contact.uid) return@firstOrNull false
                val title = runCatching { payloadFactory.build(sbn).title }.getOrNull()
                RecentContacts.sanitize(title, RecentContacts.MAX_NAME_LENGTH) == contact.chat
            }
                // 会话名对不上（应用改写了标题、聚合通知换了措辞）时，退到「这个应用最新那条通知」，
                // 聊天应用的 contentIntent 基本都是「打开最近会话」，命中率很高。
                ?: active
                    .filter {
                        it.packageName == contact.pkg && (contact.uid == 0 || it.uid == contact.uid)
                    }
                    .maxByOrNull { it.postTime }
                ?: run {
                    noteResolve("NO_PKG_MATCH_n" + active.size + "_" + contact.pkg)
                    return null
                }
        noteResolve("HIT_n" + active.size + "_" + hit.packageName)
        return hit.notification?.contentIntent
    }

    private fun noteResolve(state: String) {
        if (resolveSamples >= 8) return
        resolveSamples++
        log(Log.INFO, "CONTACT_BAR_RESOLVE_" + state, null)
    }

    private fun collect(
        sbn: StatusBarNotification,
        pkg: String,
        notification: Notification,
        user: Int,
        uid: Int,
    ) {
        val payload = payloadFactory.build(sbn)
        // 微信单聊常常把 title 写成「微信」，真正的会话名在 conversationTitle 里；
        // 先看这个字段，拿不到再退回 title。
        val conversation =
            runCatching { notification.extras?.getCharSequence("android.conversationTitle")?.toString() }
                .getOrNull()
                ?.let { RecentContacts.sanitize(it, RecentContacts.MAX_NAME_LENGTH) }
                .orEmpty()
        // 微信聚合通知（title 恒为「微信」）会把「谁发的」写在正文里：「张三发来 3 条消息」。
        // 真机 extras 里既没有 conversationTitle 也没有 MessagingStyle，这是唯一能拿到会话名的线索。
        val fromText =
            RecentContacts.senderFromText(payload.body.orEmpty())
                ?.let { RecentContacts.sanitize(it, RecentContacts.MAX_NAME_LENGTH) }
                .orEmpty()
        // 有 MessagingStyle 的应用（QQ、Telegram、短信）发送者就在 messages 里，
        // 不用再拿正文去猜措辞 —— 微信个别文案抽不出来就是漏了这一层。
        val fromSender =
            runCatching {
                notification.extras
                    ?.getParcelableArray("android.messages")
                    ?.let { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                    ?.lastOrNull()
                    ?.senderPerson
                    ?.name
                    ?.toString()
            }.getOrNull()
                ?.let { RecentContacts.sanitize(it, RecentContacts.MAX_NAME_LENGTH) }
                .orEmpty()
        val rawTitle = RecentContacts.sanitize(payload.title, RecentContacts.MAX_NAME_LENGTH)
        // 标题本身就是会话名的（QQ 群 `Test2` + 正文 `vampire: 2`、QQ 单聊 `vampire` + 正文 `1`），
        // 必须优先用标题。否则正文里的「发送者: 内容」会被误当成会话名，把同名的单聊顶掉。
        // 只有标题是应用名（微信聚合通知恒为「微信」）时，才退到正文里解析发送者。
        val title =
            if (conversation.isNotEmpty() && !RecentContacts.isGenericName(conversation, payload.appName)) {
                conversation
            } else if (!RecentContacts.isGenericName(rawTitle, payload.appName)) {
                rawTitle
            } else if (fromSender.isNotEmpty() && !RecentContacts.isGenericName(fromSender, payload.appName)) {
                fromSender
            } else if (fromText.isNotEmpty()) {
                fromText
            } else {
                rawTitle
            }
        val text = RecentContacts.sanitize(payload.body, RecentContacts.MAX_TEXT_LENGTH)
        // 会话名就是应用名的那种（微信聚合通知、没开会话名的单聊）：定位不到具体会话，
        // 但用户明确要求「至少让它弹出来」—— 用应用名当会话名先入库，点了退化成打开应用。
        val generic = RecentContacts.isGenericName(title, payload.appName)
        if (generic) {
            log(Log.INFO, "CONTACT_BAR_GENERIC_" + pkg + "_" + title, null)
            // 还是认不出会话时留一条原始样本（键名 + 正文前 40 字），下次遇到新措辞照它补规则。
            if (genericSamples < 4) {
                genericSamples++
                val keys = runCatching { notification.extras?.keySet()?.joinToString(",") }
                    .getOrNull().orEmpty()
                log(Log.INFO, "CONTACT_BAR_GENERIC_SAMPLE_" + pkg + "_keys=" + keys + "_txt=" + text.take(40), null)
            }
        }
        val uri = RecentContacts.chatUriOf(intentOf(notification.contentIntent)?.dataString).orEmpty()
        // 已经能认出这个应用的具体会话时，就别再挂一个「应用图标」兜底气泡 ——
        // 真机上 QQ 两条会话旁边多出一个 QQ 图标气泡就是这么来的。
        if (generic) {
            val appChat = RecentContacts.sanitize(payload.appName, RecentContacts.MAX_CHAT_LENGTH)
            val hasSpecific = contacts.any {
                it.pkg == pkg && it.uid == uid && RecentContacts.normalizeChat(it.chat) != appChat
            }
            if (hasSpecific) {
                log(Log.INFO, "CONTACT_BAR_GENERIC_SKIP_" + pkg, null)
                return
            }
        }
        // 存进库的会话名去掉尾部「(2条新消息)」「（12）」这类后缀：同一会话换个未读数就
        // 换了名字，key 会跟着变，于是同一个联系人被记成两条（真机：Test1 / Test1(2条新消息)）。
        val chat =
            RecentContacts.normalizeChat(
                if (generic) {
                    RecentContacts.sanitize(payload.appName.ifEmpty { title }, RecentContacts.MAX_CHAT_LENGTH)
                } else {
                    RecentContacts.sanitize(title, RecentContacts.MAX_CHAT_LENGTH)
                },
            )
        val contact =
            RecentContact(
                timeMs = System.currentTimeMillis(),
                pkg = pkg,
                uid = uid,
                user = user,
                chat = chat,
                name = title,
                text = text,
                uri = uri,
            )
        val next = RecentContacts.record(contacts, contact)
        contacts = next
        runCatching { onChanged?.invoke() }
        notification.contentIntent?.let { pendingByKey[contact.key] = it }
        if (targetSamples < 8) {
            targetSamples++
            log(Log.INFO, "CONTACT_BAR_TARGET_" + (if (pendingByKey[contact.key] != null) "ok" else "none") + "_n" + targetSamples, null)
        }
        seenCount++
        if (seenCount <= 10) {
            log(Log.INFO, "CONTACT_BAR_SEEN_n$seenCount" + "_" + pkg, null)
        }
        // uri 有没有拿对是「点了能不能直接进会话」的另一半（PI 拿得到就不用它），先打样本。
        if (uriSamples < 8) {
            uriSamples++
            val state = if (uri.isEmpty()) "none" else "ok"
            log(Log.INFO, "CONTACT_BAR_URI_" + state + "_n" + uriSamples, null)
        }
        saveAvatar(contact, notification)
        executor.execute { runCatching { writeNow(next) } }
    }

    private fun saveAvatar(contact: RecentContact, notification: Notification) {
        // 只认通知自带的大图标（聊天软件给的联系人头像）。没有就干脆不存 —— 退到 smallIcon
        // 会把应用的 logo 当成这个人头像，显示出来就是「微信图标气泡」，反而误导。
        val icon = runCatching { notification.getLargeIcon() }.getOrNull() ?: return
        val bitmap =
            runCatching {
                val size = AVATAR_PX
                val drawable = icon.loadDrawable(context) ?: return@runCatching null
                val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(square)
                drawable.setBounds(0, 0, size, size)
                drawable.draw(canvas)
                circle(square)
            }.getOrNull() ?: return
        runCatching {
            if (!avatarDir.isDirectory) avatarDir.mkdirs()
            val file = File(avatarDir, RecentContacts.avatarName(contact))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }.onFailure { log(Log.WARN, "CONTACT_BAR_AVATAR_FAILED", it) }
    }

    private fun circle(source: Bitmap): Bitmap {
        val size = source.width.coerceAtMost(source.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawARGB(0, 0, 0, 0)
        paint.color = -0x1
        canvas.drawOval(rect, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, 0f, 0f, paint)
        paint.xfermode = null
        return output
    }

    private fun writeNow(list: List<RecentContact>) {
        storeFile.writeText(RecentContacts.encode(list))
    }

    /**
     * 拿 contentIntent 里的原始 Intent。
     *
     * PendingIntent 不公开它的 Intent；`mIntent` 字段在「别人创建、我拿到」时为 null，
     * 所以先试隐藏方法 `getIntent()`（SystemUI 是系统应用，不受隐藏 API 限制），
     * 再退到字段。都拿不到就算没有 uri —— 点击退化成启动应用。
     */
    private fun intentOf(pending: PendingIntent?): Intent? {
        if (pending == null) return null
        runCatching {
            val method = PendingIntent::class.java.getDeclaredMethod("getIntent")
            method.isAccessible = true
            (method.invoke(pending) as? Intent)?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return null
        runCatching {
            val field = PendingIntent::class.java.getDeclaredField("mIntent")
            field.isAccessible = true
            return field.get(pending) as? Intent
        }
        return null
    }

    companion object {
        /** 头像边长：小窗底边挂 6 个也只占一小条，144px 在 3x 屏上足够清。 */
        private const val AVATAR_PX = 144

        /** 联系人条的宿主只拿得到这一个实例（同一进程内），不额外传引用。 */
        @Volatile
        internal var instance: RecentContactsStore? = null
    }
}
