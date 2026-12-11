package io.github.mangi.flymefreeform.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.window.MoreSlotVisuals
import io.github.mangi.flymefreeform.window.decodeMoreCustomImage
import io.github.mangi.flymefreeform.window.drawMoreSlot
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

/*
 * @author bomo 扇形「更多」槽的设置卡（2026-12-11 用户定稿）：
 * 下拉四档，默认「只换图标」；「自定义」排在最后，选中后才展开素材导入 + 实时预览 + 三个调节滑条。
 *
 * 预览与扇形用的是同一个绘制入口（window/MoreSlotRender.kt 的 drawMoreSlot），
 * 所以这里看到的样子就是呼出后的样子，不会出现预览和真机两套画法。
 */

@Composable
internal fun MoreButtonCard(
    settings: ModuleSettingsSnapshot,
    enabled: Boolean,
    onStyleChange: (MoreButtonStyle) -> Unit,
    onImageChange: (String) -> Unit,
    onTuningChange: (Int, Int, Int) -> Unit,
) {
    val style = settings.moreButtonStyle
    CouiCardGroup(title = stringResource(R.string.module_io_more_button_title)) {
        item {
            CouiPick(
                icon = Icons.Rounded.MoreHoriz,
                title = stringResource(R.string.module_io_more_style_title),
                summary = stringResource(R.string.module_io_more_style_summary),
                entries =
                    listOf(
                        stringResource(R.string.module_io_more_style_builtin1),
                        stringResource(R.string.module_io_more_style_builtin2),
                        stringResource(R.string.module_io_more_style_builtin3),
                        stringResource(R.string.module_io_more_style_custom),
                    ),
                selectedIndex = style.ordinal,
                enabled = enabled,
                onSelectedIndexChange = { index ->
                    MoreButtonStyle.entries.getOrNull(index)?.let(onStyleChange)
                },
            )
        }
    }
    if (style == MoreButtonStyle.Custom) {
        MoreButtonCustomCard(
            settings = settings,
            enabled = enabled,
            onImageChange = onImageChange,
            onTuningChange = onTuningChange,
        )
    } else {
        // @author bomo 内置三档也给一块预览：不点开扇形就能看出选的是哪一档的样子。
        CouiCardGroup(title = stringResource(R.string.module_io_more_custom_preview)) {
            item {
                MoreSlotPreview(
                    style = style,
                    customImage = null,
                    scalePercent = settings.moreCustomScalePercent,
                    cornerPercent = settings.moreCustomCornerPercent,
                    alphaPercent = settings.moreCustomAlphaPercent,
                )
            }
        }
    }
}

@Composable
private fun MoreButtonCustomCard(
    settings: ModuleSettingsSnapshot,
    enabled: Boolean,
    onImageChange: (String) -> Unit,
    onTuningChange: (Int, Int, Int) -> Unit,
) {
    val context = LocalContext.current
    val customImage = remember(settings.moreCustomImage) { decodeMoreCustomImage(settings.moreCustomImage) }
    // 取值区间先取出来，滑条那一行才不用把两个长枚举写在同一行。
    val scaleMin = ModulePreferences.MIN_MORE_CUSTOM_SCALE_PERCENT.toFloat()
    val scaleMax = ModulePreferences.MAX_MORE_CUSTOM_SCALE_PERCENT.toFloat()
    val alphaMin = ModulePreferences.MIN_MORE_CUSTOM_ALPHA_PERCENT.toFloat()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                val encoded = encodeMoreCustomImage(context, uri)
                if (encoded.isNotEmpty()) onImageChange(encoded)
            }
        }
    CouiCardGroup(title = stringResource(R.string.module_io_more_custom_preview)) {
        item {
            MoreSlotPreview(
                style = MoreButtonStyle.Custom,
                customImage = customImage,
                scalePercent = settings.moreCustomScalePercent,
                cornerPercent = settings.moreCustomCornerPercent,
                alphaPercent = settings.moreCustomAlphaPercent,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.AddPhotoAlternate,
                title =
                    if (customImage == null) {
                        stringResource(R.string.module_io_more_custom_import)
                    } else {
                        stringResource(R.string.module_io_more_custom_import_success)
                    },
                summary =
                    if (customImage == null) {
                        stringResource(R.string.module_io_more_custom_import_summary)
                    } else {
                        stringResource(R.string.module_io_more_custom_remove)
                    },
                onClick = {
                    when {
                        customImage != null -> onImageChange("")
                        else ->
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                    }
                },
                enabled = enabled,
            )
        }
        item {
            RemotePercentSliderPreference(
                icon = Icons.Rounded.PhotoSizeSelectLarge,
                confirmedValue = settings.moreCustomScalePercent,
                isUpdating = false,
                enabled = enabled,
                title = stringResource(R.string.module_io_more_custom_scale_title),
                summary = stringResource(R.string.module_io_more_custom_scale_summary),
                valueRange = scaleMin..scaleMax,
                coerceValue = ModulePreferences::coerceMoreCustomScalePercent,
                onCommit = { percent ->
                    onTuningChange(
                        ModulePreferences.coerceMoreCustomScalePercent(percent),
                        settings.moreCustomCornerPercent,
                        settings.moreCustomAlphaPercent,
                    )
                },
            )
        }
        item {
            RemotePercentSliderPreference(
                icon = Icons.Rounded.RoundedCorner,
                confirmedValue = settings.moreCustomCornerPercent,
                isUpdating = false,
                enabled = enabled,
                title = stringResource(R.string.module_io_more_custom_corner_title),
                summary = stringResource(R.string.module_io_more_custom_corner_summary),
                valueRange = 0f..100f,
                coerceValue = ModulePreferences::coerceMoreCustomCornerPercent,
                onCommit = { percent ->
                    onTuningChange(
                        settings.moreCustomScalePercent,
                        ModulePreferences.coerceMoreCustomCornerPercent(percent),
                        settings.moreCustomAlphaPercent,
                    )
                },
            )
        }
        item {
            RemotePercentSliderPreference(
                icon = Icons.Rounded.Opacity,
                confirmedValue = settings.moreCustomAlphaPercent,
                isUpdating = false,
                enabled = enabled,
                title = stringResource(R.string.module_io_more_custom_alpha_title),
                summary = stringResource(R.string.module_io_more_custom_alpha_summary),
                valueRange = alphaMin..100f,
                coerceValue = ModulePreferences::coerceMoreCustomAlphaPercent,
                onCommit = { percent ->
                    onTuningChange(
                        settings.moreCustomScalePercent,
                        settings.moreCustomCornerPercent,
                        ModulePreferences.coerceMoreCustomAlphaPercent(percent),
                    )
                },
            )
        }
    }
}

/**
 * @author bomo 扇形槽位预览：按呼出时的真实比例画 3 个示例条目 + 这一格，
 * 尺寸随「面板缩放」走，所以预览里的相对大小就是真机上的相对大小。
 *
 * 底色**自动与主题反色**（深色主题给浅底、浅色主题给深底），否则深色下白盘／深盘
 * 全都糊在一起——用户反馈「啥都看不清，黑的」就是这个问题。
 */
@Composable
private fun MoreSlotPreview(
    style: MoreButtonStyle,
    customImage: ImageBitmap?,
    scalePercent: Int,
    cornerPercent: Int,
    alphaPercent: Int,
) {
    val plateColor = COUITheme.colorScheme.backgroundWithCard
    val backdropColor = COUITheme.colorScheme.background.inverted()
    val squircle = isSquircleEnabled()
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(200.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = backdropColor, alpha = 0.55f)
            val diameter = size.height * 0.24f
            val radius = size.height * 0.72f
            val origin = Offset(size.width - diameter * 0.6f, size.height - diameter * 0.2f)
            val visual =
                MoreSlotVisuals(
                    style = style,
                    plateColor = plateColor,
                    custom = customImage,
                    customScalePercent = scalePercent,
                    customCornerPercent = cornerPercent,
                    customAlphaPercent = alphaPercent,
                    squircleEnabled = squircle,
                )
            // 三个示例条目 + 末端这一格：角度从 8°（靠角）到 84°，与 RadialGeometry 的口径一致。
            // 示例条目只画底板（真机上这里是应用图标，尺寸关系一致即可）。
            listOf(76f, 52f, 28f).forEach { degrees ->
                val rad = Math.toRadians(degrees.toDouble())
                val center =
                    Offset(
                        origin.x - (cos(rad) * radius).toFloat(),
                        origin.y - (sin(rad) * radius).toFloat(),
                    )
                drawCircle(
                    color = plateColor,
                    radius = diameter / 2f,
                    center = center,
                    alpha = 0.92f,
                )
            }
            val rad = Math.toRadians(8.0)
            val slotCenter =
                Offset(
                    origin.x - (cos(rad) * radius).toFloat(),
                    origin.y - (sin(rad) * radius).toFloat(),
                )
            drawMoreSlot(
                visuals = visual,
                centerX = slotCenter.x,
                centerY = slotCenter.y,
                diameter = diameter,
                alpha = 1f,
            )
        }
    }
}

/** @author bomo 逐通道反相（保留 alpha）：预览底色用它跟主题反着来。 */
private fun Color.inverted(): Color = Color(1f - red, 1f - green, 1f - blue, alpha)

/**
 * @author bomo 导入素材：解码 → 居中裁方 → 缩到 192px → PNG → Base64。
 * 任何一步失败都返回空串，调用方保持原素材不变（不去覆盖用户已经导入好的图）。
 */
internal fun encodeMoreCustomImage(
    context: Context,
    uri: Uri,
): String =
    runCatching {
        val source =
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return ""
        val square = source.centerCropSquare()
        val scaled =
            Bitmap.createScaledBitmap(
                square,
                CUSTOM_IMAGE_MAX_SIDE,
                CUSTOM_IMAGE_MAX_SIDE,
                true,
            )
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, output)
        if (square !== source) square.recycle()
        if (scaled !== square) scaled.recycle()
        source.recycle()
        Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }.getOrDefault("")

private const val CUSTOM_IMAGE_MAX_SIDE = 192

private fun Bitmap.centerCropSquare(): Bitmap {
    val side = minOf(width, height)
    val left = (width - side) / 2
    val top = (height - side) / 2
    return Bitmap.createBitmap(this, left, top, side, side)
}
