package io.github.mangi.flymefreeform.hook.notify.bubble

import android.app.ActivityOptions
import android.os.Build
import android.os.Bundle

/**
 * PendingIntent.send 的 BAL 选项：SystemUI 以悬浮窗发送通知类 PendingIntent 时，
 * targetSdk 34+ 必须显式授权，否则后台启动 Activity 会被 BAL_BLOCK 拦截（点消息不打开应用）。
 */
internal fun bubbleSendOptions(): Bundle? {
    if (Build.VERSION.SDK_INT >= 36) {
        return runCatching {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE,
                )
                .toBundle()
        }.getOrNull()
    }
    return runCatching {
        ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
            )
            .toBundle()
    }.getOrNull()
}