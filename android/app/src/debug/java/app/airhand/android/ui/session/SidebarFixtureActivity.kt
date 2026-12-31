package app.airhand.android.ui.session

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.airhand.android.AirhandApp
import app.airhand.android.R
import app.airhand.android.controller.RemoteSession
import app.airhand.android.core.OsKind
import app.airhand.android.data.VirtualMouse
import app.airhand.android.ui.AirhandActivity
import app.airhand.android.ui.ConfirmDialog
import app.airhand.android.ui.theme.AirhandTheme

/** Offline debug fixture for the real menu. No start(), live peer, network or synthetic frames. */
class SidebarFixtureActivity : AirhandActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        val app = AirhandApp.instance
        setContent {
            val session = remember {
                RemoteSession(app, "123456", RemoteSession.Mode.CONTROL).apply {
                    hostOs.value = "windows"
                    hostName.value = "QA Laptop"
                    hostMute.value = RemoteSession.HostMute(false, false)
                }
            }
            DisposableEffect(session) { onDispose { session.close() } }
            val settings by app.settings.flow.collectAsState()
            var open by remember { mutableStateOf(true) }
            var larger by remember { mutableStateOf(false) }
            var mode by remember { mutableStateOf(UiMode.TRACKPAD) }
            var confirm by remember { mutableStateOf(false) }
            val close = { open = false }
            val os = OsKind.WINDOWS
            AirhandTheme(dark = !larger) {
                Box(Modifier.fillMaxSize().background(if (larger) Color.White else Color(0xFF111927))) {
                    if (open) Text("Motide · QA", color = if (larger) Color.DarkGray else Color.LightGray,
                        modifier = Modifier.align(if (larger) Alignment.TopEnd else Alignment.TopStart).padding(32.dp))
                    else Button(onClick = { larger = true; open = true }, modifier = Modifier.align(Alignment.Center)) {
                        Text("QA 130%")
                    }
                }
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, if (larger) 1.3f else 1f)) {
                    if (open) SessionMenu(session, os, !larger, false, SessionTab.QUICK, close,
                        onDisconnect = { close(); confirm = true }) { page ->
                        when (page) {
                            SessionPage.QUICK -> QuickControls(
                                session = session, landscape = true, mode = mode, tablet = false, nativeTablet = false,
                                hostOs = os, hostReady = true, onMode = { mode = it }, onFit = close, onRotate = close,
                                onKeyboard = close, onPip = close, inputReady = !larger, navActions = emptyList(), extra = {},
                            )
                            SessionPage.VIDEO -> VideoCategoryPage(session, settings, app::updateSettings)
                            SessionPage.AUDIO -> AudioPage(session)
                            SessionPage.MOUSE_TOUCH -> MouseTouchCategoryPage(session, os, settings, VirtualMouse(), app::updateSettings)
                            SessionPage.KEYBOARD -> KeyboardCategoryPage(session, os, emptyList(), settings,
                                app::updateSettings, !larger, {}, {})
                            SessionPage.CLIPBOARD -> ClipboardActions(session, !larger, close)
                            SessionPage.FILES -> MobileFileCenter(session)
                            SessionPage.GAME -> GamePage(session.deviceId, {}, close)
                            SessionPage.HELP -> GestureHelp(Gestures.Mode.TRACKPAD, false)
                            else -> error("Unavailable fixture page")
                        }
                    }
                    if (confirm) ConfirmDialog(
                        title = stringResource(R.string.disconnect_title), text = stringResource(R.string.disconnect_text, "QA Laptop"),
                        confirm = stringResource(R.string.disconnect), onDismiss = { confirm = false },
                        onConfirm = { confirm = false }, destructive = true,
                    )
                }
            }
        }
    }
}
