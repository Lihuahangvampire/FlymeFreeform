package io.github.mangi.flymefreeform.framework

import androidx.compose.runtime.Immutable
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot

@Immutable
internal data class FrameworkConnectionState(
    val status: FrameworkConnectionStatus = FrameworkConnectionStatus.Waiting,
    val frameworkName: String? = null,
    val frameworkVersion: String? = null,
    val apiVersion: Int? = null,
    val settings: ModuleSettingsSnapshot = ModuleSettingsSnapshot(),
    val grantedScopes: Set<String> = emptySet(),
    val isUpdating: Boolean = false,
    val isRequestingScope: Boolean = false,
    val issue: FrameworkConnectionIssue? = null,
    /**
     * @author bomo 大类总闸关闭时本页卡片整体置灰用：只屏蔽写入，不改真实配置值。
     */
    val settingsLocked: Boolean = false,
) {
    val moduleEnabled: Boolean
        get() = settings.enabled

    val missingScopes: Set<String>
        get() = REQUIRED_SCOPES - grantedScopes

    /**
     * @author bomo 交互门禁只反映「能不能改」的持久条件，**不含 [isUpdating]**。
     *
     * 写入本是单线程 worker 串行（[FrameworkConnectionRepository] 里的 `newSingleThreadExecutor`），
     * 后一次写入会排在前一次之后、并基于最新快照做 transform，不会互相覆盖。旧实现在这里带上
     * `!isUpdating`，导致每改一项，全页所有行在写入窗口内一起被置灰、写完再恢复颜色——
     * 用户看到的就是「改一个数据整页闪一下」，而且写入窗口内的点击会被直接丢掉（表现为「功能用不了」）。
     */
    val canChangeSettings: Boolean
        get() =
            !settingsLocked &&
                status == FrameworkConnectionStatus.Connected &&
                !isRequestingScope &&
                missingScopes.isEmpty()

    val canRequestScope: Boolean
        get() =
            !settingsLocked &&
                status == FrameworkConnectionStatus.Connected &&
                !isUpdating &&
                !isRequestingScope &&
                missingScopes.isNotEmpty()

    companion object {
        val REQUIRED_SCOPES: Set<String> =
            linkedSetOf(
                "system",
                "com.android.systemui",
                "com.android.launcher",
                "com.coloros.smartsidebar",
            )
    }
}

internal enum class FrameworkConnectionStatus {
    Waiting,
    Connected,
    Incompatible,
    Error,
}

internal enum class FrameworkConnectionIssue {
    ServiceApiTooOld,
    RemoteCapabilityMissing,
    SystemCapabilityMissing,
    MultipleServices,
    ConnectionFailed,
    WriteFailed,
    ScopeRequestFailed,
}
