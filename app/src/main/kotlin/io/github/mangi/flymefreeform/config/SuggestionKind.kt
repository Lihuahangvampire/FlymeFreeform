/*
 * FlymeFreeform — 即时建议的类型（P3-C7）。
 *
 * 用小枚举而不是字符串：判定入口 `acceptsSuggestion(kind)` 要对着四个开关做穷举，
 * 字符串拼错不会编译报错，只会静默地永远不冒建议。
 */

package io.github.mangi.flymefreeform.config

internal enum class SuggestionKind(
    val key: String,
) {
    /** 手电筒还开着。 */
    TORCH("torch"),

    /** 刚插上耳机 / 蓝牙耳机。 */
    MUSIC("music"),

    /** 刚装好一个应用。 */
    INSTALL("install"),

    /** 复制了一段电话 / 链接 / 快递单号。 */
    CLIPBOARD("clipboard"),
}
