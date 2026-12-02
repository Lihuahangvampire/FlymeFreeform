package io.github.mangi.flymefreeform.diagnostics

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * @author bomo 日志中心：模块自己（App 进程）的诊断记录，滚动写盘、可整份导出。
 *
 * ## 为什么不抓 logcat
 *
 * Android 4.1 起普通应用只读得到**自己 uid** 的日志。模块真正干活的两个进程是
 * system_server 与 SystemUI（system uid），它们在 logcat 里对我们是不可见的 —— 抓到的只有本进程，
 * 那还不如自己写。所以这里只记「模块前台自己知道的事」：框架连接、配置落盘与下发、恢复、更新检查。
 * 系统进程里的细节仍然只能在 LSPosed 面板的模块日志里看，页面文案把这一点讲清楚。
 *
 * ## 8MB 怎么算
 *
 * 两段滚动文件，各 4MiB。写满当前文件就把它挤成 `.1`（旧 `.1` 直接丢弃），再开新文件，
 * 所以总量永远 ≤ 8MiB —— 不需要后台清理，也不会因为用户长期不开设置页而把存储吃满。
 */
internal object DiagnosticsLog {

    private const val MAX_FILE_BYTES = 4L * 1024 * 1024L
    private const val FILE_NAME = "diagnostics.log"
    private const val ROTATED_NAME = "diagnostics.log.1"

    /** 单条明细与堆栈的上限：一条日志不该把整段 JSON / 堆栈灌进来。 */
    private const val MAX_DETAIL_CHARS = 800
    private const val MAX_STACK_LINES = 12

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile private var directory: File? = null

    /** Application 启动时调一次即可；重复调用没有副作用。 */
    fun init(context: Context) {
        if (directory != null) return
        val base = File(context.applicationContext.filesDir, "diagnostics")
        runCatching { base.mkdirs() }
        directory = base
    }

    fun info(code: String, detail: String? = null) = append("I", code, detail, null)

    fun warn(code: String, throwable: Throwable? = null, detail: String? = null) =
        append("W", code, detail, throwable)

    /**
     * 记一条。
     *
     * 不做异步队列：调用点都是低频操作（用户改一次设置、框架连上一次），同步写一行的开销远小于
     * 维护线程与队列的复杂度，也不会出现「刚点完就退出、日志丢了」。
     */
    fun append(level: String, code: String, detail: String? = null, throwable: Throwable? = null) {
        val dir = directory ?: return
        val line = buildString {
            append(timeFormat.format(Date()))
            append(' ')
            append(level)
            append(' ')
            append(code)
            detail?.let { clampDetail(it) }?.takeIf { it.isNotBlank() }?.let {
                append(' ')
                append(it)
            }
            if (throwable != null) {
                append('\n')
                append(formatStack(throwable))
            }
            append('\n')
        }
        synchronized(lock) {
            runCatching {
                val current = File(dir, FILE_NAME)
                if (shouldRotate(current.length())) rotate(dir)
                current.appendText(line, Charsets.UTF_8)
            }
        }
    }

    /** 当前文件是否该让位：达到 4MiB 就轮转，保证两段合计不超过 8MiB。 */
    internal fun shouldRotate(currentBytes: Long): Boolean = currentBytes >= MAX_FILE_BYTES

    /** 单条明细压成一行并截断，避免一条日志把整段 JSON 灌进来。 */
    internal fun clampDetail(detail: String): String =
        detail.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').take(MAX_DETAIL_CHARS)

    /** 堆栈只留前若干行：异常链尾部对定位帮助很小，却最容易把单条日志撑到几 KB。 */
    internal fun formatStack(throwable: Throwable): String {
        val writer = StringWriter()
        runCatching { throwable.printStackTrace(PrintWriter(writer)) }
        return writer.toString().trimEnd().lineSequence().take(MAX_STACK_LINES).joinToString("\n")
    }

    private fun rotate(dir: File) {
        val current = File(dir, FILE_NAME)
        val rotated = File(dir, ROTATED_NAME)
        if (rotated.exists()) rotated.delete()
        current.renameTo(rotated)
    }

    /** 已占用的字节数（两段合计）。 */
    fun totalBytes(): Long {
        val dir = directory ?: return 0
        return runCatching {
            File(dir, FILE_NAME).length() + File(dir, ROTATED_NAME).length()
        }.getOrDefault(0L)
    }

    /** 是否有内容可看 / 可导出。 */
    fun hasContent(): Boolean {
        val dir = directory ?: return false
        return runCatching { File(dir, FILE_NAME).length() > 0 || File(dir, ROTATED_NAME).length() > 0 }
            .getOrDefault(false)
    }

    /** 最近 [maxLines] 行（旧 → 新），供页面预览。 */
    fun tail(maxLines: Int): List<String> {
        val text = readAll(maxChars = TAIL_READ_CHARS) ?: return emptyList()
        return text.lineSequence().filter { it.isNotBlank() }.toList().takeLast(maxLines)
    }

    /** 整份日志文本（旧 → 新）；给导出用。 */
    fun fullText(): String = readAll(maxChars = Int.MAX_VALUE).orEmpty()

    fun clear() {
        val dir = directory ?: return
        synchronized(lock) {
            runCatching {
                File(dir, FILE_NAME).delete()
                File(dir, ROTATED_NAME).delete()
            }
        }
    }

    /**
     * 读两段文件拼起来。预览只读末尾 [maxChars] 个字符 —— 8MB 全读进内存只为了显示 200 行没有意义。
     */
    private fun readAll(maxChars: Int): String? {
        val dir = directory ?: return null
        return synchronized(lock) {
            runCatching {
                val parts = StringBuilder()
                listOf(ROTATED_NAME, FILE_NAME).forEach { name ->
                    val file = File(dir, name)
                    if (file.exists() && file.length() > 0) parts.append(file.readText(Charsets.UTF_8))
                }
                val text = parts.toString()
                if (text.length <= maxChars) text else text.takeLast(maxChars)
            }.getOrNull()
        }
    }

    /** 预览读取上限：约 4000 行，足够覆盖一次排查的窗口。 */
    private const val TAIL_READ_CHARS = 512 * 1024
}
