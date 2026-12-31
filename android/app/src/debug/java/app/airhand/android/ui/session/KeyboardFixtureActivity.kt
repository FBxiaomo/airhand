package app.airhand.android.ui.session

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.airhand.android.AirhandApp
import app.airhand.android.controller.PadState
import app.airhand.android.controller.RemoteSession
import app.airhand.android.data.VirtualMouse
import app.airhand.android.ui.AirhandActivity
import app.airhand.android.ui.theme.AirhandTheme
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * Disposable, network-disabled build. Real PhoneSession, RemoteView, touch mapping, keyboard
 * and window insets. Only the peer and the image posted to the Surface are synthetic.
 */
class KeyboardFixtureActivity : AirhandActivity(), RemoteView.Host {
    private val open = mutableStateOf(false)
    private lateinit var session: RemoteSession
    private lateinit var remote: RemoteView
    private lateinit var video: SurfaceView
    private var surfaceCount = 0
    private var zoomCalls = 0
    private var previous = ""
    private var source = 1920 to 1080

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.createConfigurationContext(Configuration().apply {
            setLocale(Locale.SIMPLIFIED_CHINESE)
        }))
    }

    // Only seed this unstarted, private fixture session. Keep the real controller API unchanged.
    @Suppress("UNCHECKED_CAST")
    private fun <T> seed(name: String, value: T) {
        val f = RemoteSession::class.java.getDeclaredField(name).apply { isAccessible = true }
        (f.get(session) as MutableStateFlow<T>).value = value
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        session = RemoteSession(AirhandApp.instance, "123456", RemoteSession.Mode.CONTROL)
        session.hostOs.value = "windows"
        session.hostName.value = "Offline QA"
        session.videoSize.value = source
        seed("_frameReady", true)
        seed("_phase", RemoteSession.Phase.Live)
        remote = RemoteView(this, this)
        video = remote.getChildAt(0) as SurfaceView
        video.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                drawChart()
            }
        })
        window.decorView.viewTreeObserver.addOnPreDrawListener {
            logFrame()
            true
        }
        setContent {
            val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            AirhandTheme(dark = landscape) {
                PhoneSession(session, remote, keyboard, open, landscape, onRotate = {
                    requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }, onExit = { finish() })
            }
        }
    }

    private fun logFrame() {
        if (video.width <= 0 || !video.holder.surface.isValid) return
        val ime = remote.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
        val line = listOf(video.width, video.height, video.translationX, video.translationY,
            video.width * video.scaleX, video.height * video.scaleY, ime, surfaceCount, zoomCalls,
            source.first, source.second, if (open.value) 1 else 0).joinToString(" ")
        if (line != previous) {
            previous = line
            Log.i("KeyboardQA", "frame ${SystemClock.uptimeMillis()} $line")
        }
    }

    private fun drawChart() {
        val surface = video.holder.surface
        if (!surface.isValid) return
        val canvas = surface.lockCanvas(null)
        try {
            val w = source.first.toFloat()
            val h = source.second.toFloat()
            canvas.scale(canvas.width / w, canvas.height / h)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, w, h, 0xff0D2540.toInt(), 0xff15475A.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, p)
            p.shader = null
            p.color = 0x336BDFEE
            p.strokeWidth = 2f
            for (i in 1..15) canvas.drawLine(w * i / 16, 0f, w * i / 16, h, p)
            for (i in 1..11) canvas.drawLine(0f, h * i / 12, w, h * i / 12, p)
            p.color = 0xff6FF1CB.toInt()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 10f
            canvas.drawRect(5f, 5f, w - 5f, h - 5f, p)
            p.strokeWidth = 24f
            for (x in listOf(12f, w - 12)) for (y in listOf(12f, h - 12)) {
                canvas.drawLine(x, y, if (x < w / 2) 116f else w - 116f, y, p)
                canvas.drawLine(x, y, x, if (y < h / 2) 116f else h - 116f, p)
            }
            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.CENTER
            p.color = Color.WHITE
            p.textSize = 68f
            p.isFakeBoldText = true
            canvas.drawText("离线测试画面", w / 2, h / 2 - 28f, p)
            p.textSize = 43f
            p.isFakeBoldText = false
            canvas.drawText("${source.first} × ${source.second}", w / 2, h / 2 + 54f, p)
            p.color = 0xffFFCC72.toInt()
            p.strokeWidth = 7f
            p.style = Paint.Style.STROKE
            canvas.drawCircle(w * 0.75f, h * 0.75f, 43f, p)
            p.style = Paint.Style.FILL
            canvas.drawCircle(w * 0.75f, h * 0.75f, 10f, p)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    override val keyboard = KeyboardController(send = {})
    override fun canSendKeyboardInput() = true
    override fun canNavigateViewport() = false
    override fun pointerEpoch() = 0L
    override fun onSurface(surface: Surface?) { if (surface != null) surfaceCount++ }
    override fun onZoom(zoomed: Boolean, shownW: Float, shownH: Float) { zoomCalls++ }
    override fun onToggleKeyboard() { open.value = !open.value }
    override fun onMouseMoved(mouse: VirtualMouse) = Unit
    override fun onScreenPad(state: PadState?, rumble: Boolean) = Unit
    override fun onInput(events: List<Any>, now: Boolean) {
        for (event in events.filterIsInstance<JSONObject>()) {
            if (event.optString("type") == "mouseMove") {
                Log.i("KeyboardQA", "move " + event.getDouble("x") + " " + event.getDouble("y"))
            } else if (event.optString("type") == "mouseButton") {
                Log.i("KeyboardQA", "button " + event.getBoolean("down"))
            }
        }
    }

    private fun pinch() {
        val t = SystemClock.uptimeMillis()
        val x = remote.width * 0.66f
        val y = remote.height * 0.4f
        fun pair(d: Float) = listOf(Gestures.P(0, x - d, y), Gestures.P(1, x + d, y))
        val a = pair(130f)
        val b = pair(234f)
        remote.gestures.apply {
            down(a[0], t)
            pointerDown(a[1], a, t + 10)
            move(b, t + 40)
            pointerUp(b[1], 1, t + 50)
            up(b[0], t + 60)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode !in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F8) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_F1 -> onToggleKeyboard()
                KeyEvent.KEYCODE_F2 -> {
                    source = 1080 to 2400
                    session.videoSize.value = source
                    drawChart()
                }
                KeyEvent.KEYCODE_F3 -> pinch()
                KeyEvent.KEYCODE_F4 -> remote.fit()
                KeyEvent.KEYCODE_F5 -> keyboard.composing = "pin yin"
                KeyEvent.KEYCODE_F6 -> keyboard.composing = ""
                // Gboard can keep a system accessory strip even with the soft keyboard
                // preference off. Exercise an actual zero-IME window without overriding insets.
                KeyEvent.KEYCODE_F7 -> window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                KeyEvent.KEYCODE_F8 -> window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            }
        }
        return true
    }

    override fun onDestroy() {
        session.close()
        super.onDestroy()
    }
}
