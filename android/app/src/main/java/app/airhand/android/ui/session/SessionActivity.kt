package app.airhand.android.ui.session

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.util.Rational
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.airhand.android.AirhandApp
import app.airhand.android.R
import app.airhand.android.controller.Gamepads
import app.airhand.android.controller.isInputRelease
import app.airhand.android.controller.PadState
import app.airhand.android.controller.RemoteSession
import app.airhand.android.core.Code
import app.airhand.android.core.DisplayInfo
import app.airhand.android.core.ExtensionState
import app.airhand.android.core.OsKind
import app.airhand.android.data.VirtualMouse
import app.airhand.android.host.InputService
import app.airhand.android.ui.AirhandActivity
import app.airhand.android.ui.Messages
import app.airhand.android.ui.theme.AirhandTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** 由本机决定方向时给 Android 的请求；null 表示跟随对方画面。 */
internal fun localOrientationRequest(autoRotate: Boolean, display: RemoteSession.VirtualDisplay?): Int? = when {
    autoRotate -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
    // 虚拟屏跟随本机分辨率时保持当前方向，不能让对方的上一帧把手机转回去。
    display != null && display.size.follow && display.state != "shared" -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
    else -> null
}

/**
 * 远程画面（全屏）。手机上可以操作（[PhoneSession]），电视上只看画面（[TvSession]）。
 *
 * 会话本身在 [RemoteSession] 里（属于整个应用），这个界面只是显示它：旋转、弹出键盘都不会重建，
 * 切到后台时会话降到很低的帧率，回来时马上恢复。离开这个界面（确认断开）才结束会话。
 *
 * 手机的方向由本机决定，或跟着对方的画面走（见 [ScreenOrientation]），菜单里可以换；电视一直横着。
 */
class SessionActivity : AirhandActivity(), RemoteView.Host {
    private val app get() = AirhandApp.instance
    private var session: RemoteSession? = null
    private lateinit var view: RemoteView
    private val keyboardOpen = mutableStateOf(false)
    private val orientation = ScreenOrientation()
    private val landscape = mutableStateOf(true)
    private var localOrientation: Int? = ActivityInfo.SCREEN_ORIENTATION_SENSOR
    private var manualLandscape: Boolean? = null
    private var rotationWatch: kotlinx.coroutines.Job? = null

    /** 这台设备接着的手柄：对方能接时插到对方电脑上（见 [Gamepads]） */
    private var gamepads: Gamepads? = null

    /** 界面在前台（手柄的输入只在这时候来） */
    private val started = MutableStateFlow(false)
    private var resumed = false
    private val pipState = PipSessionState()
    private val compact = MutableStateFlow(false)
    private var screenReceiverRegistered = false
    private var pipRequested = false
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF && pipState.compact) exit()
        }
    }

    private fun pipSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !AirhandApp.isTv(this) && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun systemInPip(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode

    /** Explicitly requested, silent, view-only local monitoring; not a host access change. */
    private fun syncPipState() {
        val mini = pipState.compact
        if (compact.value == mini) return
        val s = session
        if (mini) {
            // Close the input gate before any transition animation or IME focus change.
            val safe = s?.setMonitoring(true) == true
            compact.value = true
            if (!safe) {
                exit()
                return
            }
            keyboardOpen.value = false
            if (::view.isInitialized) {
                view.interactive = false
                view.hideKeyboard()
                view.setGame(null, null)
                view.setKeyboardInset(0f)
                view.fit()
            }
            gamepads?.paused = true
            gamepads?.active = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            s?.setBackground(true) // existing 2-fps/no-audio policy, same video stream
        } else {
            s?.setBackground(!started.value)
            s?.setMonitoring(false)
            compact.value = false
            gamepads?.paused = false
            if (::view.isInitialized) view.interactive = s?.viewOnly == false
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            applyOrientation()
        }
        updateKeyCapture()
    }

    private fun restorePipIfExpanded() {
        pipState.restoreIfExpanded(resumed, focused.value, systemInPip())
        syncPipState()
    }

    // The Quick menu is a Dialog. Its close animation can temporarily keep the
    // Activity unfocused, so wait for focus instead of trying PiP underneath it.
    private fun requestPip() {
        if (!pipSupported() || !resumed || !::view.isInitialized || pipState.compact) return
        pipRequested = true
        if (focused.value) enterPip()
        view.postDelayed({
            if (pipRequested) {
                pipRequested = false
                Toast.makeText(this, R.string.session_pip_failed, Toast.LENGTH_SHORT).show()
            }
        }, 1500)
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.O)
    private fun enterPip() {
        if (!pipRequested) return
        pipRequested = false
        val s = session ?: return
        val size = s.videoSize.value ?: return
        if (!pipSupported() || !resumed || !focused.value || app.session.value !== s ||
            s.extension != null || s.mode == RemoteSession.Mode.TV || !s.frameReady.value || s.phase.value != RemoteSession.Phase.Live ||
            s.access.value.pending || s.decoderFailure.value == s.quality.value.codec ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true || !pipState.begin()) return

        syncPipState()
        if (isFinishing || isDestroyed) return
        val (w, h) = pipRatio(size.first, size.second)
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(w, h))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(false)
        val rect = Rect()
        if (::view.isInitialized && view.getGlobalVisibleRect(rect) && !rect.isEmpty) builder.setSourceRectHint(rect)
        val accepted = runCatching { enterPictureInPictureMode(builder.build()) }.getOrDefault(false)
        if (!accepted) {
            pipState.rejected()
            syncPipState()
            Toast.makeText(this, R.string.session_pip_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipState.modeChanged(isInPictureInPictureMode)
        if (isInPictureInPictureMode) syncPipState()
        else restorePipIfExpanded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The session Activity is singleTask. A new explicit connection from Home must
        // bind to the new session instead of reusing a stale PiP surface and input target.
        if (app.session.value != null && app.session.value !== session) recreate()
    }

    /**
     * 窗口有焦点：通知栏、对话框、分屏时别的窗口拿走了焦点，手柄的按键、摇杆（包括正按着的那几个的松开）就不来了，
     * 这时也不把手柄交给对方（交出去之前让对方放回原位，见 [Gamepads.active]）
     */
    private val focused = MutableStateFlow(false)

    /** 无障碍服务提前送来的完整快捷键序列；普通按键和手柄仍走窗口分发。 */
    private val filteredKeys: (KeyEvent) -> Boolean = { event -> handleFilteredKey(event) }

    override fun canSendKeyboardInput(): Boolean =
        !compact.value && started.value && resumed && focused.value && session?.let { app.session.value === it && it.canSendInput() } == true

    override fun canNavigateViewport(): Boolean =
        !compact.value && started.value && resumed && focused.value &&
            session?.let { app.session.value === it && it.mode != RemoteSession.Mode.TV &&
                it.viewOnly && it.phase.value == RemoteSession.Phase.Live && it.frameReady.value } == true

    override fun pointerEpoch(): Long = session?.gestureEpoch ?: -1L

    private fun releaseKeyboardCapture() {
        if (::view.isInitialized) view.releaseHardwareKeys() else keyboard.releaseKeys()
    }

    private fun updateKeyCapture() {
        if (::view.isInitialized) view.reconcilePointerAccess()
        if (canSendKeyboardInput()) InputService.setKeyFilter(filteredKeys, ::releaseKeyboardCapture)
        else {
            InputService.clearKeyFilter(filteredKeys)
            releaseKeyboardCapture()
        }
    }

    private fun handleFilteredKey(event: KeyEvent): Boolean {
        if (!canSendKeyboardInput() || !::view.isInitialized) return false
        return view.hardwareKey(event, fromAccessibility = true)
    }

    override val keyboard = KeyboardController(
        swapCtrlCommand = { session?.let { it.os == OsKind.MAC && it.swapCtrlCommand.value } == true },
    ) { events -> onInput(events, true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = app.session.value
        if (s == null) {
            finish()
            return
        }
        session = s
        val tv = s.mode == RemoteSession.Mode.TV || AirhandApp.isTv(this)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        view = RemoteView(this, this).apply {
            interactive = !tv && !s.viewOnly
        }
        // 横竖屏：默认跟随手机重力感应自动旋转，也可在设置里关闭改为跟随对方画面方向，或菜单里手动切换；电视保持横屏
        if (AirhandApp.isTv(this)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else if (s.extension != null) {
            // 扩展屏由本机决定方向，不能再让上一帧视频或对方主屏把手机转回去。
            lifecycleScope.launch {
                s.extensionDisplay.filterNotNull().collect { display ->
                    if (display.canRotate) manualLandscape = null
                    applyOrientation()
                }
            }
        } else {
            localOrientation = localOrientationRequest(app.settings.value.autoRotate, s.virtualDisplay.value)
            remoteSize(s.videoSize.value, s.displays.value, s.currentDisplay.value)?.let { (w, h) -> orientation.remote(w, h) }
            applyOrientation()
            lifecycleScope.launch {
                combine(app.settings.flow, s.virtualDisplay) { settings, display ->
                    localOrientationRequest(settings.autoRotate, display)
                }.collect { request ->
                    if (localOrientation != request) {
                        localOrientation = request
                        manualLandscape = null
                        applyOrientation()
                    }
                }
            }
            lifecycleScope.launch {
                combine(s.videoSize, s.displays, s.currentDisplay, ::remoteSize).filterNotNull().collect { (w, h) ->
                    orientation.remote(w, h)
                    if (localOrientation == null) applyOrientation()
                }
            }
        }
        // Losing control (including a view-only acknowledgement or reconnect) must
        // invalidate the keyboard state, even if the Activity has not lost focus.
        lifecycleScope.launch {
            combine(s.phase, s.access, s.extensionDisplay, app.session, s.frameReady) { phase, _, _, current, _ -> phase to current }
                .collect { (phase, current) ->
                    if (compact.value && (phase != RemoteSession.Phase.Live || current !== s)) exit()
                    else updateKeyCapture()
                }
        }
        // If the decoder has exhausted its fallback, do not leave a frozen
        // screenshot in a monitoring window that looks like a live session.
        lifecycleScope.launch {
            combine(s.decoderFailure, s.quality, compact) { failure, quality, mini ->
                mini && failure != null && failure == quality.codec
            }.collect { fatal -> if (fatal) exit() }
        }
        // 对方复制了文本：已经写进本机剪贴板，提示一下
        lifecycleScope.launch {
            s.clipboardIn.collect {
                if (!compact.value) Toast.makeText(this@SessionActivity, R.string.clipboard_received, Toast.LENGTH_SHORT).show()
            }
        }
        val pads = startGamepads(s)
        if (pipSupported()) {
            ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
        if (systemInPip()) {
            pipState.modeChanged(true)
            syncPipState()
        }
        setContent {
            AirhandTheme(dark = true) {
                if (tv) {
                    TvSession(s, view, pads, onExit = ::exit)
                } else {
                    val mini by compact.collectAsState()
                    PhoneSession(
                        s, view, keyboard, keyboardOpen, landscape.value,
                        onRotate = ::rotate, onExit = ::exit, compact = mini,
                        onPip = if (pipSupported() && s.extension == null) ::requestPip else null,
                    )
                }
            }
        }
    }

    /**
     * 手柄：会话连着、对方说了它能不能接、开关打开、界面在前台时拦下手柄的输入：对方能接就发给它，
     * 接不了就在按下按钮时说一声为什么（每次对方的说法变了只说一次）。游戏让它震动时这里跟着震。
     * 游戏按键里画面上的手柄也交给它（[onScreenPad]）：开关关着、对方没说它能不能接（旧版本）时按下也说一声
     */
    private fun startGamepads(s: RemoteSession): Gamepads {
        val pads = Gamepads(this) { events, now -> s.gamepad(events, now) }
        gamepads = pads
        s.onRumble = pads::rumble
        s.onReleaseAll = { runOnUiThread { pads.resync() } }
        var told = false
        pads.onRefused = {
            val st = s.gamepadState.value
            if (!told && st != null) {
                told = true
                val hint = Messages.gamepadHint(this, st, s.os, s.gamepadDetail.value)
                Toast.makeText(this, getString(R.string.gamepad_refused, hint), Toast.LENGTH_LONG).show()
            }
        }
        var screenTold = false
        pads.onScreenIdle = {
            val text = when {
                s.phase.value != RemoteSession.Phase.Live -> null
                !s.gamepadEnabled.value -> R.string.gamepad_screen_off
                s.gamepadState.value == null -> R.string.gamepad_screen_unknown
                else -> null
            }
            if (!screenTold && text != null) {
                screenTold = true
                Toast.makeText(this, text, Toast.LENGTH_LONG).show()
            }
        }
        lifecycleScope.launch {
            val controlFocus = combine(focused, compact) { focus, mini -> focus && !mini }
            combine(s.phase, s.gamepadState, s.gamepadEnabled, started, controlFocus) { phase, st, on, fg, focus ->
                Triple(phase == RemoteSession.Phase.Live && st != null && on && fg && focus, st, on)
            }.collect { (active, st, _) ->
                pads.refuse = st?.usable != true
                pads.active = active
                if (st == null) told = false
                // 开关、对方的说法变了：画面上的手柄再发不出去时重新说
                screenTold = false
            }
        }
        lifecycleScope.launch { pads.pads.collect { s.localPads.value = it } }
        return pads
    }

    /** 对方画面的尺寸：收到的画面；还没收到时用对方当前显示器的尺寸 */
    private fun remoteSize(video: Pair<Int, Int>?, displays: List<DisplayInfo>, current: Int): Pair<Int, Int>? =
        video ?: displays.firstOrNull { it.index == current }?.let { it.width to it.height }

    private fun applyOrientation() {
        if (pipState.compact || systemInPip()) return
        val size = session?.extension
        val manual = manualLandscape ?: size?.takeUnless { it.follow || it.width == it.height }?.landscape
        val local = localOrientation
        val desired = if (local != null && manual == null) local
            else if (manual ?: orientation.landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        // Actual configuration, not a requested orientation, determines the UI in multi-window
        // and on devices which ignore orientation locks.
        landscape.value = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (requestedOrientation != desired) {
            view.cancelPointerSequence()
            try {
                requestedOrientation = desired
            } catch (error: IllegalStateException) {
                manualLandscape = null
                android.util.Log.w("airhand", "Orientation request unavailable", error)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::view.isInitialized) view.cancelPointerSequence()
        if (!AirhandApp.isTv(this)) {
            landscape.value = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
    }

    /** 菜单里的“切到竖屏 / 切到横屏”：手动切到另一个方向 */
    private fun rotate() {
        val s = session
        val display = s?.extensionDisplay?.value
        if (s != null && display?.canRotate == true) {
            if (rotationWatch?.isActive == true || s.phase.value != RemoteSession.Phase.Live) return
            val target = !display.size.landscape
            val restoreFollow = display.size.follow
            s.followExtension(false)
            view.cancelPointerSequence()
            s.orientExtension(target)
            rotationWatch = lifecycleScope.launch {
                val result = kotlinx.coroutines.withTimeoutOrNull(3500L) {
                    combine(s.extensionDisplay, s.phase) { state, phase ->
                        when {
                            phase != RemoteSession.Phase.Live || state?.canRotate != true -> false
                            state.size.landscape == target -> true
                            else -> null
                        }
                    }.filterNotNull().first()
                }
                if (result != true && app.session.value === s && s.phase.value == RemoteSession.Phase.Live) {
                    if (restoreFollow) s.followExtension(true)
                    if (resumed && !compact.value) Toast.makeText(this@SessionActivity,
                        R.string.session_rotation_unconfirmed, Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        if (localOrientation != null) {
            manualLandscape = !landscape.value
        } else {
            orientation.toggle()
        }
        applyOrientation()
    }

    /** 结束会话并离开 */
    fun exit() {
        session?.let { app.endSession(it) }
        finish()
    }

    override fun onStart() {
        super.onStart()
        session?.setBackground(pipState.compact || systemInPip())
        started.value = true
        updateKeyCapture()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        restorePipIfExpanded()
        updateKeyCapture()
    }

    override fun onPause() {
        pipRequested = false
        resumed = false
        if (::view.isInitialized) view.cancelPointerSequence()
        updateKeyCapture()
        super.onPause()
    }

    override fun onStop() {
        started.value = false
        updateKeyCapture()
        super.onStop()
        if (pipState.disconnectOnStop()) exit()
        else session?.setBackground(true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused.value = hasFocus
        restorePipIfExpanded()
        if (hasFocus && pipRequested) enterPip()
        updateKeyCapture()
    }

    /**
     * 不是从界面上离开的（[exit]）却要结束了：在最近任务里把应用划掉了，而进程还活着（例如本机正在被控，前台服务撑着进程）。
     * 这时没人看得到画面、也没处点断开，会话不能留在后台一直连着（对方开着防窥的话一直黑屏、本机的人用不了）：
     * 正常断开，对方马上锁屏、退出防窥。进程直接被杀掉时走不到这里，对方等它断线（见被控端的 ending）。
     * 转屏等配置变化重建界面时不算
     */
    override fun onDestroy() {
        pipRequested = false
        if (screenReceiverRegistered) {
            unregisterReceiver(screenOff)
            screenReceiverRegistered = false
        }
        InputService.clearKeyFilter(filteredKeys)
        releaseKeyboardCapture()
        val s = session
        gamepads?.release()
        if (s != null && s.onRumble != null) {
            s.onRumble = null
            s.onReleaseAll = null
        }
        if (s != null && (isFinishing || pipState.compact) && !isChangingConfigurations && app.session.value === s) {
            android.util.Log.i("airhand", "the session screen went away (task removed), disconnecting")
            app.endSession(s)
        }
        super.onDestroy()
    }

    /**
     * 外接键盘：连上了就发给对方，不管焦点在哪个视图上（[RemoteView.hardwareKey]）。这里已经在输入法之后：
     * 输入法要的键（打拼音）照样给它，Ctrl / ⌘ 的组合键在它之前就发了（[RemoteView.onKeyPreIme]）。
     * 连接中、断线时不拦：盖在画面上的按钮还能用键盘操作。
     *
     * RestrictedApi：androidx 的 ComponentActivity 把它重写的这个方法标成了库内部的，其实是 Activity 的公开方法，重写、调用 super 都没问题
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (compact.value) return super.dispatchKeyEvent(event)
        // 手柄的按键先给手柄（对方能接时）：方向键不要变成键盘的方向键
        if (gamepads?.key(event) == true) return true
        if (::view.isInitialized && session?.phase?.value == RemoteSession.Phase.Live && view.hardwareKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** 手柄的摇杆、扳机（对方能接时）；别的（鼠标、触控板）照常给画面 */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (!compact.value && gamepads?.motion(ev) == true) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onSurface(surface: Surface?) {
        session?.setSurface(surface)
    }

    override fun onZoom(zoomed: Boolean, shownW: Float, shownH: Float) {
        session?.setZoom(zoomed, shownW, shownH)
    }

    override fun onInput(events: List<Any>, now: Boolean) {
        val s = session ?: return
        if (app.session.value !== s) return
        val allowed = if (canSendKeyboardInput()) events else events.filter(::isInputRelease)
        if (allowed.isNotEmpty()) s.input(allowed, now)
    }

    override fun onToggleKeyboard() {
        if (canSendKeyboardInput()) keyboardOpen.value = !keyboardOpen.value
    }

    override fun onScreenPad(state: PadState?, rumble: Boolean) {
        if (!compact.value && (canSendKeyboardInput() || state == null || state == PadState())) gamepads?.screen(state, rumble)
    }

    override fun onMouseMoved(mouse: VirtualMouse) {
        session?.let { app.games.setDevice(it.deviceId, mouse = mouse) }
    }
}

/**
 * 会话不在正常显示时盖在画面上的说明：正在连接、断线重连、等对方上线、已结束。
 * 返回 true 表示盖住了（画面不可操作）。
 */
@Composable
fun SessionStatus(session: RemoteSession, big: Boolean, onExit: () -> Unit): Boolean {
    val ctx = LocalContext.current
    val phase by session.phase.collectAsState()
    val frameReady by session.frameReady.collectAsState()
    val name by session.hostName.collectAsState()
    val extension = session.extensionDisplay.collectAsState().value?.state
    val waiting = phase == RemoteSession.Phase.Live && !frameReady &&
        (session.extension == null || extension == ExtensionState.ON)
    val waitingLong by androidx.compose.runtime.produceState(false, session, waiting) {
        value = false
        if (waiting) { kotlinx.coroutines.delay(3000); value = true }
    }
    val who = name.ifBlank { Code.format(session.code) }
    LaunchedEffect(phase) { if (phase is RemoteSession.Phase.Closed) onExit() }

    data class St(val busy: Boolean, val title: String, val detail: String?, val icon: Boolean, val ended: Boolean, val scrim: Boolean)

    val st: St? = when (val p = phase) {
        RemoteSession.Phase.Connecting -> St(true, ctx.getString(R.string.session_connecting, who), null, false, false, true)
        RemoteSession.Phase.Live -> when {
            session.extension != null && extension != ExtensionState.ON -> {
                val hint = when (extension) {
                    null, ExtensionState.STARTING -> R.string.extension_starting
                    ExtensionState.PRIVACY -> R.string.extension_privacy
                    ExtensionState.UNAVAILABLE -> R.string.problem_extension_unavailable
                    else -> R.string.extension_failed
                }
                val starting = hint == R.string.extension_starting
                St(starting, ctx.getString(R.string.extension_mode), ctx.getString(hint), false, !starting, true)
            }
            !frameReady -> St(true, ctx.getString(R.string.session_waiting_video),
                if (waitingLong) ctx.getString(R.string.session_waiting_pointer_paused) else null, false, false, false)
            else -> null
        }
        is RemoteSession.Phase.Reconnecting -> St(true, ctx.getString(R.string.session_reconnecting), Messages.problem(ctx, p.reason), false, false, true)
        is RemoteSession.Phase.WaitingHost -> St(true, ctx.getString(R.string.session_waiting_host, who), ctx.getString(R.string.session_waiting_host_detail), true, false, true)
        is RemoteSession.Phase.Ended -> St(false, ctx.getString(R.string.session_ended), Messages.problem(ctx, p.reason), true, true, true)
        is RemoteSession.Phase.Failed -> St(false, ctx.getString(R.string.session_ended), Messages.problem(ctx, p.reason), true, true, true)
        RemoteSession.Phase.Closed -> null
    }
    AnimatedVisibility(st != null, enter = fadeIn(), exit = fadeOut()) {
        val s = st ?: return@AnimatedVisibility
        val focus = androidx.compose.runtime.remember { FocusRequester() }
        Box(
            Modifier
                .fillMaxSize()
                .background(if (s.scrim) Color.Black.copy(alpha = 0.72f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = if (big) 640.dp else 420.dp)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when {
                    s.busy && !s.icon -> CircularProgressIndicator(Modifier.size(if (big) 56.dp else 40.dp), color = Color.White)
                    s.ended -> Icon(Icons.Outlined.LinkOff, null, tint = Color.White, modifier = Modifier.size(if (big) 64.dp else 48.dp))
                    else -> Icon(Icons.Outlined.CloudOff, null, tint = Color.White, modifier = Modifier.size(if (big) 64.dp else 48.dp))
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    s.title,
                    color = Color.White,
                    style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                s.detail?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = if (big) 18.sp else 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(24.dp))
                if (s.ended) {
                    Button(onClick = onExit, modifier = Modifier.focusRequester(focus), shape = RoundedCornerShape(24.dp)) {
                        Text(stringResource(R.string.back))
                    }
                } else if (s.scrim || waiting && waitingLong) {
                    if (phase is RemoteSession.Phase.WaitingHost) {
                        OutlinedButton(onClick = { session.retryNow() }) { Text(stringResource(R.string.retry)) }
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(onClick = onExit, modifier = Modifier.focusRequester(focus)) {
                        Text(stringResource(R.string.disconnect), color = Color.White)
                    }
                }
            }
        }
        LaunchedEffect(s.ended, s.scrim) {
            if (big && s.scrim) runCatching { focus.requestFocus() }
        }
    }
    return st != null && st.scrim
}
