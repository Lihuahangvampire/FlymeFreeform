/*
 * FlymeFreeform — 「软重启」的触发判定（只算要不要执行，不碰 Android）。
 *
 * 为什么用「写一个递增的请求号」而不是广播：模块的配置本来就是 App → system_server 的单向通道，
 * 请求号跟着快照一起下去，system_server 侧只比较前后两个值。这样不需要新开广播（广播谁都能发，
 * 等于给任何应用一个「重启 zygote」的按钮），也不需要 root。
 */

package io.github.mangi.flymefreeform.config

internal object SoftRebootRequest {
    /**
     * 这次快照是不是一个新的请求。
     *
     * @param previous 上一次看到的请求号（首次观察时就是配置里的原值）
     * @param current 这次快照里的请求号
     *
     * 只有「严格变大」才算新请求：快照会因为任何设置改动重新下发，
     * 用 `!=` 会让「改个开关」顺带重启一次 zygote。
     */
    fun isNewRequest(
        previous: Long,
        current: Long,
    ): Boolean = current > previous && current > 0L
}
