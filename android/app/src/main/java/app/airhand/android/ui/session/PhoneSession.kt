package app.airhand.android.ui.session

import android.Manifest
import android.content.pm.PackageManager
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.airhand.android.core.MicState
import app.airhand.android.core.Preset
import app.airhand.android.ui.presetName
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.StayCurrentLandscape
import androidx.compose.material.icons.outlined.StayCurrentPortrait
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.airhand.android.AirhandApp
import app.airhand.android.R
import app.airhand.android.controller.RemoteSession
import app.airhand.android.core.Code
import app.airhand.android.core.Codec
import app.airhand.android.core.ExtensionState
import app.airhand.android.core.GamepadSupport
import app.airhand.android.core.OsKind
import app.airhand.android.core.PrivacyState
import app.airhand.android.core.SystemAction
import app.airhand.android.data.Settings
import app.airhand.android.data.SavedShortcut
import app.airhand.android.data.ShortcutDefaults
import app.airhand.android.data.ShortcutProfile
import app.airhand.android.data.ShortcutProfiles
import app.airhand.android.data.VirtualMouse
import app.airhand.android.data.WheelMode
import app.airhand.android.host.InputService
import app.airhand.android.ui.ConfirmDialog
import app.airhand.android.ui.Messages
import androidx.compose.material.icons.outlined.AspectRatio
import app.airhand.android.ui.SessionChoiceGrid
import app.airhand.android.ui.SessionControlCell
import app.airhand.android.ui.QuickCellTier
import app.airhand.android.ui.SessionControlMetrics
import app.airhand.android.ui.QualityControls
import app.airhand.android.ui.ToggleRow
import app.airhand.android.ui.phone.AccessibilityGuide
import app.airhand.android.ui.phone.ExtensionPositionPicker
import app.airhand.android.ui.phone.wheelModeDesc
import app.airhand.android.ui.phone.wheelModeName
import app.airhand.android.ui.screenResolution
import app.airhand.android.ui.snapPercent
import app.airhand.android.ui.theme.Brand
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 手机上的远程画面。
 *
 * 画面占满屏幕，从贴边细线向内滑动打开 [SessionMenu]。
 * 打开键盘时上面多一排特殊键（Esc、Tab、Ctrl、方向键……）。画面随输入区等比缩放、居中，
 * 收起后恢复原来的取景（[RemoteView.setKeyboardInset]）。
 * 控制手机时底部有返回 / 主页 / 最近任务三个键。第一次使用某种操作方式时先说明手势。
 * 控制电脑时可以在画面上叠一层游戏按键（菜单 → 游戏，见 [GameControls]），编辑方案时盖上 [GameEditOverlay]。
 * 设置里打开状态信息时画面上方显示它（[StatsHud]）。
 * 横屏还是竖屏：默认跟着手机的方向，设置里关掉自动旋转则跟着对方画面走，菜单里都可以换
 * （[landscape] 是现在的方向，[onRotate] 换到另一个方向，见 [SessionActivity]）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneSession(
    session: RemoteSession,
    view: RemoteView,
    kb: KeyboardController,
    keyboardOpen: MutableState<Boolean>,
    landscape: Boolean,
    onRotate: () -> Unit,
    onExit: () -> Unit,
    compact: Boolean = false,
    onPip: (() -> Unit)? = null,
) {
    val app = AirhandApp.instance
    val ctx = LocalContext.current
    val settings by app.settings.flow.collectAsState()
    val video by session.videoSize.collectAsState()
    val frameReady by session.frameReady.collectAsState()
    val cursor by session.cursor.collectAsState()
    val hello by session.hello.collectAsState()
    val hostOs by session.hostOs.collectAsState()
    val name by session.hostName.collectAsState()
    val notices by session.notices.collectAsState()
    val audioError by session.audioError.collectAsState()
    val micState by session.micState.collectAsState()
    val micEnabled by session.micEnabled.collectAsState()
    val micCapturing by session.micCapturing.collectAsState()
    val micError by session.micError.collectAsState()
    val micDetail by session.micDetail.collectAsState()
    val failedDecoder by session.decoderFailure.collectAsState()
    val quality by session.quality.collectAsState()
    val privacy by session.privacyState.collectAsState()
    val privacyDetail by session.privacyDetail.collectAsState()
    val privacyDeclined by session.privacyDeclined.collectAsState()
    val extendedDisplay by session.extensionDisplay.collectAsState()
    val virtual by session.virtualDisplay.collectAsState()
    val extension = extendedDisplay?.state
    val phase by session.phase.collectAsState()
    val access by session.access.collectAsState()
    // 连上之后以对方报告的平台为准
    val os = hello?.platform?.takeIf { it != OsKind.UNKNOWN } ?: OsKind.of(hostOs)
    val touch = hello?.touch == true
    val actions = if (access.viewOnly) emptyList() else hello?.actions ?: emptyList()

    // Only a supported extension session overrides the user's default input preference.
    val tablet = session.mode == RemoteSession.Mode.EXTENSION
    val nativeTablet = isNativeTablet(os, touch)
    val nativeExtension = tablet && nativeTablet
    var mode by remember(session, os, nativeExtension) { mutableStateOf(initialMode(settings.touchMode, os, nativeExtension)) }
    var menu by remember { mutableStateOf(false) }
    var menuTab by remember { mutableStateOf(SessionTab.QUICK) }
    val openMenu: (SessionTab) -> Unit = { tab ->
        view.cancelPointerSequence()
        keyboardOpen.value = false
        menuTab = tab
        menu = true
    }
    val menuAtEnd = settings.sidebarAtEnd
    // 键盘换成了快捷键面板（控制电脑时）；关了键盘再打开是系统键盘
    var shortcutsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(keyboardOpen.value) { if (!keyboardOpen.value) shortcutsOpen = false }
    var confirmExit by remember { mutableStateOf(false) }
    var dismissed by remember { mutableStateOf(setOf<String>()) }
    // 忽略提示只影响本次故障，状态变化后恢复提示。
    LaunchedEffect(audioError) { dismissed = dismissed - "localAudio" }
    LaunchedEffect(notices["audio"]) { dismissed = dismissed - "audio" }
    LaunchedEffect(micEnabled, micState, micError) { dismissed = dismissed - "mic" }
    LaunchedEffect(privacy, privacyDetail) { dismissed = dismissed - PRIVACY_NOTICE }
    LaunchedEffect(failedDecoder) {
        if (failedDecoder == null) dismissed = dismissed.filterNot { it.startsWith("decoder:") }.toSet()
    }
    LaunchedEffect(extension) {
        if (extension == ExtensionState.ON) view.fit()
    }
    virtual?.takeIf { !compact && it.editable && it.size.follow && phase == RemoteSession.Phase.Live }?.let { display ->
        val local = screenResolution().copy(follow = true)
        LaunchedEffect(display, local) {
            if (local.valid && local != display.size) {
                delay(250)
                session.configureVirtualDisplay(local, display.scale)
            }
        }
    }
    extendedDisplay?.takeIf { !compact && it.canRotate && it.size.follow && phase == RemoteSession.Phase.Live }?.let { display ->
        val screen = screenResolution()
        LaunchedEffect(display, screen) {
            if (screen.width != screen.height && display.size.landscape != screen.landscape) {
                delay(250)
                if (session.extension?.follow == true) session.orientExtension(screen.landscape)
            }
        }
    }
    val gm = gestureMode(mode, os, if (tablet) nativeTablet else touch)
    val nativeTabletInput = nativeTablet && gm == Gestures.Mode.MULTITOUCH
    val tipKey = if (nativeTabletInput) "native-tablet" else gm.name.lowercase()
    val showTips = !access.viewOnly && phase == RemoteSession.Phase.Live && frameReady && video != null && tipKey !in settings.tipsSeen

    // 游戏按键：只在控制电脑时有（手机那边是触摸，没有键盘可按）
    val games by app.games.flow.collectAsState()
    val gameLayout = games.layoutFor(session.deviceId)
    val controlComputer = !access.viewOnly && os != OsKind.ANDROID && os != OsKind.IOS
    // 游戏映射会抢占触点；切到平板模式只暂停映射，不改已保存的方案。
    val gameOn = !nativeTabletInput && controlComputer && games.isOn(session.deviceId) && gameLayout != null
    val mouse = games.mouseFor(session.deviceId)
    var editor by remember { mutableStateOf<LayoutEditor?>(null) }
    LaunchedEffect(editor) { view.editor = editor }
    LaunchedEffect(compact) {
        if (compact) {
            menu = false
            confirmExit = false
            keyboardOpen.value = false
            editor = null
        }
    }
    DisposableEffect(Unit) { onDispose { view.editor = null } }

    val displays by session.displays.collectAsState()
    val currentDisplay by session.currentDisplay.collectAsState()
    val mouseLock by session.mouseLock.collectAsState()
    LaunchedEffect(video) { video?.let { view.setVideoSize(it.first, it.second) } }
    LaunchedEffect(cursor, extension, settings.localCursor, compact) {
        // 扩展屏里始终带着电脑的真实指针。手机不再叠加上次触摸位置的指针，外接鼠标的系统指针也仍然隐藏。
        val extended = extension == ExtensionState.ON
        view.localCursor = !compact && !extended && settings.localCursor
        view.setCursor(if (extended) cursor.copy(inFrame = true) else cursor)
    }
    LaunchedEffect(mouseLock) { view.mouseLock = mouseLock }
    LaunchedEffect(settings.reverseWheel, settings.wheelSpeed, settings.wheelMode, settings.smoothWheel) {
        view.setWheel(settings.reverseWheel, settings.wheelSpeed, settings.wheelMode, settings.smoothWheel)
    }
    LaunchedEffect(settings.touchScrollSpeed, settings.touchScrollFling) {
        view.setTouchScroll(settings.touchScrollSpeed, settings.touchScrollFling)
    }
    // 相对移动按对方屏幕的像素换算
    val selectedDisplay = displays.firstOrNull { it.index == currentDisplay }
    LaunchedEffect(session, selectedDisplay, currentDisplay, extension, nativeTablet) {
        if (tablet || nativeTablet) view.cancelPointerSequence()
        selectedDisplay?.let { view.setRemoteSize(it.width, it.height) }
    }
    LaunchedEffect(session, gm, access.viewOnly, compact) {
        view.interactive = !compact && !access.viewOnly
        if (compact || access.viewOnly) {
            keyboardOpen.value = false
            editor = null
        }
        view.cancelPointerSequence()
        view.gestures.mode = gm
        view.showCursor = !compact && !access.viewOnly && (gm == Gestures.Mode.TRACKPAD || gm == Gestures.Mode.TOUCH)
    }

    // 键盘：按钮 / 三指点击打开；用系统的返回收起时同步状态。
    // 控制电脑时特殊键那一排上有“快捷键”：把系统键盘换成快捷键面板，再点换回来
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    val hasShortcuts = ShortcutDefaults.supports(os)
    val shortcutPanel = !compact && !access.viewOnly && hasShortcuts && keyboardOpen.value && shortcutsOpen
    LaunchedEffect(keyboardOpen.value, shortcutPanel, compact, access.viewOnly) {
        if (!compact && !access.viewOnly && keyboardOpen.value && !shortcutPanel) view.showKeyboard() else view.hideKeyboard()
    }
    LaunchedEffect(imeVisible) {
        // 换成快捷键面板时系统键盘是我们收起来的，不算关键盘
        if (imeWasVisible && !imeVisible && !shortcutPanel) keyboardOpen.value = false
        imeWasVisible = imeVisible
    }
    // 特殊键那一排：控制电脑时键盘一打开就有（换成快捷键面板、接着实体键盘没弹出系统键盘时也在），控制手机时跟着系统键盘
    val inputBar = !compact && !access.viewOnly && (if (hasShortcuts) keyboardOpen.value else imeVisible)

    BackHandler(enabled = !compact && !menu && editor == null) { confirmExit = true }
    // 系统键盘没弹出来（快捷键面板、实体键盘）时返回键关掉键盘；弹出来时返回键是系统键盘自己收
    BackHandler(enabled = inputBar && !imeVisible && !menu && editor == null) { keyboardOpen.value = false }

    var inputInset by remember(view) { mutableStateOf(0.dp) }
    val navActions = listOf(SystemAction.BACK, SystemAction.HOME, SystemAction.RECENTS).filter { it in actions }

    // 被控端的提示（采集失败、不能操作……）和本机的问题
    val messages = notices.entries.filter { it.key !in dismissed }.mapNotNull {
        val n = if (access.viewOnly) Messages.forViewer(it.value) ?: return@mapNotNull null else it.value
        it.key to Messages.notice(ctx, n, os)
    } +
        listOfNotNull(
            if (access.viewOnly && phase == RemoteSession.Phase.Live && frameReady && video != null) "viewOnly" to stringResource(
                if (access.locked == true) R.string.view_only_locked else R.string.view_only,
            ) else null,
            audioError?.let { "localAudio" to ctx.getString(R.string.audio_playback_failed, it) },
            if (!access.viewOnly && Messages.micHasProblem(micState, micEnabled, micError)) {
                "mic" to Messages.micHint(ctx, micState, micEnabled, micCapturing, micError, micDetail, os)
            } else null,
            failedDecoder?.let {
                "decoder:${it.wire}" to if (it == quality.codec) ctx.getString(R.string.decoder_failed, it.label)
                else ctx.getString(R.string.decoder_fallback, it.label, quality.codec.label)
            },
            when {
                privacy == PrivacyState.SCREEN_ONLY -> PRIVACY_NOTICE to ctx.getString(R.string.privacy_screen_only)
                privacy == PrivacyState.FAILED -> PRIVACY_NOTICE to ctx.getString(R.string.privacy_failed, privacyDetail ?: "—")
                privacyDeclined && privacy == PrivacyState.NOT_ALLOWED -> PRIVACY_NOTICE to ctx.getString(R.string.privacy_not_allowed)
                privacyDeclined && privacy == PrivacyState.OFF -> PRIVACY_NOTICE to ctx.getString(R.string.privacy_not_started)
                // 只有自动开启或重连时尝试过才带原因，单纯没装驱动不打扰。
                privacy == PrivacyState.UNAVAILABLE && (privacyDeclined || privacyDetail != null) ->
                    PRIVACY_NOTICE to ctx.getString(if (os == OsKind.MAC) R.string.privacy_unavailable_mac else R.string.privacy_unavailable)
                else -> null
            },
        ).filter { it.first !in dismissed }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { view },
            modifier = Modifier.fillMaxSize(),
        )

        // Keep the one AndroidView/decoder surface in the same composition slot.
        // Only full-screen content has input controls, hints or modal overlays.
        if (compact) {
            if (phase != RemoteSession.Phase.Live || video == null || !frameReady) {
                Box(Modifier.fillMaxSize().background(Color.Black))
            }
        } else {
            val covered = SessionStatus(session, big = false, onExit = onExit)
            LaunchedEffect(covered) { if (covered) menu = false }

            // 游戏按键：连上了、没盖住、没开键盘（键盘会挡住）、没在编辑时才显示；收起、换方案都先松开按着的键
            val live = phase == RemoteSession.Phase.Live && frameReady && video != null
            val showControls = controlComputer && live && !covered && !inputBar && editor == null
            val showGame = showControls && gameOn
            val showGameTips = showGame && GAME_TIPS !in settings.tipsSeen
            val shownMouse = mouse.takeIf { showControls && it.enabled }
            LaunchedEffect(showGame, gameLayout, shownMouse) { view.setGame(if (showGame) gameLayout else null, shownMouse) }
            // 画面上的手柄：只是收起时放回原位、不拔掉（游戏不会以为手柄断开了）；关掉游戏按键、换成没有手柄的方案时拔掉
            val padLayout = gameOn && gameLayout.usesPad
            LaunchedEffect(padLayout) { if (!padLayout) view.screenPadGone() }

            if (editor == null && settings.showStats && !covered && !(inputBar && landscape)) {
                Box(Modifier.align(if (settings.compactStats) Alignment.TopStart else Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 12.dp, vertical = 6.dp)) {
                    if (settings.compactStats) CompactStatsHud(session) else StatsHud(session)
                }
            }

            if (!access.viewOnly) {
                SessionKeyboard(
                    kb, os, landscape, view,
                    visible = inputBar,
                    shortcuts = shortcutPanel,
                    onShortcuts = if (hasShortcuts) ({ shortcutsOpen = !shortcutsOpen }) else null,
                    onHide = { keyboardOpen.value = false },
                    onInset = { inputInset = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            if (!covered && editor == null) {
                MenuEdgeLine(
                    atEnd = menuAtEnd,
                    initialFraction = settings.sidebarFraction,
                    visible = !menu,
                    bottomInset = inputInset,
                    onOpen = { openMenu(SessionTab.QUICK) },
                    onSwapSide = { app.updateSettings { it.copy(sidebarAtEnd = !it.sidebarAtEnd) } },
                    onMove = { fraction -> app.updateSettings { it.copy(sidebarFraction = fraction) } },
                    onDoubleTap = if (!access.viewOnly && settings.doubleTapKeyboard) {
                        { keyboardOpen.value = !keyboardOpen.value }
                    } else null,
                )
                if (live && !menu) {
                    ActiveFileTransfer(
                        session,
                        onOpen = { openMenu(SessionTab.FILES) },
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = inputInset)))
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .widthIn(max = 340.dp),
                    )
                }
            }

            if (showTips && !covered) {
                BackHandler(enabled = !menu) { app.updateSettings { it.copy(tipsSeen = it.tipsSeen + tipKey) } }
                GestureTips(gm, nativeTabletInput, onDone = {
                    app.updateSettings { it.copy(tipsSeen = it.tipsSeen + tipKey) }
                })
            } else if (showGameTips) {
                // 第一次打开游戏按键：说明怎么按、空白处怎么转视角、在哪里改
                BackHandler(enabled = !menu) { app.updateSettings { it.copy(tipsSeen = it.tipsSeen + GAME_TIPS) } }
                GameTips(onDone = {
                    app.updateSettings { it.copy(tipsSeen = it.tipsSeen + GAME_TIPS) }
                })
            }

            editor?.let { ed ->
                GameEditOverlay(
                    ed,
                    onCancel = { editor = null },
                    onDone = {
                        app.games.save(ed.layout)
                        editor = null
                    },
                )
            }
        }
    }

    if (menu && !compact) {
        val inputReady = frameReady && phase == RemoteSession.Phase.Live && !access.viewOnly && !access.pending
        val close = { menu = false }
        SessionMenu(session, os, menuAtEnd, gameOn, menuTab, onDismiss = close, onDisconnect = { close(); confirmExit = true }) { page ->
            when (page) {
                SessionPage.QUICK -> {
                    QuickControls(
                        session, landscape, mode,
                        tablet = tablet, nativeTablet = nativeTablet, hostOs = os, hostReady = hello != null,
                        onMode = { mode = it; close() },
                        onFit = { view.fit(); close() },
                        onRotate = { close(); onRotate() },
                        onKeyboard = { close(); keyboardOpen.value = true },
                        onPip = onPip?.takeIf {
                            phase == RemoteSession.Phase.Live && frameReady && video != null && !access.pending && failedDecoder != quality.codec
                        }?.let { openPip ->
                            { close(); openPip() }
                        },
                        inputReady = inputReady,
                        navActions = if (settings.navKeys && inputReady) navActions else emptyList(),
                        extra = {
                            messages.forEach { (key, text) ->
                                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                                    NoticePill(text) { dismissed = dismissed + key }
                                }
                            }
                        },
                    )
                }
                SessionPage.VIDEO -> VideoCategoryPage(session, settings, app::updateSettings)
                SessionPage.AUDIO -> AudioPage(session)
                SessionPage.DISPLAYS -> {
                    val screens by session.displays.collectAsState()
                    if (screens.size > 1 && session.mode != RemoteSession.Mode.EXTENSION) Displays(session, onDone = close)
                    if (!access.viewOnly) {
                        SessionDisplayTools(session)
                        virtual?.let { VirtualDisplayRow(session, it) }
                        if (privacy != null) Privacy(session, os)
                    }
                }
                SessionPage.CLIPBOARD -> ClipboardActions(session, inputReady, onDone = close)
                SessionPage.FILES -> MobileFileCenter(session)
                SessionPage.MOUSE_TOUCH -> MouseTouchCategoryPage(session, os, settings, mouse, app::updateSettings)
                SessionPage.KEYBOARD -> KeyboardCategoryPage(
                    session, os, actions, settings, app::updateSettings, inputReady,
                    onSendCombo = { kb.chord(it); close() },
                    onSendAction = { session.system(it); close() },
                )
                SessionPage.GAME -> if (nativeTabletInput) {
                    MenuRow(stringResource(R.string.mode_trackpad), stringResource(R.string.tablet_touch_game_hint)) {
                        mode = UiMode.TRACKPAD
                    }
                } else {
                    GamePage(
                        session.deviceId,
                        onEdit = { layout ->
                            close()
                            app.games.setDevice(session.deviceId, on = true, layout = layout.id)
                            editor = view.newEditor(layout)
                        },
                        onClose = close,
                    )
                }
                SessionPage.GAMEPADS -> GamepadSection(session, os)
                SessionPage.NAVIGATION -> ToggleRow(
                    title = stringResource(R.string.nav_keys),
                    desc = stringResource(R.string.session_nav_hint),
                    checked = settings.navKeys,
                ) { v -> app.updateSettings { it.copy(navKeys = v) } }
                SessionPage.HELP -> GestureHelp(gm, nativeTabletInput)
            }
        }
    }

    if (confirmExit && !compact) {
        ConfirmDialog(
            title = stringResource(R.string.disconnect_title),
            text = stringResource(R.string.disconnect_text, name.ifBlank { Code.format(session.code) }),
            confirm = stringResource(R.string.disconnect),
            destructive = true,
            onDismiss = { confirmExit = false },
            onConfirm = {
                confirmExit = false
                onExit()
            },
        )
    }
}

/** 看过游戏按键的说明（Settings.tipsSeen） */
private const val GAME_TIPS = "game"

/** 画面上方“防窥模式没能打开”的提示（关掉了就记在 dismissed 里） */
private const val PRIVACY_NOTICE = "privacy"

// ───────────────────────────── 画面上方的状态信息 ─────────────────────────────

/**
 * 远程画面上方的状态信息（设置里打开）：走的路、编码格式、帧率、分辨率、码率、解码器、解码耗时、延迟、抖动、卡顿帧；
 * 还不知道的是 "--"。会话的状态自己取：每秒、每半秒都在变，放在 [PhoneSession] 里取的话整个画面跟着重组（关着也一样）。
 * 没有接着点击的东西，按在上面照样落到下面的画面上。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsHud(session: RemoteSession) {
    val stats by session.stats.collectAsState()
    val encoder by session.encoder.collectAsState()
    val decoder by session.decoderStats.collectAsState()
    val video by session.videoSize.collectAsState()
    val st = stats
    val dec = decoder
    val none = "--"
    val (w, h) = video ?: st?.takeIf { it.width > 0 }?.let { it.width to it.height } ?: (0 to 0)
    val link = st?.let { stringResource(if (it.direct) R.string.hud_path_direct else R.string.hud_path_relayed) } ?: none
    val codec = (dec?.codec ?: encoder?.codec)?.label ?: none
    val fps = st?.let { "%.1f fps".format(Locale.US, it.fps) } ?: none
    val resolution = if (w > 0) "$w×$h" else none
    val bitrate = st?.kbps?.takeIf { it > 0f }?.let {
        if (it >= 1000f) "%.1f Mbps".format(Locale.US, it / 1000f) else "${it.roundToInt()} kbps"
    } ?: none
    val hardware = dec?.let { stringResource(if (it.hardware) R.string.hud_decoder_hw else R.string.hud_decoder_sw) } ?: none
    val decodeTime = dec?.decodeMs?.let { "%.1f ms".format(Locale.US, it) } ?: none
    val rtt = st?.rttMs?.let { "${it.roundToInt()} ms" } ?: none
    val jitter = st?.jitterMs?.let { "%.1f ms".format(Locale.US, it) } ?: none
    val stall = st?.let { "%.1f%%".format(Locale.US, it.stallPct) } ?: none

    Box(
        Modifier
            .widthIn(max = 680.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            HudItem(stringResource(R.string.hud_connection), link)
            HudItem(stringResource(R.string.hud_codec), codec)
            HudItem(stringResource(R.string.hud_fps), fps)
            HudItem(stringResource(R.string.hud_resolution), resolution)
            HudItem(stringResource(R.string.hud_bitrate), bitrate)
            HudItem(stringResource(R.string.hud_decoder), hardware)
            HudItem(stringResource(R.string.hud_decode_time), decodeTime)
            HudItem(stringResource(R.string.hud_rtt), rtt)
            HudItem(stringResource(R.string.hud_jitter), jitter)
            HudItem(stringResource(R.string.hud_stall), stall)
        }
    }
}

/** A compact overlay observes only real transport measurements, never a simulated ping. */
@Composable
private fun CompactStatsHud(session: RemoteSession) {
    val stats by session.stats.collectAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.clip(shape).background(Color.Black.copy(alpha = 0.65f))
        .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
        .padding(horizontal = 8.dp, vertical = 4.dp)) {
        HudItem(stringResource(R.string.hud_rtt), stats?.rttMs?.let { "${it.roundToInt()} ms" } ?: "--")
    }
}

@Composable
private fun QuickQuality(session: RemoteSession) {
    val q by session.quality.collectAsState()
    val preset = Preset.match(q)
    val current = preset?.let { presetName(it) } ?: stringResource(R.string.quality_custom)
    SessionOptions(
        stringResource(R.string.session_quick_quality_current, current),
        listOf(Preset.BALANCED, Preset.SMOOTH, Preset.HD).map { it to presetName(it) },
        Preset.match(q),
    ) { preset -> session.setQuality(preset.quality(q.codec)) }
}

/** A plain heading above single-selection buttons: the heading is never a fourth option. */
@Composable
private fun <T> SessionOptions(heading: String, choices: List<Pair<T, String>>, current: T?, select: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = SessionControlMetrics.gap),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(heading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SessionChoiceGrid(choices, choices.firstOrNull { it.first == current }, label = { it.second }) { select(it.first) }
    }
}

@Composable
private fun HudItem(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$label: ",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 1,
        )
        Text(
            value,
            color = Color.White,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

// ───────────────────────────── 菜单 ─────────────────────────────

@Composable
private fun QuickControls(
    session: RemoteSession,
    landscape: Boolean,
    mode: UiMode,
    tablet: Boolean,
    nativeTablet: Boolean,
    hostOs: OsKind,
    hostReady: Boolean,
    onMode: (UiMode) -> Unit,
    onFit: () -> Unit,
    onRotate: () -> Unit,
    onKeyboard: () -> Unit,
    onPip: (() -> Unit)?,
    inputReady: Boolean,
    navActions: List<SystemAction>,
    extra: @Composable () -> Unit,
) {
    val audioOn by session.audioOn.collectAsState()
    val extension by session.extensionDisplay.collectAsState()
    val rotateFromLandscape = extension?.takeIf { it.canRotate }?.size?.landscape ?: landscape
    val access by session.access.collectAsState()

    val audioError by session.audioError.collectAsState()
    val notices by session.notices.collectAsState()
    val audioFailed = audioOn && (audioError != null || notices["audio"] != null)
    val micState by session.micState.collectAsState()
    val micEnabled by session.micEnabled.collectAsState()
    val micCapturing by session.micCapturing.collectAsState()
    val micError by session.micError.collectAsState()
    val showMic = !access.viewOnly && micState != null && micState != MicState.UNSUPPORTED
    val toggleMic = rememberMicToggle(session)

    val soundButton: @Composable (Modifier, Boolean) -> Unit = { cell, stacked ->
        Action(
            when {
                audioFailed -> Icons.Outlined.WarningAmber
                audioOn -> Icons.AutoMirrored.Outlined.VolumeUp
                else -> Icons.AutoMirrored.Outlined.VolumeOff
            },
            stringResource(when {
                audioOn && audioError != null -> R.string.session_audio_retry
                audioFailed -> R.string.session_audio_problem
                audioOn -> R.string.menu_sound_on
                else -> R.string.menu_sound_off
            }),
            cell, active = audioOn && !audioFailed, stacked = stacked,
        ) { session.setAudio(!audioOn || audioError != null) }
    }
    val rotateButton: @Composable (Modifier, Boolean) -> Unit = { cell, stacked ->
        Action(if (rotateFromLandscape) Icons.Outlined.StayCurrentPortrait else Icons.Outlined.StayCurrentLandscape,
            stringResource(if (rotateFromLandscape) R.string.menu_to_portrait else R.string.menu_to_landscape),
            cell, stacked = stacked, onClick = onRotate)
    }

    Spacer(Modifier.height(SessionControlMetrics.inset))
    if (showMic) {
        QuickRow(minRowWidth = 154.dp) { cell, stacked ->
            Action(Icons.Outlined.Keyboard, stringResource(R.string.menu_keyboard), cell,
                stacked = stacked, enabled = inputReady, onClick = onKeyboard)
            soundButton(cell, stacked)
        }
        Spacer(Modifier.height(SessionControlMetrics.gap))
        QuickRow(minRowWidth = 154.dp) { cell, stacked ->
            MicQuickAction(
                state = micState,
                enabled = micEnabled,
                capturing = micCapturing,
                error = micError,
                modifier = cell,
                stacked = stacked,
                onClick = { toggleMic(!micEnabled) },
            )
            rotateButton(cell, stacked)
        }
    } else {
        QuickRow(minRowWidth = if (access.viewOnly) 154.dp else 224.dp) { cell, stacked ->
            if (!access.viewOnly) {
                Action(Icons.Outlined.Keyboard, stringResource(R.string.menu_keyboard), cell,
                    stacked = stacked, enabled = inputReady, onClick = onKeyboard)
            }
            soundButton(cell, stacked)
            rotateButton(cell, stacked)
        }
    }
    if (navActions.isNotEmpty()) AndroidNavBar(navActions, session::system, Modifier)
    if (!access.viewOnly) {
        Spacer(Modifier.height(SessionControlMetrics.gap))
        val trackpadHint = stringResource(R.string.mode_trackpad_short)
        val touchHint = stringResource(when {
            nativeTablet -> R.string.mode_touch_tablet_short
            session.os == OsKind.ANDROID -> R.string.mode_touch_phone_short
            else -> R.string.mode_touch_short
        })
        QuickRow(minRowWidth = 204.dp, choices = true) { cell, _ ->
            ModeCard(Icons.Outlined.Mouse, stringResource(R.string.mode_trackpad), trackpadHint, mode == UiMode.TRACKPAD, cell) {
                onMode(UiMode.TRACKPAD)
            }
            val touchTitle = stringResource(if (nativeTablet) R.string.mode_tablet else R.string.mode_touch)
            ModeCard(Icons.Outlined.TouchApp, touchTitle, touchHint, mode == UiMode.TOUCH, cell) {
                onMode(UiMode.TOUCH)
            }
        }
        if (tablet && hostReady && !nativeTablet) {
            Text(
                stringResource(if (hostOs == OsKind.WINDOWS) R.string.tablet_touch_upgrade else R.string.tablet_touch_unsupported),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp),
            )
        }
    }
    val transfer by session.receiveQueue.state.collectAsState()
    var confirmPip by remember(onPip != null) { mutableStateOf(false) }
    Spacer(Modifier.height(SessionControlMetrics.gap))
    QuickRow(minRowWidth = if (onPip == null) 0.dp else 204.dp) { cell, _ ->
        SessionControlCell(
            stringResource(R.string.menu_fit), cell, icon = Icons.Outlined.AspectRatio,
            tier = QuickCellTier.MODE, detail = stringResource(R.string.session_fit_hint), onClick = onFit,
        )
        if (onPip != null) {
            SessionControlCell(
                stringResource(R.string.session_pip), cell, icon = Icons.Outlined.PictureInPictureAlt,
                tier = QuickCellTier.MODE, detail = stringResource(R.string.session_pip_hint),
            ) {
                if (session.receiveQueue.state.value.busy) confirmPip = true else onPip()
            }
        }
    }
    if (onPip != null && confirmPip) ConfirmDialog(
        title = stringResource(R.string.session_pip),
        text = stringResource(R.string.session_pip_stops_transfer),
        confirm = stringResource(R.string.session_pip_continue),
        destructive = true,
        onDismiss = { confirmPip = false },
        onConfirm = { confirmPip = false; onPip() },
    )
    QuickQuality(session)
    if (access.locked != null) {
        val colors = MaterialTheme.colorScheme
        ToggleRow(
            title = stringResource(R.string.view_only),
            desc = stringResource(when {
                access.pending -> R.string.session_access_pending
                access.locked == true -> R.string.view_only_locked
                transfer.busy && !access.viewOnly -> R.string.session_view_stops_transfer
                else -> R.string.view_only_hint
            }),
            checked = access.viewOnly,
            modifier = Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (access.viewOnly) colors.primary.copy(alpha = 0.16f) else colors.onSurface.copy(alpha = 0.075f)),
            enabled = access.locked == false && !access.pending,
            icon = if (access.locked == true) Icons.Outlined.Lock else Icons.Outlined.Visibility,
            horizontalPadding = 12.dp,
            onChange = session::setViewOnly,
        )
    }
    extra()
    HorizontalDivider(Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 8.dp))
    val hostName by session.hostName.collectAsState()
    val safety by session.safety.collectAsState()
    val stats by session.stats.collectAsState()
    Text(hostName.ifBlank { Code.format(session.code) }, Modifier.padding(horizontal = 16.dp),
        style = MaterialTheme.typography.titleSmall)
    safety?.let {
        Text(stringResource(R.string.session_safety, it), Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall)
    }
    val ctx = LocalContext.current
    stats?.route?.let { Messages.routeDetails(ctx, it) }?.let { description ->
        Text(description, Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SessionDisplayTools(session: RemoteSession) {
    val extension by session.extensionDisplay.collectAsState()
    extension?.takeIf { it.state == ExtensionState.ON }?.let { display ->
        if (display.positionSupported) {
            ExtensionPositionPicker(display.size.position, display.canMove,
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), session::positionExtension)
        }
        if (display.canRotate) {
            ToggleRow(
                title = stringResource(R.string.extension_auto),
                desc = "${display.size.width} × ${display.size.height} px",
                checked = display.size.follow,
                onChange = session::followExtension,
            )
        }
        if (display.shared || !display.positionSupported) {
            Text(
                stringResource(if (display.shared) R.string.extension_shared else R.string.extension_update),
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun AudioPage(session: RemoteSession) {
    val audioOn by session.audioOn.collectAsState()
    val hostMute by session.hostMute.collectAsState()
    val avSyncOn by session.avSyncOn.collectAsState()
    val audioError by session.audioError.collectAsState()
    val notices by session.notices.collectAsState()
    val ctx = LocalContext.current
    val failure = when {
        !audioOn -> null
        audioError != null -> stringResource(R.string.audio_playback_failed, audioError.orEmpty())
        else -> notices["audio"]?.let { Messages.notice(ctx, it, session.os) }
    }
    ToggleRow(
        title = stringResource(R.string.session_play_system_audio),
        checked = audioOn,
        desc = failure ?: stringResource(R.string.session_play_system_hint),
        warning = failure != null,
        onChange = session::setAudio,
    )
    if (audioOn && audioError != null) {
        TextButton(onClick = { session.setAudio(true) }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.session_audio_retry))
        }
    }
    ToggleRow(
        title = stringResource(R.string.av_sync),
        desc = stringResource(R.string.av_sync_desc),
        checked = avSyncOn,
        enabled = audioOn && failure == null,
        onChange = session::setAvSync,
    )
    hostMute?.let {
        HorizontalDivider(Modifier.padding(horizontal = SessionControlMetrics.inset))
        ToggleRow(
            title = stringResource(R.string.session_mute_speakers),
            desc = stringResource(if (it.failed) R.string.host_mute_failed else R.string.host_mute_desc),
            checked = it.on,
            warning = it.failed,
            onChange = session::setHostMute,
        )
    }
    MicForwardingRow(session)
}

/** 麦克风开关回调：开启前检查并申请系统录音权限 */
@Composable
private fun rememberMicToggle(session: RemoteSession): (Boolean) -> Unit {
    val ctx = LocalContext.current
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) session.setMicEnabled(true) else session.markMicPermissionDenied()
    }
    return { on ->
        if (!on) {
            session.setMicEnabled(false)
        } else if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            session.setMicEnabled(true)
        } else {
            requestPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** 侧边栏快捷麦克风开关按钮（与声音开关一致：点一下开启转发，再点关闭） */
@Composable
internal fun MicQuickAction(
    state: MicState?,
    enabled: Boolean,
    capturing: Boolean,
    error: app.airhand.android.controller.MicCapture.Error?,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
    onClick: () -> Unit,
) {
    val problem = Messages.micHasProblem(state, enabled, error)
    val preparing = enabled && !problem && (state == MicState.PREPARING || (state == MicState.READY && !capturing))
    val icon = when {
        problem -> Icons.Outlined.WarningAmber
        enabled -> Icons.Outlined.Mic
        else -> Icons.Outlined.MicOff
    }
    val label = stringResource(when {
        problem -> R.string.menu_mic_problem
        preparing -> R.string.menu_mic_preparing
        enabled -> R.string.menu_mic_on
        else -> R.string.menu_mic_off
    })
    Action(icon, label, modifier, active = enabled && !problem, stacked = stacked, onClick = onClick)
}

/** 音频设置页的麦克风转发开关（保留详细说明与排障提示） */
@Composable
private fun MicForwardingRow(session: RemoteSession) {
    val access by session.access.collectAsState()
    val micState by session.micState.collectAsState()
    if (access.viewOnly || micState == null || micState == MicState.UNSUPPORTED) return
    val micEnabled by session.micEnabled.collectAsState()
    val micCapturing by session.micCapturing.collectAsState()
    val micError by session.micError.collectAsState()
    val micDetail by session.micDetail.collectAsState()
    val toggleMic = rememberMicToggle(session)
    MicForwardingControl(
        state = micState,
        enabled = micEnabled,
        capturing = micCapturing,
        error = micError,
        detail = micDetail,
        os = session.os,
        onToggle = toggleMic,
    )
}

/** 音频页麦克风转发开关的纯渲染组件（生产音频页与 debug 离线预览共用） */
@Composable
internal fun MicForwardingControl(
    state: MicState?,
    enabled: Boolean,
    capturing: Boolean,
    error: app.airhand.android.controller.MicCapture.Error?,
    detail: String?,
    os: OsKind,
    onToggle: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val warning = Messages.micHasProblem(state, enabled, error)
    val desc = Messages.micHint(ctx, state, enabled, capturing, error, detail, os)
    HorizontalDivider(Modifier.padding(horizontal = SessionControlMetrics.inset))
    ToggleRow(
        title = stringResource(R.string.mic_send),
        desc = desc,
        checked = enabled,
        warning = warning,
        onChange = onToggle,
    )
}

/** 窄侧栏或大字体下改成整行按钮，图标移到文字旁边。 */
@Composable
private fun QuickRow(minRowWidth: Dp, choices: Boolean = false, content: @Composable (cell: Modifier, stacked: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset)
        .then(if (choices) Modifier.selectableGroup() else Modifier)) {
        if (maxWidth < minRowWidth * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content(Modifier.fillMaxWidth(), true) }
        } else {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                content(Modifier.weight(1f).fillMaxHeight(), false)
            }
        }
    }
}

@Composable
private fun ModeCard(icon: ImageVector, title: String, desc: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    SessionControlCell(title, modifier, selected = selected, role = Role.RadioButton,
        icon = icon, tier = QuickCellTier.MODE, detail = desc, onClick = onClick)
}

@Composable
private fun Action(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    stacked: Boolean,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    SessionControlCell(label, modifier, selected = active, enabled = enabled, icon = icon,
        tier = QuickCellTier.TOOL, inlineIcon = stacked, onClick = onClick)
}

/** 控制 Mac 时互换外接键盘的 Ctrl 和 ⌘：只换键盘上的键，下面的快捷键和键盘上方的特殊键不变。按设备记住 */
@Composable
private fun SwapCtrlCommand(session: RemoteSession) {
    val on by session.swapCtrlCommand.collectAsState()
    ToggleRow(
        title = stringResource(R.string.swap_ctrl_command),
        desc = stringResource(R.string.swap_ctrl_command_desc),
        checked = on,
        onChange = session::setSwapCtrlCommand,
    )
    HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
}

/** Never reorder a user's layout to fill a gap before a long shortcut. */
internal fun shortcutRows(labelWidths: List<Int>, halfCellTextWidth: Int): List<IntRange> = buildList {
    var index = 0
    while (index < labelWidths.size) {
        val pair = index < labelWidths.lastIndex && labelWidths[index] <= halfCellTextWidth &&
            labelWidths[index + 1] <= halfCellTextWidth
        val next = index + if (pair) 2 else 1
        add(index until next)
        index = next
    }
}

/**
 * 快捷键（控制电脑时）：菜单与键盘面板共用等宽按钮，编辑时才显示列表。
 * 两处都能添加、编辑（点名字改名字和按键、上下移、删自己加的）；按被控端的系统分开存，两处看的是同一份（[ShortcutStore]）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Shortcuts(
    os: OsKind, onSend: (List<String>) -> Unit, canSend: Boolean = true,
    availableWidth: Dp = LocalSessionBodyWidth.current,
) {
    if (!ShortcutDefaults.supports(os)) return
    val store = AirhandApp.instance.shortcuts
    val saved by store.flow.collectAsState()
    val profile = saved.profile(os)
    val items = saved.list(os, profile)
    val context = LocalContext.current
    val labels = remember(os, profile) { ShortcutProfiles.presets(os, profile).associate { it.id to it.label } }
    fun defaultName(item: SavedShortcut): String? = labels[item.id]?.let { context.getString(it) }
    fun name(item: SavedShortcut): String = item.title ?: defaultName(item) ?: item.id
    var editing by remember(os, profile) { mutableStateOf(false) }
    var selected by remember(os, profile) { mutableStateOf<SavedShortcut?>(null) }
    var resetting by remember(os, profile) { mutableStateOf(false) }
    fun move(index: Int, by: Int) = store.save(os, profile, items.toMutableList().apply { add(index + by, removeAt(index)) })

    Column(Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp)) {
        SessionChoiceGrid(ShortcutProfile.entries, profile, label = { stringResource(it.label) }) {
            store.select(os, it)
        }
    }
    if (items.isEmpty()) {
        Text(stringResource(R.string.shortcut_profile_empty), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    if (!editing) {
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp)
        val half = (availableWidth - SessionControlMetrics.inset * 2 - SessionControlMetrics.gap) / 2
        val cellText = with(LocalDensity.current) { (half - 22.dp).roundToPx() }
        val names = items.map(::name)
        val widths = names.map { measurer.measure(it, style).size.width }
        for (indices in shortcutRows(widths, cellText)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(SessionControlMetrics.gap),
            ) {
                indices.forEach { index ->
                    Key(names[index], feedback = true, enabled = canSend, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        onSend(items[index].codes)
                    }
                }
            }
        }
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = { selected = SavedShortcut.custom() }) { Text(stringResource(R.string.shortcut_add)) }
        if (editing) TextButton(onClick = { resetting = true }) { Text(stringResource(R.string.shortcut_profile_reset)) }
        TextButton(onClick = { editing = !editing }) {
            Text(stringResource(if (editing) R.string.shortcut_done else R.string.shortcut_edit))
        }
    }
    if (editing) items.forEachIndexed { index, item ->
        val title = @Composable { cell: Modifier ->
            Text(
                name(item), style = MaterialTheme.typography.bodyLarge,
                modifier = cell.clickable(role = Role.Button) { selected = item }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 12.dp),
            )
        }
        val actions = @Composable {
            IconButton(onClick = { move(index, -1) }, enabled = index > 0) {
                Icon(Icons.Outlined.ArrowUpward, stringResource(R.string.shortcut_move_up))
            }
            IconButton(onClick = { move(index, 1) }, enabled = index < items.lastIndex) {
                Icon(Icons.Outlined.ArrowDownward, stringResource(R.string.shortcut_move_down))
            }
            if (item.custom || profile != ShortcutProfile.SYSTEM) {
                IconButton(onClick = { store.save(os, profile, items.filterNot { it.id == item.id }) }) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.delete))
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
        val row = Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset)
        if (availableWidth < 300.dp * LocalDensity.current.fontScale) {
            Column(row) {
                title(Modifier.fillMaxWidth())
                Row(Modifier.align(Alignment.End)) { actions() }
            }
        } else {
            Row(row, verticalAlignment = Alignment.CenterVertically) {
                title(Modifier.weight(1f))
                actions()
            }
        }
    }
    if (resetting) {
        ConfirmDialog(
            title = stringResource(R.string.shortcut_profile_reset),
            text = stringResource(R.string.shortcut_profile_reset_confirmation, stringResource(profile.label)),
            confirm = stringResource(R.string.shortcut_profile_reset),
            onDismiss = { resetting = false },
            onConfirm = {
                store.reset(os, profile)
                resetting = false
            },
        )
    }
    selected?.let { item ->
        ShortcutDialog(
            os,
            item,
            isNew = items.none { it.id == item.id },
            defaultName = defaultName(item),
            onDismiss = { selected = null },
            onSave = { changed ->
                store.save(os, profile, if (items.any { it.id == changed.id }) items.map { if (it.id == changed.id) changed else it } else items + changed)
                selected = null
            },
        )
    }
}

/** 添加 / 编辑一个快捷键：名字和按键（选键时名字还空着就先填上按键）。名字和内置的一样时不存，换了语言跟着变 */
@Composable
private fun ShortcutDialog(
    os: OsKind,
    item: SavedShortcut,
    isNew: Boolean,
    defaultName: String?,
    onDismiss: () -> Unit,
    onSave: (SavedShortcut) -> Unit,
) {
    val context = LocalContext.current
    val text: (Int) -> String = { context.getString(it) }
    fun keysName(codes: List<String>) = codes.joinToString("+") { keyLabel(it, os == OsKind.MAC, text) }
    var title by remember { mutableStateOf(item.title ?: defaultName.orEmpty()) }
    var codes by remember { mutableStateOf(item.codes) }
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        KeyPicker(
            initial = codes,
            onStick = null,
            onPick = {
                codes = SavedShortcut.ordered(it)
                if (title.isBlank()) title = keysName(codes)
                picking = false
            },
            onDismiss = { picking = false },
            keyboardOnly = true,
            macKeys = os == OsKind.MAC,
            maxKeys = SavedShortcut.MAX_KEYS,
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.shortcut_add else R.string.shortcut_edit)) },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.shortcut_name)) },
                    singleLine = true,
                )
                TextButton(onClick = { picking = true }) {
                    Text(if (codes.isEmpty()) stringResource(R.string.shortcut_pick) else keysName(codes))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val name = title.trim()
                    onSave(item.copy(title = name.takeUnless { it == defaultName }, codes = codes))
                },
                enabled = title.isNotBlank() && SavedShortcut.validCodes(codes),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 系统操作的名字 */
@Composable
fun actionLabel(a: SystemAction): String = stringResource(
    when (a) {
        SystemAction.BACK -> R.string.action_back
        SystemAction.HOME -> R.string.action_home
        SystemAction.RECENTS -> R.string.action_recents
        SystemAction.NOTIFICATIONS -> R.string.action_notifications
        SystemAction.QUICK_SETTINGS -> R.string.action_quick_settings
        SystemAction.SCREENSHOT -> R.string.action_screenshot
        SystemAction.LOCK_SCREEN -> R.string.action_lock_screen
        SystemAction.POWER_MENU -> R.string.action_power_menu
        SystemAction.VOLUME_UP -> R.string.action_volume_up
        SystemAction.VOLUME_DOWN -> R.string.action_volume_down
    },
)

@Composable
private fun SystemActions(actions: List<SystemAction>, inputReady: Boolean, onSend: (SystemAction) -> Unit) {
    var lockConfirmation by remember(inputReady) { mutableStateOf(false) }
    if (lockConfirmation && inputReady && SystemAction.LOCK_SCREEN in actions) {
        ConfirmDialog(
            title = actionLabel(SystemAction.LOCK_SCREEN),
            text = stringResource(R.string.session_confirm_lock),
            confirm = actionLabel(SystemAction.LOCK_SCREEN),
            onDismiss = { lockConfirmation = false },
            onConfirm = { lockConfirmation = false; onSend(SystemAction.LOCK_SCREEN) },
        )
    }
    actions.forEach { a ->
        Text(
            actionLabel(a),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = inputReady, role = Role.Button) {
                    if (a == SystemAction.LOCK_SCREEN) lockConfirmation = true else onSend(a)
                }
                .heightIn(min = SessionControlMetrics.height)
                .padding(horizontal = SessionControlMetrics.inset, vertical = 14.dp),
            color = if (inputReady) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Displays(session: RemoteSession, onDone: () -> Unit) {
    val displays by session.displays.collectAsState()
    val current by session.currentDisplay.collectAsState()
    displays.forEach { d ->
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    session.selectDisplay(d.index)
                    onDone()
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = d.index == current, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    stringResource(R.string.display_n, d.index + 1) + if (d.primary) " · " + stringResource(R.string.display_primary) else "",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text("${d.width} × ${d.height}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun VideoCategoryPage(
    session: RemoteSession,
    settings: Settings,
    onUpdate: ((Settings) -> Settings) -> Unit,
) {
    val q by session.quality.collectAsState()
    val hello by session.hello.collectAsState()
    val encoder by session.encoder.collectAsState()
    QualityControls(
        q = q,
        preferred = Codec.fromWire(settings.codec),
        available = if (hello != null) session.usableCodecs() else emptyList(),
        onQuality = session::setQuality,
        onCodec = session::setCodec,
        inSession = true,
        onSaveDefault = if (settings.quality(q.codec) != q) session::saveCurrentQualityAsDefault else null,
    )
    encoder?.let { e ->
        Text(
            stringResource(R.string.encoder_info, e.codec.label, e.width, e.height, e.name, stringResource(if (e.hardware) R.string.hardware else R.string.software)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
    HorizontalDivider(Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 8.dp))
    SessionOptions(
        stringResource(R.string.show_stats),
        listOf(0 to stringResource(R.string.session_hud_off),
            1 to stringResource(R.string.session_stats_compact), 2 to stringResource(R.string.session_stats_full)),
        if (!settings.showStats) 0 else if (settings.compactStats) 1 else 2,
    ) { mode -> onUpdate { it.copy(showStats = mode != 0, compactStats = if (mode == 0) it.compactStats else mode == 1) } }
    if (session.extension == null) ToggleRow(
        title = stringResource(R.string.auto_rotate),
        desc = stringResource(R.string.auto_rotate_desc),
        checked = settings.autoRotate,
    ) { v -> onUpdate { it.copy(autoRotate = v) } }
}

/** 虚拟鼠标独立于游戏方案，两个菜单入口编辑同一份偏好。 */
@Composable
private fun VirtualMouseOptions(code: String, mouse: VirtualMouse) {
    fun save(next: VirtualMouse) = AirhandApp.instance.games.setDevice(code, mouse = next)
    ToggleRow(
        title = stringResource(R.string.virtual_mouse),
        desc = stringResource(R.string.virtual_mouse_desc),
        checked = mouse.enabled,
    ) { save(mouse.copy(enabled = it)) }
    if (mouse.enabled) {
        val size = VirtualMouse.SIZE
        val opacity = VirtualMouse.OPACITY
        PercentSliderRow(stringResource(R.string.game_size), mouse.size, size.first, size.last, 5, VirtualMouse().size) { save(mouse.copy(size = it)) }
        PercentSliderRow(stringResource(R.string.game_opacity), mouse.opacity, opacity.first, opacity.last, 5, VirtualMouse().opacity) { save(mouse.copy(opacity = it)) }
    }
}

/** 鼠标与触控（虚拟鼠标、锁定鼠标、本地光标、外接鼠标滚轮、屏幕双指滑动） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MouseTouchCategoryPage(
    session: RemoteSession,
    os: OsKind,
    settings: Settings,
    mouse: VirtualMouse,
    onUpdate: ((Settings) -> Settings) -> Unit,
) {
    val mouseLock by session.mouseLock.collectAsState()
    val lockable = os != OsKind.ANDROID && os != OsKind.IOS

    MenuSection(stringResource(R.string.scroll_section_touch))
    PercentSliderRow(
        label = stringResource(R.string.touch_scroll_speed),
        value = settings.touchScrollSpeed,
        min = Settings.TOUCH_SCROLL_MIN,
        max = Gestures.maxScrollPercent(LocalDensity.current.density, Settings.TOUCH_SCROLL_STEP),
        step = Settings.TOUCH_SCROLL_STEP,
        defaultValue = Settings().touchScrollSpeed,
    ) { v -> onUpdate { it.copy(touchScrollSpeed = v) } }
    ToggleRow(
        title = stringResource(R.string.touch_scroll_fling),
        desc = stringResource(R.string.touch_scroll_fling_desc),
        checked = settings.touchScrollFling,
    ) { v -> onUpdate { it.copy(touchScrollFling = v) } }
    if (lockable) VirtualMouseOptions(session.deviceId, mouse)
    ToggleRow(
        title = stringResource(R.string.local_cursor),
        desc = stringResource(R.string.local_cursor_desc),
        checked = settings.localCursor,
    ) { v -> onUpdate { it.copy(localCursor = v) } }

    var external by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { external = !external }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(if (external) R.string.session_external_hide else R.string.session_external_show))
    }
    if (lockable && (external || mouseLock)) {
        ToggleRow(
            title = stringResource(if (mouseLock) R.string.menu_mouse_lock_on else R.string.menu_mouse_lock_off),
            desc = stringResource(R.string.menu_mouse_lock_desc),
            checked = mouseLock,
        ) { v -> session.mouseLock.value = v }
    }
    if (external) {
        MenuSection(stringResource(R.string.scroll_section_mouse))
        PercentSliderRow(
            label = stringResource(R.string.wheel_speed),
            value = settings.wheelSpeed,
            min = Settings.WHEEL_SPEED_MIN,
            max = Settings.WHEEL_SPEED_MAX,
            step = Settings.WHEEL_SPEED_STEP,
            defaultValue = Settings().wheelSpeed,
        ) { v -> onUpdate { it.copy(wheelSpeed = v) } }
        Text(
            stringResource(R.string.wheel_mode),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 4.dp),
        )
        FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WheelMode.entries.forEach { m ->
                FilterChip(
                    selected = settings.wheelMode == m,
                    onClick = { onUpdate { it.copy(wheelMode = m) } },
                    label = { Text(wheelModeName(m)) },
                )
            }
        }
        Text(
            wheelModeDesc(settings.wheelMode),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
        )
        ToggleRow(
            title = stringResource(R.string.smooth_wheel),
            desc = stringResource(R.string.smooth_wheel_desc),
            checked = settings.smoothWheel,
        ) { v -> onUpdate { it.copy(smoothWheel = v) } }
        ToggleRow(
            title = stringResource(R.string.reverse_wheel),
            desc = stringResource(R.string.reverse_wheel_desc),
            checked = settings.reverseWheel,
        ) { v -> onUpdate { it.copy(reverseWheel = v) } }
    }
}

/** 键盘与输入（双击侧边线开关键盘、Mac 互换 Ctrl/⌘、快捷键/系统操作） */
@Composable
private fun KeyboardCategoryPage(
    session: RemoteSession,
    os: OsKind,
    actions: List<SystemAction>,
    settings: Settings,
    onUpdate: ((Settings) -> Settings) -> Unit,
    inputReady: Boolean,
    onSendCombo: (List<String>) -> Unit,
    onSendAction: (SystemAction) -> Unit,
) {
    if (!inputReady) WaitingForInput()
    if (actions.isNotEmpty()) {
        SystemActions(actions, inputReady, onSendAction)
    } else {
        Shortcuts(os, onSendCombo, canSend = inputReady)
    }

    HorizontalDivider(Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 8.dp))
    ToggleRow(
        title = stringResource(R.string.double_tap_keyboard),
        desc = stringResource(R.string.double_tap_keyboard_desc),
        checked = settings.doubleTapKeyboard,
    ) { v -> onUpdate { it.copy(doubleTapKeyboard = v) } }

    MenuSection(stringResource(R.string.hardware_keys_section))
    if (os == OsKind.MAC) SwapCtrlCommand(session)
    ExternalKeyboardCapture()
}

@Composable
private fun WaitingForInput() {
    Text(
        stringResource(R.string.session_waiting_pointer_paused),
        modifier = Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 外接键盘的 Win 键和组合键：Android 会在应用之前把 Win 键拿走，只有无障碍服务的按键过滤能先拿到。
 * 仅在可操作且聚焦的会话请求过滤；没开就引导去系统设置打开（同一个服务也被“共享本机”的远程操作用着）。
 */
@Composable
private fun ExternalKeyboardCapture() {
    val connected by InputService.connected.collectAsState()
    var guide by remember { mutableStateOf(false) }
    if (connected) {
        Text(
            stringResource(R.string.hardware_keys_ready),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
        )
    } else {
        MenuRow(stringResource(R.string.session_keyboard_service_off), stringResource(R.string.hardware_keys_enable_desc)) {
            guide = true
        }
    }
    if (guide) AccessibilityGuide(onDismiss = { guide = false })
}

/**
 * 手柄：对方说了它能不能接才显示（和桌面版工具栏的手柄菜单一样）：开关、现在怎么样（接不了的话为什么）、
 * 这里用过的手柄
 */
@Composable
private fun GamepadSection(session: RemoteSession, os: OsKind) {
    val state by session.gamepadState.collectAsState()
    val detail by session.gamepadDetail.collectAsState()
    val enabled by session.gamepadEnabled.collectAsState()
    val pads by session.localPads.collectAsState()
    val s = state ?: return
    val ctx = LocalContext.current
    ToggleRow(
        title = stringResource(R.string.gamepad_toggle),
        desc = Messages.gamepadHint(ctx, s, os, detail),
        checked = enabled,
        warning = s != GamepadSupport.READY,
        onChange = session::setGamepadEnabled,
    )
    MenuSection(stringResource(R.string.session_gamepad_devices, pads.size))
    Text(
        if (pads.isEmpty()) {
            stringResource(R.string.gamepad_none)
        } else {
            pads.joinToString("\n") {
                ctx.getString(if (it.rumble) R.string.gamepad_item else R.string.gamepad_no_rumble, it.pad + 1, it.name)
            }
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

/** 菜单二级页里的一节：分隔线加标题 */
@Composable
private fun MenuSection(title: String) {
    HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp),
    )
}

/**
 * 百分比滑块（[min]..[max]，按 [step] 取整）。拖动时只改显示的值，松手才交给 [onChange]：
 * 设置每改一次就写一次文件，拖一下不该写几十次
 */
@Composable
private fun PercentSliderRow(label: String, value: Int, min: Int, max: Int, step: Int, defaultValue: Int? = null, onChange: (Int) -> Unit) {
    var shown by remember(value, min, max) { mutableIntStateOf(value.coerceIn(min, max)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.percent, shown),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = shown.toFloat(),
            onValueChange = { shown = snapPercent(it, min, max, step) },
            onValueChangeFinished = { if (shown != value) onChange(shown) },
            valueRange = min.toFloat()..max.toFloat(),
        )
        defaultValue?.takeIf { it in min..max }?.let { default ->
            TextButton(onClick = { shown = default; onChange(default) }, enabled = shown != default) {
                Text(stringResource(R.string.session_restore_percent, default))
            }
        }
    }
}

@Composable
private fun ClipboardActions(session: RemoteSession, inputReady: Boolean, onDone: () -> Unit) {
    val app = AirhandApp.instance
    val ctx = LocalContext.current
    fun withText(f: (String) -> Unit) {
        val t = app.clipboard.read()
        if (t.isNullOrEmpty()) {
            android.widget.Toast.makeText(ctx, R.string.problem_no_clipboard_text, android.widget.Toast.LENGTH_SHORT).show()
        } else {
            f(t)
            onDone()
        }
    }
    if (!inputReady) WaitingForInput()
    MenuRow(stringResource(R.string.clipboard_send), stringResource(R.string.clipboard_send_desc),
        enabled = inputReady, icon = Icons.Outlined.ContentPaste) {
        withText {
            session.sendClipboard(it)
            android.widget.Toast.makeText(ctx, R.string.clipboard_sent, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    MenuRow(stringResource(R.string.clipboard_type), stringResource(R.string.clipboard_type_desc),
        enabled = inputReady, icon = Icons.Outlined.Keyboard) {
        withText { session.typeText(it) }
    }

}

/**
 * 防窥模式：对方所有的显示器黑屏、键盘鼠标不起作用，只有控制端看得到、操作得了（和桌面版工具栏的盾牌菜单一样）。
 * 开关下面写着现在怎么样：正在打开、开着、没能打开的原因、开不了的原因
 */
@Composable
private fun Privacy(session: RemoteSession, os: OsKind) {
    val state by session.privacyState.collectAsState()
    val detail by session.privacyDetail.collectAsState()
    // 会话断了：对方还没重新说（重连上了接着显示，要不要开着已经在握手里告诉它了）
    val s = state ?: run {
        Text(
            stringResource(R.string.session_reconnecting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        return
    }
    val mac = os == OsKind.MAC
    val hint = when (s) {
        PrivacyState.UNAVAILABLE -> stringResource(if (mac) R.string.privacy_unavailable_mac else R.string.privacy_unavailable)
        PrivacyState.NOT_ALLOWED -> stringResource(R.string.privacy_not_allowed)
        PrivacyState.STARTING -> stringResource(if (mac) R.string.privacy_starting_mac else R.string.privacy_starting)
        PrivacyState.ON -> stringResource(R.string.privacy_on)
        PrivacyState.SCREEN_ONLY -> stringResource(R.string.privacy_screen_only)
        PrivacyState.FAILED -> stringResource(R.string.privacy_failed, detail ?: "—")
        PrivacyState.OFF -> stringResource(if (mac) R.string.privacy_off_mac else R.string.privacy_off)
    }
    ToggleRow(
        title = stringResource(R.string.privacy_toggle),
        desc = hint,
        checked = s.active,
        enabled = s.usable,
        warning = s == PrivacyState.FAILED,
        onChange = session::setPrivacy,
    )
    if (s.usable) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
        Text(
            stringResource(R.string.privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun MenuRow(
    title: String,
    desc: String,
    enabled: Boolean = true,
    icon: ImageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp)
            .clip(SessionControlMetrics.shape)
            .background(colors.onSurface.copy(alpha = 0.065f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = SessionControlMetrics.height)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.55f))
            Text(desc, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) colors.primary else colors.onSurfaceVariant)
    }
}

// ───────────────────────────── 手势说明 ─────────────────────────────

private fun gestureList(mode: Gestures.Mode, nativeTablet: Boolean): List<Pair<Int, Int>> = if (nativeTablet) listOf(
    R.string.g_tap to R.string.g_click_there,
    R.string.g_slide to R.string.g_tablet_swipe,
    R.string.g_long_press to R.string.g_tablet_hold,
    R.string.g_fingers to R.string.g_fingers_desc,
    R.string.g_menu_keyboard to R.string.g_keyboard,
) else when (mode) {
    Gestures.Mode.TRACKPAD -> listOf(
        R.string.g_slide to R.string.g_move_pointer,
        R.string.g_tap to R.string.g_left_click,
        R.string.g_hold_release to R.string.g_right_click,
        R.string.g_hold_slide to R.string.g_drag,
        R.string.g_two_tap to R.string.g_right_click,
        R.string.g_two_slide to R.string.g_scroll,
        R.string.g_pinch to R.string.g_zoom,
        R.string.g_three_tap to R.string.g_keyboard,
    )
    Gestures.Mode.TOUCH -> listOf(
        R.string.g_tap to R.string.g_click_there,
        R.string.g_long_press to R.string.g_right_click_there,
        R.string.g_slide to R.string.g_drag,
        R.string.g_two_slide to R.string.g_scroll,
        R.string.g_pinch to R.string.g_zoom_pan,
        R.string.g_two_tap to R.string.g_right_click,
        R.string.g_three_tap to R.string.g_keyboard,
    )
    Gestures.Mode.PASSTHROUGH -> listOf(
        R.string.g_touch to R.string.g_same_as_phone,
        R.string.g_pinch to R.string.g_zoom_pan_local,
        R.string.session_nav_guide to R.string.g_nav_keys_desc,
        R.string.g_three_tap to R.string.g_keyboard,
    )
    Gestures.Mode.MULTITOUCH -> listOf(
        R.string.g_touch to R.string.g_same_as_phone,
        R.string.g_fingers to R.string.g_fingers_desc,
        R.string.session_nav_guide to R.string.g_nav_keys_desc,
        R.string.g_menu_keyboard to R.string.g_keyboard,
    )
}

@Composable
private fun GestureHelp(mode: Gestures.Mode, nativeTablet: Boolean) {
    val rows = gestureList(mode, nativeTablet).map { (gesture, action) ->
        stringResource(gesture) to stringResource(action)
    }
    val measure = rememberTextMeasurer()
    val body = MaterialTheme.typography.bodyMedium
    val heading = body.copy(fontWeight = FontWeight.SemiBold)
    val widest = rows.maxOf { measure.measure(it.first, heading).size.width }
    val labelWidth = maxOf(84.dp, with(LocalDensity.current) { widest.toDp() } + 2.dp)
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    rows.forEach { (gesture, action) ->
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = SessionControlMetrics.inset, vertical = 7.dp)
            .semantics(mergeDescendants = true) {}) {
            if (maxWidth - labelWidth - 12.dp < 156.dp * LocalDensity.current.fontScale) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(gesture, style = heading)
                    Text(action, style = body, color = hint)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(gesture, Modifier.width(labelWidth), style = heading)
                    Text(action, Modifier.weight(1f), style = body, color = hint)
                }
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = SessionControlMetrics.inset, vertical = 4.dp))
    Text(
        stringResource(R.string.tips_menu),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** 第一次用某种操作方式时的手势说明 */
@Composable
private fun GestureTips(mode: Gestures.Mode, nativeTablet: Boolean, onDone: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.widthIn(max = 420.dp).padding(24.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 20.dp)) {
                Text(
                    stringResource(
                        if (nativeTablet) R.string.mode_tablet else when (mode) {
                            Gestures.Mode.TRACKPAD -> R.string.tips_trackpad
                            Gestures.Mode.TOUCH -> R.string.tips_touch
                            Gestures.Mode.PASSTHROUGH, Gestures.Mode.MULTITOUCH -> R.string.tips_passthrough
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
                GestureHelp(mode, nativeTablet)
                Button(onClick = onDone, modifier = Modifier.align(Alignment.End).padding(horizontal = 20.dp)) {
                    Text(stringResource(R.string.got_it))
                }
            }
        }
    }
}

// ───────────────────────────── 键盘上方的特殊键 / 手机导航键 ─────────────────────────────

/** 实际量出的输入区高度也是画面的底边。系统 IME 自带逐帧的 inset，只有应用自己的控件需要动画。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionKeyboard(
    kb: KeyboardController,
    os: OsKind,
    landscape: Boolean,
    view: RemoteView,
    visible: Boolean,
    shortcuts: Boolean,
    onShortcuts: (() -> Unit)?,
    onHide: () -> Unit,
    onInset: (Dp) -> Unit,
    modifier: Modifier,
) {
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    val panel = remember(landscape, density) { Animatable(0f) }
    var replacedIme by remember(panel) { mutableIntStateOf(0) }
    // 面板与 IME 在同一个 Box 内交替出现，重叠期间取较高者。切回 IME 时保留高度直到
    // 它接手，外接键盘或系统拒绝弹出时也能退回只有一排按键的状态。
    LaunchedEffect(panel, visible, shortcuts) {
        if (shortcuts) {
            replacedIme = ime.getBottom(density)
            val fallback = with(density) { (if (landscape) 180.dp else 260.dp).toPx() }
            if (replacedIme > 0) panel.snapTo(replacedIme.toFloat())
            if (replacedIme < with(density) { 120.dp.roundToPx() }) panel.animateTo(fallback, tween(180))
        } else if (panel.value > 0f) {
            if (visible && replacedIme > 0) {
                // 等 IME 的实际底边到达目标再撤掉面板。仅凭可见标记或固定延时会在动画
                // 收尾时先露出一截画面、再缩回去。超时只用于系统拒绝显示的情况。
                withTimeoutOrNull(1_200L) {
                    snapshotFlow {
                        val target = imeTarget.getBottom(density).takeIf { it > 0 } ?: replacedIme
                        ime.getBottom(density) >= target
                    }.first { it }
                }
            }
            if (ime.getBottom(density) >= panel.value) panel.snapTo(0f)
            else panel.animateTo(0f, tween(180))
        }
    }
    DisposableEffect(view) {
        onDispose {
            view.setKeyboardInset(0f)
            onInset(0.dp)
        }
    }
    val composing = if (visible && WindowInsets.isImeVisible && !shortcuts) kb.composing else ""
    Column(
        modifier.fillMaxWidth().onSizeChanged { size ->
            view.setKeyboardInset(size.height.toFloat())
            onInset(with(density) { size.height.toDp() })
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = !landscape && composing.isNotEmpty(),
            enter = expandVertically(tween(120), expandFrom = Alignment.Bottom),
            exit = shrinkVertically(tween(120), shrinkTowards = Alignment.Bottom),
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.8f),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                Text(composing, color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        AnimatedVisibility(
            visible = visible,
            enter = expandVertically(tween(160), expandFrom = Alignment.Bottom),
            exit = shrinkVertically(tween(160), shrinkTowards = Alignment.Bottom),
        ) {
            KeysBar(kb, os, landscape, shortcuts, onShortcuts, onHide, if (landscape) composing else "")
        }
        // 缩放后的画面不能从系统输入法两侧的透明区域透出。
        BoxWithConstraints(Modifier.fillMaxWidth().background(Color.Black)) {
            val panelWidth = maxWidth
            Spacer(Modifier.windowInsetsBottomHeight(ime))
            if (panel.value > 0f) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    Column(
                        Modifier.fillMaxWidth().height(with(density) { panel.value.toDp() })
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    ) {
                        Shortcuts(os, kb::chord, canSend = shortcuts, availableWidth = panelWidth)
                    }
                }
            }
        }
    }
}

/**
 * 键盘上方的特殊键。控制电脑时右边多一个“快捷键”（[onShortcuts]）：点了把系统键盘换成快捷键面板
 * （[shortcuts]，在特殊键下面），这时它变成“键盘”，再点换回来
 */
@Composable
private fun KeysBar(
    kb: KeyboardController,
    os: OsKind,
    compact: Boolean = false,
    shortcuts: Boolean = false,
    onShortcuts: (() -> Unit)?,
    onHide: () -> Unit,
    composing: String,
) {
    val meta = if (os == OsKind.MAC) "⌘" else if (os == OsKind.ANDROID) "◯" else "Win"
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
        var group by rememberSaveable { mutableIntStateOf(0) }
        var chooseGroup by remember { mutableStateOf(false) }
        val groups = listOf(R.string.session_keys_basic, R.string.session_keys_navigation, R.string.session_keys_function)
        Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { chooseGroup = true }) { Text(stringResource(groups[group])) }
                androidx.compose.material3.DropdownMenu(expanded = chooseGroup, onDismissRequest = { chooseGroup = false }) {
                    groups.forEachIndexed { index, res ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(res)) }, onClick = {
                            group = index
                            chooseGroup = false
                        })
                    }
                }
            }
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(androidx.compose.runtime.key(group) { rememberScrollState() })
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (group) {
                    0 -> {
                        Key("Esc", compact) { kb.press("Escape") }
                        Key("Tab", compact) { kb.press("Tab") }
                        ModKey("Ctrl", kb, KeyboardController.Mod.CTRL, compact)
                        ModKey(if (os == OsKind.MAC) "⌥" else "Alt", kb, KeyboardController.Mod.ALT, compact)
                        ModKey("⇧", kb, KeyboardController.Mod.SHIFT, compact)
                        ModKey(meta, kb, KeyboardController.Mod.META, compact)
                    }
                    1 -> {
                        Key("←", compact) { kb.press("ArrowLeft") }
                        Key("↑", compact) { kb.press("ArrowUp") }
                        Key("↓", compact) { kb.press("ArrowDown") }
                        Key("→", compact) { kb.press("ArrowRight") }
                        Key("Del", compact) { kb.press("Delete") }
                        Key("Home", compact) { kb.press("Home") }
                        Key("End", compact) { kb.press("End") }
                        Key("PgUp", compact) { kb.press("PageUp") }
                        Key("PgDn", compact) { kb.press("PageDown") }
                    }
                    else -> for (i in 1..12) Key("F$i", compact) { kb.press("F$i") }
                }
            }
            // 横屏复用按键栏空位，拼音每次组字、确认都不再挤压画面。
            if (composing.isNotEmpty()) {
                Text(
                    composing, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(0.25f).padding(horizontal = 8.dp),
                    textAlign = TextAlign.Center, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (onShortcuts != null) {
                // 两种名称共用一个触控范围，切换时不挤压旁边可横滑的特殊键。
                val keyboard = stringResource(R.string.menu_keyboard)
                val panel = stringResource(R.string.menu_shortcuts)
                val measure = rememberTextMeasurer()
                val style = LocalTextStyle.current.copy(fontSize = 13.sp)
                val labelWidth = maxOf(measure.measure(keyboard, style).size.width, measure.measure(panel, style).size.width)
                // 与紧凑键每侧 8 dp 内边距和 2 dp 外边距一致。
                val toggleWidth = maxOf(60.dp, with(LocalDensity.current) { labelWidth.toDp() } + 20.dp)
                Key(if (shortcuts) keyboard else panel, compact = true, modifier = Modifier.width(toggleWidth), onClick = onShortcuts)
            }
            IconButton(onClick = onHide, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.KeyboardHide, stringResource(R.string.hide_keyboard), tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun Key(
    label: String, compact: Boolean = false, feedback: Boolean = false, enabled: Boolean = true,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var flashSerial by remember { mutableIntStateOf(0) }
    val view = LocalView.current
    LaunchedEffect(flashSerial) {
        if (flashSerial > 0) {
            delay(220)
            flashSerial = 0
        }
    }
    val click = if (feedback) Modifier.clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
        onClick()
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        flashSerial++
    } else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    Box(
        modifier
            .padding(horizontal = if (feedback) 0.dp else 2.dp)
            .widthIn(min = 48.dp).heightIn(min = 48.dp)
            .clip(if (feedback) SessionControlMetrics.shape else RoundedCornerShape(8.dp))
            .background(if (feedback && (pressed || flashSerial > 0)) Color(0xFF474A53) else Color(0xFF2C3244))
            .then(click)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (feedback) 6.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White.copy(alpha = if (enabled) 1f else 0.48f), textAlign = TextAlign.Center,
            style = if (feedback) MaterialTheme.typography.labelLarge else LocalTextStyle.current,
            fontSize = if (compact) 13.sp else 14.sp)
    }
}

@Composable
private fun ModKey(label: String, kb: KeyboardController, m: KeyboardController.Mod, compact: Boolean = false) {
    val st = kb.state(m)
    val state = stringResource(when (st) {
        KeyboardController.Sticky.OFF -> R.string.session_mod_off
        KeyboardController.Sticky.ONCE -> R.string.session_mod_once
        KeyboardController.Sticky.LOCK -> R.string.session_mod_locked
    })
    Box(
        Modifier
            .padding(horizontal = 2.dp)
            .widthIn(min = 48.dp).height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                when (st) {
                    KeyboardController.Sticky.LOCK -> Brand.accent
                    KeyboardController.Sticky.ONCE -> Brand.accent.copy(alpha = 0.45f)
                    KeyboardController.Sticky.OFF -> Color(0xFF2C3244)
                },
            )
            .then(if (st == KeyboardController.Sticky.LOCK) Modifier.border(2.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(8.dp)) else Modifier)
            .semantics { stateDescription = state }
            .clickable(role = Role.Button) { kb.toggle(m) }
            .padding(horizontal = if (compact) 8.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = if (compact) 13.sp else 14.sp, fontWeight = if (st != KeyboardController.Sticky.OFF) FontWeight.Bold else FontWeight.Normal)
    }
}

/** 控制手机时的返回 / 主页 / 最近任务（对方能执行哪些就显示哪些） */
@Composable
private fun AndroidNavBar(actions: List<SystemAction>, onAction: (SystemAction) -> Unit, modifier: Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (a in actions) {
            val symbol = when (a) {
                SystemAction.BACK -> "◁"
                SystemAction.HOME -> "○"
                else -> "▢"
            }
            NavKey(symbol, actionLabel(a)) { onAction(a) }
        }
    }
}

@Composable
private fun NavKey(symbol: String, desc: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 64.dp, height = 48.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClickLabel = desc, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = Color.White, fontSize = 22.sp)
    }
}

@Composable
internal fun NoticePill(text: String, onDismiss: () -> Unit) {
    AnimatedVisibility(true, enter = fadeIn(), exit = fadeOut()) {
        Surface(shape = RoundedCornerShape(14.dp), color = Color(0xE6261E10)) {
            Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, null, tint = Brand.warn, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(text, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false))
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.close), tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
