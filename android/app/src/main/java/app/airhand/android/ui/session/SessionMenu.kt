package app.airhand.android.ui.session

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.airhand.android.R
import app.airhand.android.controller.RemoteSession
import app.airhand.android.core.OsKind
import app.airhand.android.ui.SessionControlMetrics
import app.airhand.android.ui.theme.Brand
import kotlin.math.abs
import kotlin.math.roundToInt

/** 只有细线附近拦截触摸和系统返回手势。横向拉开菜单、纵向调整高度，长按换边。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MenuEdgeLine(
    atEnd: Boolean,
    initialFraction: Float,
    visible: Boolean,
    bottomInset: Dp,
    onOpen: () -> Unit,
    onSwapSide: () -> Unit,
    onMove: (Float) -> Unit,
    onDoubleTap: (() -> Unit)?,
) {
    var yFraction by rememberSaveable { mutableFloatStateOf(initialFraction.coerceIn(0f, 1f)) }
    if (!visible) return
    val right = atEnd == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val open by rememberUpdatedState(onOpen)
    val move by rememberUpdatedState(onMove)
    val label = stringResource(R.string.menu)
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = bottomInset))),
    ) {
        val height = 72.dp
        val travel = with(LocalDensity.current) { (maxHeight - height).toPx().coerceAtLeast(0f) }
        var dragging by remember(right, travel) { mutableStateOf(false) }
        val lit = dragging || pressed || hovered || focused
        Box(
            Modifier
                .align(if (atEnd) Alignment.TopEnd else Alignment.TopStart)
                .offset { IntOffset(0, (travel * yFraction).roundToInt()) }
                .size(24.dp, height)
                .systemGestureExclusion()
                .pointerInput(right, travel) {
                    var vertical: Boolean? = null
                    var inward = 0f
                    var startFraction = yFraction
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                            vertical = null
                            inward = 0f
                            startFraction = yFraction
                        },
                        onDragCancel = {
                            dragging = false
                            if (yFraction != startFraction) move(yFraction)
                        },
                        onDragEnd = {
                            dragging = false
                            if (inward >= 16.dp.toPx()) open()
                            else if (yFraction != startFraction) move(yFraction)
                        },
                    ) { change, delta ->
                        change.consume()
                        if (vertical == null && delta != Offset.Zero) vertical = abs(delta.y) > abs(delta.x)
                        if (vertical == true) {
                            if (travel > 0f) yFraction = (yFraction + delta.y / travel).coerceIn(0f, 1f)
                        } else {
                            inward += if (right) -delta.x else delta.x
                        }
                    }
                }
                .semantics { contentDescription = label }
                .combinedClickable(
                    interactionSource = interaction, indication = null, role = Role.Button,
                    onClick = onOpen, onDoubleClick = onDoubleTap,
                    onLongClickLabel = stringResource(R.string.menu_swap_edge), onLongClick = onSwapSide,
                )
                .padding(horizontal = 3.dp),
            contentAlignment = if (atEnd) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier.size(6.dp, 54.dp).clip(CircleShape)
                    .background(if (lit) Brand.gradient else Brush.verticalGradient(listOf(Color(0xEFF6FBFF), Color(0xCE9FC7FF))))
                    .border(1.dp, Color.Black.copy(alpha = 0.42f), CircleShape),
            )
        }
    }
}

internal enum class SessionTab(val title: Int, val icon: ImageVector) {
    QUICK(R.string.menu_quick, Icons.Outlined.Dashboard),
    MEDIA(R.string.settings_media, Icons.Outlined.VideoSettings),
    INPUT(R.string.settings_input, Icons.Outlined.Mouse),
    FILES(R.string.transfer_center_tab, Icons.Outlined.Folder),
    GAME(R.string.menu_gaming, Icons.Outlined.SportsEsports),
    KEYS(R.string.menu_keys, Icons.Outlined.Smartphone),
    HELP(R.string.menu_gestures, Icons.AutoMirrored.Outlined.HelpOutline),
}

internal enum class SessionPage(val tab: SessionTab, val title: Int) {
    QUICK(SessionTab.QUICK, R.string.menu_quick),
    VIDEO(SessionTab.MEDIA, R.string.menu_quality),
    AUDIO(SessionTab.MEDIA, R.string.cat_audio),
    DISPLAYS(SessionTab.MEDIA, R.string.menu_displays),
    MOUSE_TOUCH(SessionTab.INPUT, R.string.menu_pointer),
    KEYBOARD(SessionTab.INPUT, R.string.menu_keyboard),
    CLIPBOARD(SessionTab.INPUT, R.string.menu_clipboard),
    FILES(SessionTab.FILES, R.string.transfer_center_title),
    GAME(SessionTab.GAME, R.string.game_tips_title),
    GAMEPADS(SessionTab.GAME, R.string.gamepads),
    NAVIGATION(SessionTab.KEYS, R.string.cat_on_screen_keys),
    HELP(SessionTab.HELP, R.string.menu_help),
}

/** 设备能力决定两级页签，只有一个子页时不再显示一排选项。 */
internal fun sessionPages(mode: RemoteSession.Mode, os: OsKind, displays: Int, gamepads: Boolean, displayTools: Boolean = false) = buildList {
    add(SessionPage.QUICK)
    add(SessionPage.VIDEO)
    add(SessionPage.AUDIO)
    if ((displays > 1 && mode != RemoteSession.Mode.EXTENSION) || (displayTools && mode != RemoteSession.Mode.VIEW_ONLY)) add(SessionPage.DISPLAYS)
    if (mode != RemoteSession.Mode.VIEW_ONLY) {
        add(SessionPage.MOUSE_TOUCH)
        add(SessionPage.KEYBOARD)
        add(SessionPage.CLIPBOARD)
        if (mode == RemoteSession.Mode.CONTROL || mode == RemoteSession.Mode.EXTENSION) add(SessionPage.FILES)
        if (os == OsKind.ANDROID || os == OsKind.IOS) {
            add(SessionPage.NAVIGATION)
        } else {
            add(SessionPage.GAME)
            if (gamepads) add(SessionPage.GAMEPADS)
        }
        add(SessionPage.HELP)
    }
}.groupBy { it.tab }

@Composable
internal fun SessionMenu(
    session: RemoteSession,
    os: OsKind,
    atEnd: Boolean,
    gameOn: Boolean,
    initialTab: SessionTab,
    onDismiss: () -> Unit,
    onDisconnect: () -> Unit,
    content: @Composable (SessionPage) -> Unit,
) {
    val displays by session.displays.collectAsState()
    val pads by session.gamepadState.collectAsState()
    val mouseLock by session.mouseLock.collectAsState()
    val micCapturing by session.micCapturing.collectAsState()
    val access by session.access.collectAsState()
    val virtual by session.virtualDisplay.collectAsState()
    val privacy by session.privacyState.collectAsState()
    val extension by session.extensionDisplay.collectAsState()
    val groups = sessionPages(if (access.viewOnly) RemoteSession.Mode.VIEW_ONLY else session.mode, os, displays.size, pads != null, virtual != null || privacy != null || extension != null)
    var selected by remember(initialTab) { mutableStateOf(initialTab) }
    val lastPage = remember { mutableStateMapOf<SessionTab, SessionPage>() }
    // Help is a temporary detour. Keep the active tab, subpage and scroll position.
    val hasHelp = SessionTab.HELP in groups
    var showHelp by remember(hasHelp) { mutableStateOf(false) }
    val tab = if (showHelp) SessionTab.HELP else selected.takeIf { it in groups } ?: SessionTab.QUICK
    val pages = groups.getValue(tab)
    val page = lastPage[tab]?.takeIf { it in pages } ?: pages.first()

    GlassSidePanel(onDismiss, atEnd) { compact ->
        BackHandler(enabled = tab != SessionTab.QUICK) {
            if (showHelp) showHelp = false else selected = SessionTab.QUICK
        }
        val right = atEnd == (LocalLayoutDirection.current == LayoutDirection.Ltr)
        val dismiss by rememberUpdatedState(onDismiss)
        val rail = @Composable {
            val transfer by session.receiveQueue.state.collectAsState()
            Column(
                Modifier.fillMaxHeight().width(64.dp).background(Color.White.copy(alpha = 0.055f))
                    .pointerInput(right) {
                        var outward = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { outward = 0f },
                            onDragEnd = { if (outward > 40.dp.toPx()) dismiss() },
                        ) { _, dx -> outward += if (right) dx else -dx }
                    }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp, Alignment.CenterVertically),
                ) {
                    for (item in groups.keys) {
                        if (item == SessionTab.HELP) continue
                        val marker = when {
                            item == SessionTab.MEDIA && micCapturing -> R.string.mic_on
                            item == SessionTab.GAME && gameOn -> R.string.game_show
                            item == SessionTab.INPUT && mouseLock -> R.string.menu_mouse_lock_on
                            item == SessionTab.FILES && transfer.busy -> R.string.transfer_center_running
                            else -> null
                        }
                        RailTab(item, item == tab, marker, compact) {
                            showHelp = false
                            selected = item
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            if (!atEnd) rail()
            Column(Modifier.weight(1f)) {
                if (pages.size > 1) {
                    PageTabs(pages, page) { lastPage[tab] = it }
                } else if (tab != SessionTab.QUICK && tab != SessionTab.FILES) {
                    Text(stringResource(page.title), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                }
                val holder = rememberSaveableStateHolder()
                Crossfade(page, Modifier.weight(1f), animationSpec = tween(120), label = "sessionPage") { p ->
                    holder.SaveableStateProvider(p) {
                        SessionPageBody { content(p) }
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasHelp) {
                        TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            if (!compact && LocalDensity.current.fontScale <= 1.2f) {
                                Icon(SessionTab.HELP.icon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(stringResource(if (showHelp) R.string.back else R.string.menu_gestures), textAlign = TextAlign.Center)
                        }
                    }
                    TextButton(onClick = onDisconnect, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.disconnect), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                    }
                }
            }
            if (atEnd) rail()
        }
    }
}

/** If a short control would straddle the initial viewport edge, start it below
 * that edge. Never move a tall section or reserve a large empty strip. */
internal fun sessionRowTop(top: Int, height: Int, viewport: Int, maxGap: Int): Int {
    val remaining = viewport - top
    return if (top > 0 && remaining in 1..maxGap && height > remaining && height <= viewport) viewport else top
}

/** When the list reaches its end, avoid leaving a sliver of the preceding
 * row under the tabs. A taller cut belongs to a normal, freely scrolling list. */
internal fun sessionEndSpace(tops: IntArray, endOffset: Int, limit: Int): Int {
    if (endOffset <= 0) return 0
    val next = tops.firstOrNull { it >= endOffset } ?: return 0
    return (next - endOffset).takeIf { it <= limit } ?: 0
}

internal val LocalSessionBodyWidth = staticCompositionLocalOf { Dp.Unspecified }

@Composable
private fun SessionPageBody(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val indicator = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = 8.dp)) {
        val viewport = constraints.maxHeight
        val width = maxWidth
        Layout(
            content = { CompositionLocalProvider(LocalSessionBodyWidth provides width, content = content) },
            modifier = Modifier.fillMaxSize().drawWithContent {
                drawContent()
                val extent = scroll.maxValue
                if (extent > 0 && extent != Int.MAX_VALUE && size.height > 0f) {
                    val track = (size.height - 8.dp.toPx()).coerceAtLeast(0f)
                    val thumb = (track * size.height / (size.height + extent)).coerceIn(minOf(24.dp.toPx(), track), track)
                    val x = if (layoutDirection == LayoutDirection.Ltr) size.width - 5.dp.toPx() else 5.dp.toPx()
                    val y = 4.dp.toPx() + (track - thumb) * (scroll.value.toFloat() / extent)
                    drawLine(indicator, Offset(x, y), Offset(x, y + thumb), 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }.verticalScroll(scroll),
        ) { children, bounds ->
            val rowBounds = bounds.copy(minWidth = 0, minHeight = 0)
            val rows = children.map { it.measure(rowBounds) }
            val tops = IntArray(rows.size)
            var bottom = 0
            val maxGap = minOf(72.dp.roundToPx(), viewport / 3)
            rows.forEachIndexed { i, row ->
                tops[i] = sessionRowTop(bottom, row.height, viewport, maxGap)
                bottom = tops[i] + row.height
            }
            val total = bottom + 8.dp.roundToPx()
            val endSpace = sessionEndSpace(tops, total - viewport, 24.dp.roundToPx())
            layout(bounds.maxWidth, maxOf(bounds.minHeight, total + endSpace)) {
                rows.forEachIndexed { i, row -> row.placeRelative(0, tops[i]) }
            }
        }
    }
}

@Composable
private fun RailTab(tab: SessionTab, selected: Boolean, marker: Int?, compact: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val highlight = if (selected) Modifier
        .background(Brush.linearGradient(listOf(Brand.c1.copy(alpha = 0.6f), Brand.c2.copy(alpha = 0.52f), Brand.c3.copy(alpha = 0.28f))))
        .border(1.dp, Color.White.copy(alpha = 0.22f), shape) else Modifier
    val tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    val status = marker?.let { stringResource(it) }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).then(highlight)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics { if (status != null) stateDescription = status }
            .padding(vertical = if (compact) 3.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp),
    ) {
        Box {
            Icon(tab.icon, null, Modifier.size(if (compact) 18.dp else 22.dp), tint = tint)
            if (status != null) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(Brand.good, CircleShape))
        }
        Text(stringResource(tab.title), color = tint, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PageTabs(pages: List<SessionPage>, current: SessionPage, onSelect: (SessionPage) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = SessionControlMetrics.gap)
            .background(Color.Black.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
            .padding(3.dp).height(IntrinsicSize.Min).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (page in pages) {
            val active = page == current
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = SessionControlMetrics.height).clip(SessionControlMetrics.shape)
                    .background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .selectable(active, role = Role.Tab) { onSelect(page) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(page.title), textAlign = TextAlign.Center,
                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

private val LocalPanelAtEnd = staticCompositionLocalOf { true }

/**
 * 独立窗口只占面板大小：系统隔离触摸、键盘和手柄，RemoteView 失焦时会松开按键、释放鼠标。
 * Android 12 起让系统只模糊圆角窗口背后的画面；不支持模糊时仍有半透明深色底保证对比度。
 */
@Composable
internal fun GlassSidePanel(
    onDismiss: () -> Unit,
    atEnd: Boolean = LocalPanelAtEnd.current,
    content: @Composable (compact: Boolean) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        val density = LocalDensity.current
        val right = atEnd == (LocalLayoutDirection.current == LayoutDirection.Ltr)
        val radius = 24.dp
        // 第一次布局前就要设好方位和进场动画，否则系统会先在屏幕中央淡入。
        DisposableEffect(window, atEnd, right, density) {
            window.attributes = window.attributes.apply {
                gravity = Gravity.CENTER_VERTICAL or if (atEnd) Gravity.END else Gravity.START
                x = with(density) { 8.dp.roundToPx() }
                windowAnimations = if (right) R.style.PanelRight else R.style.PanelLeft
                dimAmount = 0.14f
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.setBackgroundDrawable(GradientDrawable().apply {
                    cornerRadius = with(density) { radius.toPx() }
                    setColor(android.graphics.Color.TRANSPARENT)
                })
                window.setBackgroundBlurRadius(with(density) { 24.dp.roundToPx() })
            }
            onDispose { }
        }
        val colors = MaterialTheme.colorScheme.copy(
            primary = Color(0xFFACD6FF), onPrimary = Color(0xFF112342),
            onSurface = Color(0xFFF5F8FF), onSurfaceVariant = Color(0xFFCAD3E5),
            outline = Color(0x66D6E5FF), outlineVariant = Color(0x2ED6E5FF),
            error = Color(0xFFFF9EA6),
        )
        BoxWithConstraints {
            val shape = RoundedCornerShape(radius)
            val height = (maxHeight - 16.dp).coerceIn(0.dp, 552.dp)
            Box(
                Modifier.size((maxWidth - 36.dp).coerceIn(0.dp, 440.dp), height)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(Color(0xDA27324B), Color(0xCF0E1525), Color(0xD21B2041))))
                    .border(1.dp, Brush.linearGradient(listOf(Color(0x7FFFFFFF), Color(0x22FFFFFF), Color(0x55ACCFFF))), shape),
            ) {
                MaterialTheme(colorScheme = colors) {
                    CompositionLocalProvider(LocalContentColor provides colors.onSurface, LocalPanelAtEnd provides atEnd) {
                        // Five 48 dp targets plus close, with room for labels and gaps.
                        content(height < 344.dp || density.fontScale > 1.15f)
                    }
                }
            }
        }
    }
}
