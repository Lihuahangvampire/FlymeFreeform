package io.github.mangi.flymefreeform.hook.notify

import android.app.Notification
import android.content.Context
import android.content.pm.ApplicationInfo
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Constructor
import java.util.concurrent.atomic.AtomicInteger

/**
 * @author bomo 屏蔽悬浮通知（P3-C2，通知域第二个功能）。
 *
 * Android 17 起 SystemUI 不再有 `NotificationInterruptStateProviderImpl#shouldHeadsUp`，
 * 悬浮横幅的裁决统一走 `VisualInterruptionDecisionProvider`：
 *
 * ```
 * makeAndLogHeadsUpDecision(NotificationEntry)   → Decision(shouldInterrupt, logReason)
 * makeUnloggedHeadsUpDecision(NotificationEntry) → Decision
 * ```
 *
 * 两个入口都要挂：前者是「记账」路径、后者是「只算不记」路径（协同判断、快判缓存会走它），
 * 只挂一个会出现「有时静音、有时又弹」。
 *
 * 返回的 [Decision] 是值为 `shouldInterrupt=false` 的 [Decision][DecisionImpl]
 * 反射构造出来的替身，不去改 SystemUI 的内部字段 —— 它只有两个不可变属性。
 */
internal class HeadsUpSilenceHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
    private val suppliedNotifBox: NotifBoxRecorder? = null,
) {

    /** 本模块是不是 Debug 版：只有 Debug 版才允许 `debug.flymefreeform.headsup` 自测口。 */
    private val debuggable: Boolean by lazy {
        runCatching {
            val flags =
                context.packageManager
                    .getApplicationInfo(MODULE_PACKAGE, 0)
                    .flags
            (flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }.getOrDefault(false)
    }

    private var silentDecision: Constructor<*>? = null

    /**
     * @author bomo 通知收纳箱：把「被我们按掉」的横幅记一份，事件型通知事后还能翻回来。
     * 惰性创建 —— 用户没开屏蔽悬浮通知时，这条路径压根不会被走到。
     */
    private val notifBox: NotifBoxRecorder by lazy {
        suppliedNotifBox ?: NotifBoxRecorder(context) { priority, code, throwable ->
            module.log(priority, TAG, code, throwable)
        }
    }

    /** 静音次数与「前几次打日志」的计数：只在桩位首次生效时留痕，避免每条通知刷一行。 */
    private val silencedCount = AtomicInteger()

    /** 裁决次数：用于「桩位到底有没有被调用」的诊断日志限流。 */
    private val decisionCount = AtomicInteger()

    /** 自测强制弹窗只留痕一次。 */
    private val forcedCount = AtomicInteger()

    /** 上一次记下的「屏蔽范围」，范围变化时打一行，供真机排查名单有没有传到 SystemUI。 */
    @Volatile private var lastScope: String? = null

    /**
     * 留痕：屏蔽范围变了才打一行 —— `HEADS_UP_SCOPE_all` / `HEADS_UP_SCOPE_listed<n>_<首个包名>`。
     *
     * 名单模式最难验的是「App 勾选的名单到底有没有到 SystemUI 这一侧」；这行日志一打，
     * 就不必去造一条来自目标应用的真实横幅通知。
     */
    private fun noteScope(snapshot: ModuleSettingsSnapshot) {
        val label =
            if (!snapshot.headsUpSilencedActive) {
                "inactive"
            } else if (!snapshot.headsUpOnlyListed) {
                "all"
            } else {
                "listed" + snapshot.headsUpSilencePackages.size + "_" +
                    snapshot.headsUpSilencePackages.firstOrNull().orEmpty()
            }
        if (label == lastScope) return
        lastScope = label
        module.log(Log.INFO, TAG, "HEADS_UP_SCOPE_" + label, null)
    }

    fun install(classLoader: ClassLoader) {
        val provider =
            runCatching {
                Class.forName(PROVIDER_CLASS, false, classLoader)
            }.getOrNull()
        if (provider == null) {
            module.log(Log.WARN, TAG, "HEADS_UP_PROVIDER_MISSING", null)
            return
        }
        silentDecision = findDecisionConstructor(classLoader)
        var count = 0
        for (name in DECISION_METHODS) {
            val method =
                provider.declaredMethods.firstOrNull {
                    it.name == name && it.parameterCount == 1
                } ?: continue
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.headsup." + name)
                .intercept { chain ->
                    val result = chain.proceed()
                    val entry = chain.args.firstOrNull()
                    val snapshot = configuration.snapshot
                    val active = snapshot.headsUpSilencedActive
                    noteScope(snapshot)
                    noteDecision(name, entry, result, active)
                    if (active) {
                        // 名单模式只拦表内应用；读不出包名时按「拦」处理，避免解析失败漏掉用户点名的应用。
                        if (entry == null || !isProtectedNotification(entry)) {
                            val pkg = packageOf(entry).takeIf { it != UNKNOWN_PACKAGE }
                            if (snapshot.shouldSilenceHeadsUp(pkg)) {
                                val silent = buildSilentDecision()
                                if (silent != null) {
                                    noteSilenced(name, entry, result)
                                    // 只有「系统本来要弹、被我们改成不弹」才收纳：原判就是 false
                                    // （重要级别不够、应用级横幅没开）时根本没有横幅被按掉，
                                    // 收进去等于凭空多出一条用户从没见过的记录。
                                    if (wasHeadsUp(result)) {
                                        val sbn =
                                            runCatching {
                                                (OemReflect.callNoArg(entry, "getSbn") as? StatusBarNotification)
                                            }.getOrNull()
                                        if (sbn != null) notifBox.record(sbn)
                                    }
                                    return@intercept silent
                                }
                            }
                        }
                        return@intercept result
                    }
                    forcedInterrupt() ?: result
                }
            count++
        }
        module.log(Log.INFO, TAG, "HEADS_UP_SILENCE_INSTALLED_n" + count, null)
        // 正常路径由 SystemUiHookInstaller 统一安装收纳箱记录器；单独构造时在这里兜底。
        if (count > 0 && suppliedNotifBox == null) notifBox.install()
    }

    /** 系统原判是不是「要弹横幅」；读不出来时按「不是」处理，宁可少收一条也不凭空记。 */
    private fun wasHeadsUp(decision: Any?): Boolean =
        OemReflect.readField(decision, "shouldInterrupt") == true

    /**
     * 静音决策对象：`DecisionImpl(false, 原因)`，构造器缓存复用。
     */
    private fun findDecisionConstructor(classLoader: ClassLoader): Constructor<*>? =
        runCatching {
            Class.forName(DECISION_IMPL_CLASS, false, classLoader)
                .getDeclaredConstructor(Boolean::class.javaPrimitiveType, String::class.java)
                .apply { isAccessible = true }
        }.getOrNull()

    private fun buildSilentDecision(): Any? =
        runCatching { silentDecision?.newInstance(false, REASON) }.getOrNull()

    /**
     * 留痕：前几条决策打一行日志，之后每 50 条打一行。
     *
     * `orig` 是系统原本的裁决，`active` 是模块总闸状态。真机上「横幅没弹」很难和其它原因
     * 区分开（重要级别不够、免打扰、应用级横幅没开都会挡），排障先看这一行就知道
     * 桩位有没有被调用、系统本来想不想弹。
     */
    private fun noteDecision(method: String, entry: Any?, original: Any?, active: Boolean) {
        val pkg = packageOf(entry)
        val index = decisionCount.incrementAndGet()
        // 自测包（仅 Debug 构建里的探针）永远打，方便逐条对照；其它包限流。
        if (index > 6 && index % 50 != 0 && pkg != PROBE_PACKAGE) return
        val line =
            "HEADS_UP_DECISION_n" + index + "_" + method +
                "_orig" + (OemReflect.readField(original, "shouldInterrupt") ?: "?") +
                "_active" + active + "_" + pkg
        module.log(Log.INFO, TAG, line, null)
    }

    /**
     * 仅 Debug：`setprop debug.flymefreeform.headsup force` 时把裁决强行改成「要弹」。
     *
     * 这不是产品功能，是自测手段。ColorOS 对「应用级横幅/重要程度」有额外门槛，
     * 常规探针在真机上拿不到 `shouldInterrupt=true`，无法证明「拦得住」；
     * 反过来强制 true、看横幅是否真的出现，就能证明这条裁决确实是横幅的闸门。
     * Release 构建里 [BuildConfig.DEBUG] 为 false，整段被优化掉。
     */
    private fun forcedInterrupt(): Any? {
        if (!debuggable) return null
        val mode = runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
                .invoke(null, "debug.flymefreeform.headsup", "") as String
        }.getOrNull()
        if (mode != "force") return null
        if (forcedCount.getAndIncrement() == 0) {
            module.log(Log.INFO, TAG, "HEADS_UP_FORCED_PROBE", null)
        }
        return runCatching {
            silentDecision?.newInstance(true, "flymefreeform_probe")
        }.getOrNull()
    }

    private fun packageOf(entry: Any?): String =
        runCatching { (OemReflect.callNoArg(entry, "getSbn") as? StatusBarNotification)?.packageName }
            .getOrNull() ?: UNKNOWN_PACKAGE

    private fun noteSilenced(method: String, entry: Any?, original: Any?) {
        val index = silencedCount.incrementAndGet()
        if (index > 3 && index % 50 != 0) return
        // 原判读出来只是诊断：`origTrue` 表示系统本来要弹，被我们改成了不弹。
        val line =
            "HEADS_UP_SILENCED_n" + index + "_" + method +
                "_orig" + (OemReflect.readField(original, "shouldInterrupt") ?: "?") +
                "_" + packageOf(entry)
        module.log(Log.INFO, TAG, line, null)
    }

    /**
     * 通话类通知照常弹出。
     *
     * 全部静音之后，来电只会剩下铃声与全屏来电界面，一旦用户在免打扰/耳机场景里
     * 依赖那条横幅就会「漏接」。这一条豁免是刻意留的。
     */
    private fun isProtectedNotification(entry: Any): Boolean {
        val sbn =
            runCatching { OemReflect.callNoArg(entry, "getSbn") as? StatusBarNotification }
                .getOrNull() ?: return false
        val notification: Notification = sbn.notification ?: return false
        return notification.category == Notification.CATEGORY_CALL
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val PROVIDER_CLASS =
            "com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProviderImpl"
        const val DECISION_IMPL_CLASS =
            "com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProviderImpl\$DecisionImpl"
        const val REASON = "flymefreeform_silenced"
        const val MODULE_PACKAGE = "io.github.mangi.flymefreeform"
        const val PROBE_PACKAGE = "io.github.mangi.flymefreeform"

        /** 读不出包名时的占位：日志里照写，判定时当「未知」处理。 */
        const val UNKNOWN_PACKAGE = "?"
        val DECISION_METHODS = listOf("makeAndLogHeadsUpDecision", "makeUnloggedHeadsUpDecision")
    }
}
