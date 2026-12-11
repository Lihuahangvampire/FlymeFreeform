package io.github.mangi.flymefreeform.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitchRow
import io.github.mangi.flymefreeform.window.decodeMoreCustomImage
import java.io.ByteArrayOutputStream

/*
 * @author bomo 扇形「全部」槽的设置卡（2026-12-11 用户三轮定稿）：
 *
 * 1. 样式：内置一到三 + 自定义（自定义排最后）。
 * 2. 预览：整条扇形的整体预览（应用条目 + 末端这一格），左右侧用 TabRowWithContour 切换。
 * 3. 外观调节：缩放 / 圆角 / 不透明度对四档**都**生效——内置三档同样是「一张素材」；
 *    只有「自定义」才多出一行导入素材。
 */

@Composable
internal fun MoreButtonCard(
    settings: ModuleSettingsSnapshot,
    enabled: Boolean,
    onStyleChange: (MoreButtonStyle) -> Unit,
    onImageChange: (String) -> Unit,
    onTuningChange: (Int, Int, Int) -> Unit,
    onPreviewPinChange: (Boolean) -> Unit,
    showPreview: Boolean,
) {
    val style = settings.moreButtonStyle
    val customImage = remember(settings.moreCustomImage) { decodeMoreCustomImage(settings.moreCustomImage) }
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
        // @author bomo 预览默认钉在页面顶部；关掉这个开关才回到本卡里，随列表滚动。
        item {
            CouiSwitchRow(
                title = stringResource(R.string.module_io_more_preview_pinned_title),
                summary = stringResource(R.string.module_io_more_preview_pinned_summary),
                checked = settings.morePreviewPinned,
                enabled = enabled,
                onCheckedChange = onPreviewPinChange,
            )
        }
    }
    if (showPreview) {
        FanPreviewGroup(
            settings = settings,
            style = style,
            customImage = customImage,
        )
    }
    MoreAppearanceCard(
        settings = settings,
        enabled = enabled,
        customImage = customImage,
        importVisible = style == MoreButtonStyle.Custom,
        onImageChange = onImageChange,
        onTuningChange = onTuningChange,
    )
}

@Composable
private fun MoreAppearanceCard(
    settings: ModuleSettingsSnapshot,
    enabled: Boolean,
    customImage: ImageBitmap?,
    importVisible: Boolean,
    onImageChange: (String) -> Unit,
    onTuningChange: (Int, Int, Int) -> Unit,
) {
    val context = LocalContext.current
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
    CouiCardGroup(title = stringResource(R.string.module_io_more_appearance_title)) {
        if (importVisible) {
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
                recommended = ModulePreferences.RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT_F,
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
