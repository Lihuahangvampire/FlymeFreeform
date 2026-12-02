/*
 * FlymeFreeform — 剪贴板建议的跨进程通道（P3-C7b）。
 *
 * 为什么需要一条通道：Android 10 起读剪贴板受焦点限制，能拿到内容的只有 system_server；
 * 气泡画在 SystemUI。所以剪贴板钩子（system_server）分类后把**结果**广播给 SystemUI，
 * 由 SystemUI 侧的 SuggestionCenter 显示。只发分类后的短载荷，不发整段剪贴板。
 *
 * 广播显式 setPackage("com.android.systemui")：注册在 SystemUI 进程内的动态接收器才收得到，
 * 其它应用即使持有同一 action 也收不到。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.suggest

internal object ClipboardSuggestionProtocol {
    const val ACTION = "io.github.mangi.flymefreeform.action.CLIPBOARD_SUGGESTION"

    /** 目标进程包名；同时用于 `Intent.setPackage` 收紧投递范围。 */
    const val TARGET_PACKAGE = "com.android.systemui"

    /** 原始剪贴板文本（已截到 512 字）；分类在接收侧做，保证两边规则只有一份。 */
    const val EXTRA_TEXT = "text"

    /** 载荷上限：再长就不是「一条可执行内容」了，分类器本身也早退出。 */
    const val MAX_TEXT_LENGTH = 512
}
