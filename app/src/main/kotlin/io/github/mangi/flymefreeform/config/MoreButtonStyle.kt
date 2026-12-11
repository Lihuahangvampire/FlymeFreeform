package io.github.mangi.flymefreeform.config

/**
 * @author bomo 扇形末端这一格的四种呈现方式（2026-12-11 用户二次定稿）。
 *
 * 前三档是内置素材（白圆底板 + 渐变环 + 三颗渐变圆点），文案与几何对着用户给的三张参考图；
 * [Custom] 固定排在下拉最后，选中后才展开素材导入与预览编辑器。
 */
internal enum class MoreButtonStyle(
    val storedValue: Int,
) {
    /** 内置一：柔光版（环外有一圈发光，点也带光晕）。 */
    BuiltIn1(0),

    /** 内置二：清晰版（无发光，紫→洋红→橙配色）。 */
    BuiltIn2(1),

    /** 内置三：清晰版（无发光，蓝→青配色）。 */
    BuiltIn3(2),

    /** 自定义：用户导入的素材（可调缩放 / 圆角 / 不透明度）。 */
    Custom(3),
    ;

    companion object {
        val DEFAULT = BuiltIn1

        fun fromStored(value: Int): MoreButtonStyle = entries.firstOrNull { it.storedValue == value } ?: DEFAULT
    }
}
