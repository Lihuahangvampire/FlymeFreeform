package io.github.mangi.flymefreeform.diagnostics

import android.content.Context
import android.os.Build
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * @author bomo 导出文件的开头：设备与状态摘要 + 全部日志。
 *
 * 摘要只放「定位问题必需、又不泄露隐私」的字段：机型 / 系统的构建指纹、模块版本、框架连接状态、
 * 门禁与几个关键开关。不写账号、不写应用清单、不写配置全文（要配置请用「配置备份」）。
 */
internal object LogReport {

    fun build(context: Context, state: FrameworkConnectionState): String {
        val body = DiagnosticsLog.fullText().ifBlank { "(空)" }
        return buildString {
            appendLine("FlymeFreeform 诊断日志")
            appendLine("导出时间: ${stamp()}")
            appendLine("模块版本: ${versionName(context)}")
            appendLine("系统: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("构建: ${Build.DISPLAY}")
            appendLine("框架: ${state.status} ${state.issue ?: ""}".trim())
            appendLine("可改设置: ${state.canChangeSettings}")
            appendLine(
                "门禁: 模块=${state.settings.enabled} " +
                    "菜单=${state.settings.categoryRadialEnabled} " +
                    "小窗=${state.settings.categoryZoomEnabled} " +
                    "通知=${state.settings.categoryNotifyEnabled} " +
                    "系统=${state.settings.categorySystemEnabled}",
            )
            appendLine("--- 日志（旧 → 新）---")
            append(body)
            if (!body.endsWith("\n")) appendLine()
        }
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())

    private fun versionName(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("未知")
}
