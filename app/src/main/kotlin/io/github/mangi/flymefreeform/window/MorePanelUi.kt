package io.github.mangi.flymefreeform.window

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.gesture.CornerSide
import io.github.mangi.flymefreeform.platform.coloros.RadialAppEntry
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.squircle.squircleSurface
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * @author bomo 「更多」面板的界面层：从 CornerRadialOverlayView 里整体搬出。
 *
 * 只做物理搬迁（成员函数 → 同包扩展函数），逻辑一行未改，
 * 目的是让自绘面板不再和扇形手势 / 窗口生命周期挤在同一个 2800 行文件里。
 */

@Composable
internal fun CornerRadialOverlayView.MoreAppsPanel(
    metrics: PanelVisualMetrics,
    panelProgress: Animatable<Float, *>,
    contentProgress: Animatable<Float, *>,
    inputEnabled: Boolean,
    animationsEnabled: Boolean,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val squircleEnabled = isSquircleEnabled()
    val panelColor = COUITheme.colorScheme.backgroundWithCard.copy(alpha = CornerRadialOverlayView.PANEL_SURFACE_ALPHA)
    val labelColor = COUITheme.colorScheme.labelPrimary
    val bounds = metrics.bounds
    val width = with(density) { bounds.width.toDp() }
    val height = with(density) { bounds.height.toDp() }
    val cornerRadius = with(density) { metrics.cornerRadius.toDp() }
    val horizontalPadding = with(density) { metrics.contentHorizontalPadding.toDp() }
    val verticalPadding = with(density) { metrics.topPadding.toDp() }
    val cellHeight = with(density) { metrics.cellHeight.toDp() }
    // @author bomo 图标放大但不影响布局：仅放大图标绘制尺寸，格子/间距/行高不变。
    val iconSize = with(density) { metrics.iconDiameter.toDp() } * CornerRadialOverlayView.PANEL_ICON_SIZE_BOOST
    // @author bomo 图标与名称间距：基于图标中心到标签的偏移计算，再额外收窄 3dp 让名称更贴近图标。
    val labelGap = with(density) { (metrics.labelTopOffset - metrics.iconDiameter / 2f).toDp() } - 3.dp
    val labelSize = with(density) { metrics.labelTextSize.toSp() }
    // @author bomo 顶栏搜索：按应用名（含中文）或拼音首字母过滤。
    var query by remember { mutableStateOf("") }
    var showKeyboard by remember { mutableStateOf(false) }
    // @author bomo 系统输入法模式：搜索框点击后优先调用系统 IME，未激活时回退自绘键盘。
    var useSystemIme by remember { mutableStateOf(false) }
    // @author bomo 面板宿主 View：退出搜索时用它把系统输入法收起来（能在点击回调里直接用）。
    val hostView = LocalView.current
    // @author bomo 搜索期间挂起面板空闲超时：点系统输入法的按键不经过面板，
    // 不会触发 resetPanelTimeout()，否则打十几个字面板就自己关了（15s 硬超时）。
    LaunchedEffect(useSystemIme, showKeyboard) {
        if (useSystemIme || showKeyboard) suspendPanelTimeout() else resetPanelTimeout()
    }
    // @author bomo 面板编辑模式：开启后显示灰色轮廓线 + 右下角缩放手柄 + 中心四向移动箭头。
    var panelEditMode by remember { mutableStateOf(false) }
    // @author bomo 聚合支付二级页：盖在网格之上，返回/关闭都回到应用列表。
    // 入口只在 payActions 非空时出现，所以关掉功能后不可能点进一个空页。
    var payPage by remember { mutableStateOf(false) }
    val payActions = this.payActions
    val filteredApps =
        remember(catalog.panelApps, query) {
            val q = query.trim()
            if (q.isEmpty()) {
                catalog.panelApps
            } else {
                val qc = q.uppercase()
                catalog.panelApps.filter { entry ->
                    val label = entry.label
                    val initials = pinyinInitialsOf(label)
                    if (qc.length == 1) {
                        // @author bomo 单字符：严格匹配首字母（拼音首字母或英文首字母/前缀），
                        // 不再用「名称包含」以免混入首字母不符的应用（如输入 R 出现首字母非 R）。
                        initials.firstOrNull()?.toString() == qc ||
                            label.startsWith(q, ignoreCase = true)
                    } else {
                        // 多字符：拼音首字母序列前缀（如 "wx"→微信）/ 名称前缀 / 名称包含。
                        initials.startsWith(qc) ||
                            label.startsWith(q, ignoreCase = true) ||
                            label.contains(q, ignoreCase = true)
                    }
                }
            }
        }
    // @author bomo 按首字母分组：字母（A-Z 后 #）→ 该字母下的全部应用，
    // 组内保持 filteredApps 相对顺序（最近使用在该字母内仍靠前）。
    val grouped: List<Pair<Char, List<RadialAppEntry>>> =
        remember(filteredApps) {
            val letters = LinkedHashSet<Char>()
            filteredApps.forEach { entry -> letters.add(initialOf(entry.label)) }
            letters
                .sortedWith { first, second ->
                    when {
                        first == '#' && second != '#' -> 1
                        second == '#' && first != '#' -> -1
                        else -> first.compareTo(second)
                    }
                }.map { letter -> letter to filteredApps.filter { initialOf(it.label) == letter } }
        }
    val letters = grouped.map { it.first }
    // 每个字母组标题行在网格中的 item 下标（累计前导标题行数；「最近使用」区占据 1 个标题 + 两行格子）。
    // @author bomo 偏移基准 = 实际渲染的最近使用 item 数（recentApps 不足 columns*CornerRadialOverlayView.RECENT_ROWS 时按实际），
    // 且 columns 变化（面板宽度调整）时重算——修复修改长宽后下次呼出索引与分组错位。
    val headerTargets: List<Int> =
        remember(grouped, query, catalog.recentApps, metrics.columns) {
            val list = mutableListOf<Int>()
            var acc = 0
            if (query.isEmpty() && catalog.recentApps.isNotEmpty()) {
                val recentCells = minOf(catalog.recentApps.size, metrics.columns * CornerRadialOverlayView.RECENT_ROWS)
                acc += recentCells + 1
            }
            grouped.forEach { (_, apps) ->
                list.add(acc)
                acc += apps.size + 1
            }
            list
        }
    // @author bomo 索引条数据：最近使用区用「*」符号（置于字母之前），点击滚动到最近区顶部。
    val starShown = query.isEmpty() && catalog.recentApps.isNotEmpty()
    val indexLetters =
        remember(starShown, letters) {
            if (starShown) listOf('*') + letters else letters
        }
    val indexTargets =
        remember(starShown, headerTargets) {
            if (starShown) listOf(0) + headerTargets else headerTargets
        }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // @author bomo 索引高亮直接由滚动位置派生（每帧同步，无 LaunchedEffect 滞后）：
    // 当前「完整可见第一行」所属分组字母自动点亮；点击索引只触发滚动，高亮自动跟随。
    val firstVisibleItem by remember {
        derivedStateOf {
            val index = gridState.firstVisibleItemIndex
            val offset = gridState.firstVisibleItemScrollOffset
            if (offset > metrics.cellHeight / 2f) index + 1 else index
        }
    }
    val activeIndex by remember(indexLetters, indexTargets) {
        derivedStateOf {
            val first = firstVisibleItem
            var best = 0
            for (i in indexTargets.indices) {
                if (indexTargets[i] <= first) best = i
            }
            best
        }
    }
    // @author bomo 空结果防越界：过滤为空时 indexLetters 为空，activeIndex 默认 0 会越界崩溃。
    val activeLetter = indexLetters.getOrNull(activeIndex) ?: '#'

    Box(
        modifier =
            Modifier
                .absoluteOffset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .requiredSize(width = width, height = height)
                .panelReveal(
                    progress = {
                        if (animationsEnabled) panelProgress.value else 1f
                    },
                    seedSize = metrics.iconDiameter,
                    cornerRadius = metrics.cornerRadius,
                    anchorOnLeft = side == CornerSide.Left,
                    squircleEnabled = squircleEnabled,
                ).squircleSurface(color = panelColor, cornerRadius = cornerRadius)
                .then(
                    if (panelEditMode) {
                        Modifier.border(
                            width = 1.5.dp,
                            color = Color(0xFF9E9E9E).copy(alpha = 0.85f),
                            shape = RoundedCornerShape(cornerRadius),
                        )
                    } else {
                        Modifier
                    },
                ).pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        resetPanelTimeout()
                        waitForUpOrCancellation()
                    }
                },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // @author bomo 顶栏（仿系统智能侧边栏 UI）：关闭 + 搜索框。
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(CornerRadialOverlayView.PANEL_TOP_BAR_HEIGHT)
                        .padding(
                            start = horizontalPadding + 4.dp,
                            end = horizontalPadding,
                        ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // @author bomo 设置按钮（左）：单击切换编辑模式；双击恢复默认长宽及位置。
                Box(
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(
                                if (panelEditMode) {
                                    COUITheme.colorScheme.primary.copy(alpha = 0.12f)
                                } else {
                                    labelColor.copy(alpha = 0.08f)
                                },
                            ).pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = { panelEditMode = !panelEditMode },
                                    onDoubleTap = { resetPanelGeometry() },
                                )
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "设置",
                        modifier = Modifier.size(18.dp),
                        tint =
                            if (panelEditMode) {
                                COUITheme.colorScheme.primary
                            } else {
                                labelColor.copy(alpha = 0.65f)
                            },
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                // @author bomo 搜索框：点击优先调用系统输入法（IME），
                // 窗口可聚焦（无 ALT_FOCUSABLE_IM）+ 焦点就绪后 showSoftInput；
                // IME 未激活（异常场景）时回退模块自绘字母键盘（A-Z + 删除/清空）。
                // 无按压高亮（indication=null），避免深色背景上出现黑色阴影。
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(labelColor.copy(alpha = 0.08f))
                            .padding(horizontal = 12.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (showKeyboard) showKeyboard = false
                                useSystemIme = true
                            },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (useSystemIme) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                EditText(ctx).apply {
                                    setTextColor(labelColor.toArgb())
                                    hint = "搜索应用"
                                    setHintTextColor(labelColor.copy(alpha = 0.4f).toArgb())
                                    textSize = 12f
                                    isSingleLine = true
                                    setText(query)
                                    setSelection(query.length)
                                    background = null
                                    setPadding(0, 0, 0, 0)
                                    gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                                    isFocusableInTouchMode = true
                                    requestFocus()
                                    addTextChangedListener(
                                        object : TextWatcher {
                                            override fun beforeTextChanged(
                                                s: CharSequence?,
                                                start: Int,
                                                count: Int,
                                                after: Int,
                                            ) {}

                                            override fun onTextChanged(
                                                s: CharSequence?,
                                                start: Int,
                                                before: Int,
                                                count: Int,
                                            ) {}

                                            override fun afterTextChanged(e: Editable?) {
                                                query = e?.toString() ?: ""
                                            }
                                        },
                                    )
                                    setOnEditorActionListener { _, _, _ ->
                                        hideIme(this)
                                        useSystemIme = false
                                        true
                                    }
                                    post {
                                        // @author bomo 视图 attach 后立即请求焦点并唤起 IME
                                        // （不等 onWindowFocusChanged，面板打开时窗口可能已聚焦、变化不触发）。
                                        requestFocus()
                                        runCatching {
                                            val imm =
                                                ctx.getSystemService(Context.INPUT_METHOD_SERVICE)
                                                    as InputMethodManager
                                            imm.showSoftInput(this, 0)
                                        }
                                        // 窗口焦点变化兜底（首次 attach 后窗口获得焦点时再唤一次）。
                                        viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
                                            if (hasFocus) {
                                                runCatching {
                                                    val imm =
                                                        ctx.getSystemService(Context.INPUT_METHOD_SERVICE)
                                                            as InputMethodManager
                                                    imm.showSoftInput(this, 0)
                                                }
                                            }
                                        }
                                        // @author bomo 兜底：IME 仍未激活则回退自绘键盘。
                                        Handler(Looper.getMainLooper()).postDelayed({
                                            runCatching {
                                                val imm =
                                                    ctx.getSystemService(Context.INPUT_METHOD_SERVICE)
                                                        as InputMethodManager
                                                if (!imm.isActive(this)) {
                                                    useSystemIme = false
                                                    showKeyboard = true
                                                }
                                            }
                                        }, 800L)
                                    }
                                }
                            },
                            update = { et ->
                                if (et.text.toString() != query) {
                                    et.setText(query)
                                    et.setSelection(query.length)
                                }
                            },
                        )
                    } else if (query.isEmpty()) {
                        Text(
                            text = "搜索应用",
                            color = labelColor.copy(alpha = 0.4f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = query,
                            color = labelColor,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                // @author bomo 聚合支付入口（右）：与设置/关闭同规格的 34dp 圆角底。
                // 只在配置里至少开着一格支付动作时出现 —— 关掉功能后面板顶栏不留多余按钮。
                if (payActions.isNotEmpty()) {
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(
                                    if (payPage) {
                                        COUITheme.colorScheme.primary.copy(alpha = 0.12f)
                                    } else {
                                        labelColor.copy(alpha = 0.08f)
                                    },
                                ).clickable {
                                    payPage = !payPage
                                    resetPanelTimeout()
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = "聚合支付",
                            modifier = Modifier.size(18.dp),
                            tint =
                                if (payPage) {
                                    COUITheme.colorScheme.primary
                                } else {
                                    labelColor.copy(alpha = 0.65f)
                                },
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                // @author bomo 关闭按钮（右）：与左侧设置按钮同规格（18dp 灰色图标，34dp 圆角底），保持对称。
                // 两段式：搜索态下第一次点 = 清空并退出搜索（收键盘、恢复全量列表），
                // 再点一次才真正关面板 —— 否则打字想改关键词只能整块重开。
                Box(
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(labelColor.copy(alpha = 0.08f))
                            .clickable {
                                val searching = query.isNotEmpty() || useSystemIme || showKeyboard
                                if (searching) {
                                    query = ""
                                    showKeyboard = false
                                    useSystemIme = false
                                    hideIme(hostView)
                                } else {
                                    listener.onDismissRequested()
                                }
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        modifier = Modifier.size(18.dp),
                        tint = labelColor.copy(alpha = 0.65f),
                    )
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(metrics.columns),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val progress =
                                    if (animationsEnabled) {
                                        contentProgress.value.coerceIn(0f, 1f)
                                    } else {
                                        1f
                                    }
                                alpha = progress
                                translationY =
                                    (1f - progress) *
                                    metrics.iconDiameter *
                                    CornerRadialOverlayView.PANEL_CONTENT_TRANSLATION_FRACTION
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            },
                    state = gridState,
                    // @author bomo 索引条跟随呼出方向：左侧呼出 → 索引在左（网格右侧留白）；右侧呼出 → 索引在右。
                    contentPadding =
                        PaddingValues(
                            start =
                                if (side == CornerSide.Left) {
                                    horizontalPadding + CornerRadialOverlayView.PANEL_INDEX_BAR_WIDTH
                                } else {
                                    horizontalPadding
                                },
                            top = verticalPadding,
                            end =
                                if (side == CornerSide.Left) {
                                    horizontalPadding
                                } else {
                                    horizontalPadding + CornerRadialOverlayView.PANEL_INDEX_BAR_WIDTH
                                },
                            bottom = verticalPadding,
                        ),
                    verticalArrangement = Arrangement.Top,
                    userScrollEnabled = inputEnabled,
                ) {
                    // @author bomo 空结果提示：搜索无匹配时不显示空网格（同时避免空索引导致崩溃）。
                    if (filteredApps.isEmpty() && query.isNotBlank()) {
                        item(key = "more_panel_no_result", span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 56.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "未找到「${query.trim()}」",
                                    color = labelColor.copy(alpha = 0.5f),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    // @author bomo 「最近使用」区：与下方 A-Z 分组同样的格子分布，只显示两行（[CornerRadialOverlayView.RECENT_ROWS] × 列数）。
                    if (query.isEmpty() && catalog.recentApps.isNotEmpty()) {
                        item(
                            key = "recent_header",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            // @author bomo 「最近使用」标题行：与字母组标题同样式。
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = horizontalPadding + 4.dp)
                                        .padding(vertical = 6.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    text = "最近使用",
                                    color = labelColor.copy(alpha = 0.75f),
                                    fontSize = labelSize,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                        items(
                            items = catalog.recentApps.take(metrics.columns * CornerRadialOverlayView.RECENT_ROWS),
                            key = { entry -> entry.component.flattenToShortString() + "_recent" },
                        ) { entry ->
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(cellHeight)
                                        .clickable(enabled = inputEnabled) {
                                            listener.onAppCommitted(entry)
                                        },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Image(
                                    bitmap = panelImages[entry.component] ?: entry.icon.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.size(iconSize),
                                    filterQuality = FilterQuality.High,
                                )
                                Spacer(modifier = Modifier.height(labelGap))
                                Text(
                                    text = entry.label,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = labelColor,
                                    fontSize = labelSize,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    grouped.forEach { (letter, apps) ->
                        item(
                            key = "more_panel_header_$letter",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            // @author bomo 字母组标题行：左上角显示首字母；上下留间距增大组与组之间的距离。
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = horizontalPadding + 4.dp)
                                        .padding(vertical = 6.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    text = letter.toString(),
                                    color = labelColor.copy(alpha = 0.75f),
                                    fontSize = labelSize,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                        items(
                            items = apps,
                            key = { entry -> entry.component.flattenToShortString() },
                        ) { entry ->
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(cellHeight)
                                        .clickable(enabled = inputEnabled) {
                                            listener.onAppCommitted(entry)
                                        },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                panelImages[entry.component]?.let { image ->
                                    Image(
                                        bitmap = image,
                                        contentDescription = null,
                                        modifier = Modifier.size(iconSize),
                                        filterQuality = FilterQuality.High,
                                    )
                                }
                                Spacer(modifier = Modifier.height(labelGap))
                                Text(
                                    text = entry.label,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = labelColor,
                                    fontSize = labelSize,
                                    letterSpacing = 0.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (letters.size > 1) {
                    BoxWithConstraints(
                        modifier =
                            Modifier
                                // @author bomo 索引条跟随呼出方向：左侧呼出 → 靠左；右侧呼出 → 靠右。
                                .align(
                                    if (side == CornerSide.Left) {
                                        Alignment.CenterStart
                                    } else {
                                        Alignment.CenterEnd
                                    },
                                ).fillMaxHeight()
                                .width(CornerRadialOverlayView.PANEL_INDEX_BAR_WIDTH),
                    ) {
                        val barHeight = constraints.maxHeight.toFloat()
                        // @author bomo 以默认高度（16dp 间距可容纳全部字母）为标准：
                        // 高度增加 → 间距均匀增大填满（全部显示）；高度减小 → 保持 16dp 间距、减少可见数量。
                        val minStride = 16f * density.density
                        val vPadPx = verticalPadding.value * density.density
                        val availableHeight = (barHeight - vPadPx * 2).coerceAtLeast(1f)
                        val fullCount = indexLetters.size.coerceAtLeast(1)
                        val stride =
                            if (availableHeight >= fullCount * minStride) {
                                availableHeight / fullCount
                            } else {
                                minStride
                            }
                        val visibleCount =
                            if (stride >= minStride) fullCount else (availableHeight / stride).toInt().coerceAtLeast(1)
                        // @author bomo 高度不足时索引条为「跟随当前字母滑动」的窗口：
                        // 当前字母居中，保证滚动到底部也能看到/点到对应字母。
                        val activeIndex = activeLetter?.let { indexLetters.indexOf(it) } ?: 0
                        val startIndex =
                            if (visibleCount < fullCount) {
                                (activeIndex - visibleCount / 2).coerceIn(0, fullCount - visibleCount)
                            } else {
                                0
                            }
                        val textMeasurer = rememberTextMeasurer()
                        val primaryColor = COUITheme.colorScheme.primary
                        // @author bomo 当前分组字母放大一点（activeLetter 高亮 + 12sp，其余 10sp）。
                        val layouts: List<TextLayoutResult> =
                            remember(indexLetters, activeLetter, primaryColor, labelColor, startIndex, visibleCount) {
                                (startIndex until startIndex + visibleCount).map { i ->
                                    val letter = indexLetters[i]
                                    val active = letter == activeLetter
                                    textMeasurer.measure(
                                        AnnotatedString(letter.toString()),
                                        style =
                                            TextStyle(
                                                color =
                                                    if (active) {
                                                        primaryColor
                                                    } else {
                                                        labelColor.copy(alpha = 0.65f)
                                                    },
                                                fontSize = if (active) 12.sp else 10.sp,
                                                fontWeight =
                                                    if (active) {
                                                        FontWeight.SemiBold
                                                    } else {
                                                        FontWeight.Medium
                                                    },
                                            ),
                                    )
                                }
                            }
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(
                                        // @author bomo 索引靠边方向跟随呼出方向：靠左 → start 留白；靠右 → end 留白。
                                        start = if (side == CornerSide.Left) 2.dp else 0.dp,
                                        end = if (side == CornerSide.Left) 0.dp else 2.dp,
                                        top = verticalPadding,
                                        bottom = verticalPadding,
                                    ).pointerInput(
                                        indexLetters,
                                        indexTargets,
                                        visibleCount,
                                        stride,
                                        startIndex,
                                        metrics,
                                    ) {
                                        if (!inputEnabled) return@pointerInput

                                        // @author bomo 点击/滑动索引滚动（rel35 组合，方向跟随版手感）：
                                        // 1) 距离远（含从下往上）时先瞬时跳到目标前一段，让目标附近 item 先渲染，
                                        //    避免 LazyGrid 长距离预估高度修正导致的分段滚动；
                                        // 2) 再以短距离动画精确到位（目标已渲染、无预估误差）；
                                        // 3) 兜底：动画后若首个可见 item 仍不是目标，瞬时校正一次保证对齐。
                                        suspend fun smoothScrollTo(target: Int) {
                                            val padPx =
                                                CornerRadialOverlayView.PANEL_INDEX_TARGET_PADDING_DP.value *
                                                    density.density
                                            val preTarget =
                                                (
                                                    target -
                                                        CornerRadialOverlayView.PANEL_INDEX_PRE_RENDER_ITEMS
                                                ).coerceAtLeast(
                                                    0,
                                                )
                                            if (abs(gridState.firstVisibleItemIndex - target) >
                                                CornerRadialOverlayView.PANEL_INDEX_PRE_RENDER_ITEMS * 2
                                            ) {
                                                gridState.scrollToItem(preTarget, 0)
                                            }
                                            gridState.animateScrollToItem(target, padPx.toInt())
                                            if (gridState.firstVisibleItemIndex != target) {
                                                gridState.scrollToItem(target, padPx.toInt())
                                            }
                                        }

                                        fun jumpTo(index: Int) {
                                            val target = indexTargets[index]
                                            scope.launch { smoothScrollTo(target) }
                                        }

                                        fun selectAt(y: Float) {
                                            val index =
                                                (startIndex + ((y - vPadPx) / stride).toInt())
                                                    .coerceIn(startIndex, startIndex + visibleCount - 1)
                                            jumpTo(index)
                                        }
                                        detectDragGestures(
                                            onDragStart = { offset -> selectAt(offset.y) },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                selectAt(change.position.y)
                                            },
                                        )
                                    }.pointerInput(
                                        indexLetters,
                                        indexTargets,
                                        visibleCount,
                                        stride,
                                        startIndex,
                                        metrics,
                                    ) {
                                        if (!inputEnabled) return@pointerInput

                                        // @author bomo 点击索引：同样走 smoothScrollTo（条件预跳 + 短距动画 + 兜底校正）。
                                        suspend fun smoothScrollTo(target: Int) {
                                            val padPx =
                                                CornerRadialOverlayView.PANEL_INDEX_TARGET_PADDING_DP.value *
                                                    density.density
                                            val preTarget =
                                                (
                                                    target -
                                                        CornerRadialOverlayView.PANEL_INDEX_PRE_RENDER_ITEMS
                                                ).coerceAtLeast(
                                                    0,
                                                )
                                            if (abs(gridState.firstVisibleItemIndex - target) >
                                                CornerRadialOverlayView.PANEL_INDEX_PRE_RENDER_ITEMS * 2
                                            ) {
                                                gridState.scrollToItem(preTarget, 0)
                                            }
                                            gridState.animateScrollToItem(target, padPx.toInt())
                                            if (gridState.firstVisibleItemIndex != target) {
                                                gridState.scrollToItem(target, padPx.toInt())
                                            }
                                        }
                                        detectTapGestures { offset ->
                                            val index =
                                                (startIndex + ((offset.y - vPadPx) / stride).toInt())
                                                    .coerceIn(startIndex, startIndex + visibleCount - 1)
                                            val target = indexTargets[index]
                                            scope.launch { smoothScrollTo(target) }
                                        }
                                    },
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                layouts.forEachIndexed { i, layout ->
                                    val centerY = vPadPx + stride * i + stride / 2f
                                    drawText(
                                        textLayoutResult = layout,
                                        topLeft =
                                            Offset(
                                                (size.width - layout.size.width) / 2f,
                                                centerY - layout.size.height / 2f,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // @author bomo 面板编辑模式：中心四向箭头（移动位置）+ 右下角手柄（调整长宽）。
        if (panelEditMode) {
            // 中心四向箭头：按压拖动 → 面板水平/垂直偏移（与设置页「偏移」滑条同步）。
            Box(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.38f))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { commitPanelGeometry() },
                                onDragCancel = { commitPanelGeometry() },
                            ) { change, dragAmount ->
                                change.consume()
                                val densityPx = density.density
                                val baseBounds =
                                    basePanelMetrics?.panel?.bounds ?: return@detectDragGestures
                                val baseWidth = baseBounds.right - baseBounds.left
                                val baseHeight = baseBounds.bottom - baseBounds.top
                                val width = baseWidth * morePanelWidthPercent / 100f
                                val height = baseHeight * morePanelHeightPercent / 100f
                                // @author bomo 动态可移动范围：面板顶可达屏顶边距、底可达屏底边距，
                                // 修复面板缩小后无法上移（固定 ±160dp 钳制不够）。
                                val screenW = resources.displayMetrics.widthPixels.toFloat()
                                val screenH = resources.displayMetrics.heightPixels.toFloat()
                                val marginPx = 8f * densityPx
                                val centerX = (baseBounds.left + baseBounds.right) / 2f
                                val minOffsetXDp =
                                    ((marginPx - centerX + width / 2f) / densityPx).roundToInt()
                                val maxOffsetXDp =
                                    ((screenW - marginPx - centerX + width / 2f) / densityPx).roundToInt()
                                val minOffsetYDp =
                                    ((marginPx - baseBounds.bottom + height) / densityPx).roundToInt()
                                val maxOffsetYDp =
                                    ((screenH - marginPx - baseBounds.bottom) / densityPx).roundToInt()
                                morePanelOffsetXDp =
                                    (morePanelOffsetXDp + (dragAmount.x / densityPx).roundToInt())
                                        .coerceIn(minOffsetXDp, maxOffsetXDp)
                                morePanelOffsetYDp =
                                    (morePanelOffsetYDp + (dragAmount.y / densityPx).roundToInt())
                                        .coerceIn(minOffsetYDp, maxOffsetYDp)
                                refreshPanelMetrics()
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenWith,
                    contentDescription = "移动面板",
                    modifier = Modifier.size(24.dp),
                    tint = Color.White,
                )
            }
            // 右下角手柄：按压拖动 → 面板宽/高百分比（与设置页「宽度/高度」滑条同步）。
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 10.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.38f))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { commitPanelGeometry() },
                                onDragCancel = { commitPanelGeometry() },
                            ) { change, dragAmount ->
                                change.consume()
                                val baseBounds =
                                    basePanelMetrics?.panel?.bounds ?: return@detectDragGestures
                                val baseWidth = baseBounds.right - baseBounds.left
                                val baseHeight = baseBounds.bottom - baseBounds.top
                                val densityPx = density.density
                                val oldWidthPercent = morePanelWidthPercent
                                val oldHeightPercent = morePanelHeightPercent
                                morePanelWidthPercent =
                                    (
                                        (baseWidth * oldWidthPercent / 100f + dragAmount.x) /
                                            baseWidth * 100f
                                    ).roundToInt()
                                        .coerceIn(
                                            ModulePreferences.MIN_MORE_PANEL_WIDTH_PERCENT,
                                            ModulePreferences.MAX_MORE_PANEL_WIDTH_PERCENT,
                                        )
                                morePanelHeightPercent =
                                    (
                                        (baseHeight * oldHeightPercent / 100f + dragAmount.y) /
                                            baseHeight * 100f
                                    ).roundToInt()
                                        .coerceIn(
                                            ModulePreferences.MIN_MORE_PANEL_HEIGHT_PERCENT,
                                            ModulePreferences.MAX_MORE_PANEL_HEIGHT_PERCENT,
                                        )
                                // @author bomo 移动边跟随手指：宽度右边缘跟手（左边缘不动 → offsetX 补偿半量）、
                                // 高度底边缘跟手（顶边缘不动 → offsetY 补偿全量）。
                                val widthDeltaPx =
                                    baseWidth * (morePanelWidthPercent - oldWidthPercent) / 100f
                                val heightDeltaPx =
                                    baseHeight * (morePanelHeightPercent - oldHeightPercent) / 100f
                                // @author bomo 补偿后偏移的动态范围：面板缩小后允许继续上移/左移到屏边界。
                                val curWidth = baseWidth * morePanelWidthPercent / 100f
                                val curHeight = baseHeight * morePanelHeightPercent / 100f
                                val screenW = resources.displayMetrics.widthPixels.toFloat()
                                val screenH = resources.displayMetrics.heightPixels.toFloat()
                                val marginPx = 8f * densityPx
                                val centerX = (baseBounds.left + baseBounds.right) / 2f
                                val minOffsetXDp =
                                    ((marginPx - centerX + curWidth / 2f) / densityPx).roundToInt()
                                val maxOffsetXDp =
                                    ((screenW - marginPx - centerX + curWidth / 2f) / densityPx).roundToInt()
                                val minOffsetYDp =
                                    ((marginPx - baseBounds.bottom + curHeight) / densityPx).roundToInt()
                                val maxOffsetYDp =
                                    ((screenH - marginPx - baseBounds.bottom) / densityPx).roundToInt()
                                morePanelOffsetXDp =
                                    (morePanelOffsetXDp + (widthDeltaPx / 2f / densityPx).roundToInt())
                                        .coerceIn(minOffsetXDp, maxOffsetXDp)
                                morePanelOffsetYDp =
                                    (morePanelOffsetYDp + (heightDeltaPx / densityPx).roundToInt())
                                        .coerceIn(minOffsetYDp, maxOffsetYDp)
                                refreshPanelMetrics()
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FitScreen,
                    contentDescription = "调整大小",
                    modifier = Modifier.size(22.dp),
                    tint = Color.White,
                )
            }
        }
        // @author bomo 聚合支付二级页：整块盖在网格之上（索引条也被盖住），
        // 返回按钮回到应用列表；点格子把动作交给协调器启动，面板的关闭也在那里统一做。
        if (payPage && payActions.isNotEmpty()) {
            PayPanelPage(
                actions = payActions,
                panelColor = panelColor,
                cornerRadius = cornerRadius,
                inputEnabled = inputEnabled,
                onPick = { action -> listener.onPayCommitted(action) },
                onBack = {
                    payPage = false
                    resetPanelTimeout()
                },
                modifier = Modifier.matchParentSize(),
            )
        }
        // @author bomo 键盘覆盖式浮在面板底部：不参与 Column 布局，
        // 因此弹出键盘不会压缩内容区（右侧 A-Z 索引条保持原尺寸）。
        if (showKeyboard) {
            PanelKeyboard(
                query = query,
                onKey = { ch -> query += ch },
                onBackspace = { query = query.dropLast(1) },
                onClear = { query = "" },
                onDone = { showKeyboard = false },
                labelColor = labelColor,
                primaryColor = COUITheme.colorScheme.primary,
                panelColor = panelColor,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
