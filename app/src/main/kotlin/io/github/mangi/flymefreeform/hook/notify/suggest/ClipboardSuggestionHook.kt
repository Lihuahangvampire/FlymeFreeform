/*
 * FlymeFreeform — 剪贴板建议的来源侧钩子（P3-C7b）。
 *
 * Android 10 起应用读剪贴板受焦点限制，能让「用户刚复制了什么」这件事可靠成立的只有
 * system_server。因此在这里挂 `ClipboardService` 的写入方法，把分类后的**一小段**文本
 * 广播给 SystemUI（气泡画在那边）。只发短载荷，不发整段剪贴板。
 *
 * 目标方法不按固定签名写死：ColorOS 把 AIDL 实现挪进 `ClipboardService$ClipboardImpl`，
 * 本体可能只剩 Internal 系列方法。做法是「外层类 + 嵌套类」全量扫一遍，挑
 * 「第一个参数是 ClipData 且名字像写入」的方法全部挂上，命中几个算几个。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.suggest

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method

internal class ClipboardSuggestionHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    /** 同一条内容短时间内会被多个写入路径各调一次（复制一次可能走 2–3 个方法）。 */
    private var lastSignature: String? = null
    private var lastAt = 0L

    /** system_server 没有现成 Context，`ActivityThread#getSystemContext` 是稳定来源。 */
    private var cachedContext: Context? = null

    fun install(classLoader: ClassLoader) {
        val outer =
            SERVICE_CLASSES.firstNotNullOfOrNull { name ->
                runCatching { Class.forName(name, false, classLoader) }.getOrNull()
            }
        if (outer == null) {
            logger(Log.INFO, "CLIPBOARD_CLASS_MISSING", null)
            return
        }
        val classes = (listOf(outer) + outer.declaredClasses.toList()).distinct()
        val methods = classes.flatMap { it.declaredMethods.toList() }
        val named = methods.filter { isWrite(it, requireNameHint = true) }
        val candidates = named.ifEmpty { methods.filter { isWrite(it, requireNameHint = false) } }
        var count = 0
        for (method in candidates) {
            method.isAccessible = true
            runCatching {
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.clipboard." + method.name + "." + method.parameterCount)
                    .intercept { chain ->
                        val result = chain.proceed()
                        runCatching {
                            (chain.args.firstOrNull() as? ClipData)?.let { onClip(it) }
                        }.onFailure { logger(Log.WARN, "CLIPBOARD_INTERCEPT_FAILED", it) }
                        result
                    }
                count++
            }.onFailure { logger(Log.WARN, "CLIPBOARD_HOOK_FAILED_" + method.name, it) }
        }
        logger(Log.INFO, if (count > 0) "CLIPBOARD_HOOKS_$count" else "CLIPBOARD_HOOKS_NONE", null)
        // 一个都没挂上时把候选签名打出来：类名 + 方法名 + 参数就足够定位版本差异，
        // 不必再让用户重新抓一次 dump。
        if (count == 0) {
            methods.take(MAX_DIAGNOSTIC_METHODS).forEachIndexed { index, m ->
                logger(
                    Log.INFO,
                    "CLIPBOARD_CAND_" + index + "_" + m.declaringClass.simpleName + "_" +
                        m.name + "_" + m.parameterTypes.joinToString(",") { it.simpleName },
                    null,
                )
            }
        }
    }

    /** 第一个参数是剪贴板数据、且方法名像「写入」。 */
    private fun isWrite(method: Method, requireNameHint: Boolean): Boolean {
        val parameters = method.parameterTypes
        if (parameters.isEmpty()) return false
        if (!ClipData::class.java.isAssignableFrom(parameters[0])) return false
        val lower = method.name.lowercase()
        return if (requireNameHint) {
            lower.contains("setprimary")
        } else {
            lower.contains("set") || lower.contains("write")
        }
    }

    private fun onClip(clip: ClipData) {
        if (!configuration.snapshot.acceptsSuggestion(io.github.mangi.flymefreeform.config.SuggestionKind.CLIPBOARD)) {
            return
        }
        if (clip.itemCount == 0) return
        val context = systemContext() ?: return
        val text =
            runCatching { clip.getItemAt(0).coerceToText(context)?.toString() }
                .getOrNull()
                ?.trim()
                .orEmpty()
        if (text.isEmpty()) return
        val results = ClipboardClassifier.classifyAll(text)
        if (results.isEmpty()) return
        val signature = results.joinToString(";") { it.kind.toString() + "=" + it.value }
        val now = SystemClock.elapsedRealtime()
        if (signature == lastSignature && now - lastAt < DEDUPE_INTERVAL_MS) return
        lastSignature = signature
        lastAt = now
        val payload = text.take(ClipboardSuggestionProtocol.MAX_TEXT_LENGTH)
        val intent =
            Intent(ClipboardSuggestionProtocol.ACTION)
                .setPackage(ClipboardSuggestionProtocol.TARGET_PACKAGE)
                .putExtra(ClipboardSuggestionProtocol.EXTRA_TEXT, payload)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        runCatching { context.sendBroadcast(intent) }
            .onFailure { logger(Log.WARN, "CLIPBOARD_SEND_FAILED", it) }
        logger(Log.INFO, "CLIPBOARD_SENT_" + results.size, null)
    }

    private fun systemContext(): Context? {
        cachedContext?.let { return it }
        val context =
            runCatching {
                val threadClass = Class.forName("android.app.ActivityThread")
                val thread = threadClass.getDeclaredMethod("currentActivityThread").invoke(null)
                    ?: return null
                threadClass.getDeclaredMethod("getSystemContext").invoke(thread) as? Context
            }.getOrNull()
        cachedContext = context
        return context
    }

    private companion object {
        /** AOSP 一直是这个类；ColorOS 把实现放进内部类，展开后一并成为候选。 */
        val SERVICE_CLASSES =
            listOf(
                "com.android.server.clipboard.ClipboardService",
                "com.oplus.server.clipboard.ClipboardService",
            )
        const val MAX_DIAGNOSTIC_METHODS = 40
        const val DEDUPE_INTERVAL_MS = 3_000L
    }
}
