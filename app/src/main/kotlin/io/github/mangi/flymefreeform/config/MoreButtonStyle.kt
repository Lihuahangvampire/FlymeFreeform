package io.github.mangi.flymefreeform.config

/**
 * @author bomo 扇形「更多」槽的四种呈现方式（2026-12-11 用户定稿）。
 *
 * 默认 [Icon]：squircle 底板 + COUI 宫格图标，不带文字，视觉上与其他应用条目等大。
 * 其余三档从设置页的下拉里选，[Custom] 固定排在最后，选中后才展开素材导入与预览编辑器。
 */
internal enum class MoreButtonStyle(
    val storedValue: Int,
) {
    /** 只换图标：COUI 宫格图标 + squircle 底板（默认）。 */
    Icon(0),

    /** 图标 + 文字：图标缩到 0.64×，下方一行「更多」。 */
    IconText(1),

    /** 纯文字：槽内只写「更多」两个大字。 */
    Text(2),

    /** 自定义：用户导入的素材（可调缩放 / 圆角 / 不透明度）。 */
    Custom(3),
    ;

    companion object {
        val DEFAULT = Icon

        fun fromStored(value: Int): MoreButtonStyle = entries.firstOrNull { it.storedValue == value } ?: DEFAULT
    }
}
