#!/usr/bin/env python3
"""Generate debug-only screenshots from the checked-out production Compose functions.

No fake authentication, real session, native controller, remote host, or network.
The debug manifest strips INTERNET and replaces the Application. All bootstrapped
files live in src/debug of the disposable CI checkout, never src/main or release.
"""
from pathlib import Path
import hashlib
import os
import re

REPO = Path(__file__).resolve().parents[2]
BASE = REPO / "android/app/src"
PKG = "app.airhand.android.ui.session"
SRC = BASE / "main/java" / PKG.replace(".", "/")
NAMES = {
    "SessionMenu": ["SessionMenu", "RailTab", "PageTabs"],
    "PhoneSession": ["QuickControls", "QuickQuality", "SessionOptions", "QuickRow", "Action", "ModeCard",
        "VideoCategoryPage", "MouseTouchCategoryPage", "VirtualMouseOptions", "PercentSliderRow", "MenuSection",
        "KeyboardCategoryPage", "SwapCtrlCommand", "Shortcuts", "ShortcutDialog", "Key", "ExternalKeyboardCapture",
        "SystemActions", "AudioPage", "GamepadSection"],
    "GameUi": ["strings", "GamePage", "LayoutRow", "TemplateDialog"],
}
def once(text, a, b):
    if text.count(a) != 1:
        raise ValueError("Candidate source changed: expected one " + repr(a))
    return text.replace(a,b)

def function(text, name):
    # Top-level declaration; nested braces are indented by Kotlin style.
    match=re.search(r"^(?:private |internal )?fun (?:<T> )?"+re.escape(name)+r"\(", text,re.M)
    if not match: raise ValueError("Missing production composable "+name)
    end=text.index("\n}",match.end())+2
    out=text[match.start():end]
    if "@Composable" not in text[max(match.start()-80,0):match.start()]: raise ValueError("Non-Compose "+name)
    return "@Composable\n"+re.sub(r"^(?:internal |private )?fun ", "private fun ", out)

def build(src):
    source={key:(src/(key+".kt")).read_text(encoding="utf-8") for key in NAMES}
    files=(src/"MobileFileCenter.kt").read_text(encoding="utf-8")
    allImports={imp for v in source.values() for imp in re.findall(r"^import .+$", v,re.M)}
    fns={k:function(source[fn],k) for fn, names in NAMES.items() for k in names}
    def edit(key,a,b):fns[key]=once(fns[key],a,b)
    # Route the production navigation through the requested starting page.
    edit("SessionMenu", "    os: OsKind,", "    os: OsKind,\n    start: SessionPage,")
    edit("SessionMenu", "mutableStateOf(SessionTab.QUICK)", "mutableStateOf(start.tab)")
    edit("SessionMenu", "mutableStateMapOf<SessionTab, SessionPage>()", "mutableStateMapOf(start.tab to start)")
    edit("SessionMenu", "content(p)", '''Text("测试数据 · 仅布局 · " + p.name, Modifier.padding(horizontal = 14.dp).semantics {
                                contentDescription = "airhand-layout:" + p.name
                            }, style = MaterialTheme.typography.labelSmall)
                            content(p)''')
    edit("SessionMenu", "session: RemoteSession", "session: LayoutFixture")
    for k in list(fns):
        if k!="SessionMenu": fns[k]=fns[k].replace("session: RemoteSession","session: LayoutFixture")
    edit("Shortcuts","val store = AirhandApp.instance.shortcuts",
         "val local = LocalContext.current\n    val store = remember(local) { app.airhand.android.data.ShortcutStore(local) }")
    edit("VirtualMouseOptions","fun save(next: VirtualMouse) = AirhandApp.instance.games.setDevice(code, mouse = next)",
         "val model = LocalLayoutFixture.current\n    fun save(next: VirtualMouse) { model.mouse = next }")
    edit("GamePage","val games = AirhandApp.instance.games",
         'val local = LocalContext.current\n    val games = remember(local) { app.airhand.android.data.GameStore(local, "layout.invalid") }')
    edit("ExternalKeyboardCapture","val connected by InputService.connected.collectAsState()", "val connected = false")
    edit("ExternalKeyboardCapture","if (guide) AccessibilityGuide(onDismiss = { guide = false })",
         'if (guide) Text("测试界面不会打开系统权限设置")')
    # Use the candidate's empty file-center branch with inert test data.
    outer=files[files.index("    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)"):files.index("        if (transfer.busy ||")]
    empty_start=files.index("        Text(stringResource(R.string.transfer_center_description)")
    empty=files[empty_start:files.index("        val current = offer",empty_start)]
    if "clipboard_files_send" not in empty or "transfer_center_received" not in empty: raise ValueError("Incomplete file-center branch")
    wait=files[files.index("            Text(stringResource(if (eligible) R.string.transfer_center_wait_offer"):files.index("        } else {",files.index("            Text(stringResource(if (eligible) R.string.transfer_center_wait_offer"))]
    filesui="@Composable\nprivate fun LayoutFiles() {\n    val eligible = true\n    val picker = LayoutPicker()\n"+outer+empty+wait+"\n    }\n}\n"
    body="\n\n".join(fns.values())
    # Avoid collisions with file-private production declarations while keeping
    # those that the fixture deliberately references through internal functions.
    body=re.sub(r"\b("+"|".join(fns)+r")(?=\s*\()",lambda m:"Layout"+m[0],body)
    body=re.sub(r"\bUiMode\b","LayoutUiMode",body)
    if "AirhandApp.instance" in body or "session.start(" in body: raise ValueError("Production side effects in fixture")
    # The compiler validates callbacks against the actual production menus.
    imports="\n".join(sorted(allImports))
    return HEADER+"\n"+imports+"\n"+MORE+"\n"+body+"\n"+filesui+"\n"+ACTIVITY

HEADER='''@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.airhand.android.ui.session
'''
MORE='''import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.airhand.android.ui.theme.AirhandTheme
import kotlinx.coroutines.flow.MutableStateFlow
import app.airhand.android.core.Quality
'''
ACTIVITY='''
private enum class LayoutUiMode { TRACKPAD, TOUCH }
private class LayoutPicker {
    val enabled = true
    val hint = R.string.clipboard_files_send_desc
    val selectedCount: Int? = null
    val result: Int? = null
    val onClick: () -> Unit = {}
}
private val LocalLayoutFixture = staticCompositionLocalOf<LayoutFixture> { error("Missing QA layout data") }
// Pure Compose state only. No real controller, credential, host, files or transport.
private class LayoutFixture {
    val mode = RemoteSession.Mode.CONTROL
    val os = OsKind.WINDOWS
    val code = "000000"
    val deviceId = "layout.invalid:display"
    val access = MutableStateFlow(RemoteSession.Access(false, false))
    val audioOn = MutableStateFlow(true)
    val avSyncOn = MutableStateFlow(false)
    val hostMute = MutableStateFlow<RemoteSession.HostMute?>(null)
    val displays = MutableStateFlow(emptyList<Int>())
    val gamepadState = MutableStateFlow<GamepadSupport?>(GamepadSupport.READY)
    val gamepadEnabled = MutableStateFlow(false)
    val gamepadDetail = MutableStateFlow<String?>(null)
    val localPads = MutableStateFlow(emptyList<LayoutPad>())
    data class LayoutPad(val pad: Int, val name: String, val rumble: Boolean)
    val mouseLock = MutableStateFlow(false)
    val stats = MutableStateFlow<app.airhand.android.core.Stats?>(null)
    val hostName = MutableStateFlow("Layout workstation")
    val safety = MutableStateFlow<String?>(null)
    val virtualDisplay = MutableStateFlow<Boolean?>(null)
    val privacyState = MutableStateFlow<Boolean?>(null)
    val extensionDisplay = MutableStateFlow<RemoteSession.ExtensionDisplay?>(null)
    val extension: Any? = null
    val hello = MutableStateFlow<Boolean?>(true)
    val encoder = MutableStateFlow<app.airhand.android.core.EncoderInfo?>(null)
    var config by mutableStateOf(Settings())
    var mouse by mutableStateOf(VirtualMouse())
    val quality = MutableStateFlow(config.quality())
    val swapCtrlCommand = MutableStateFlow(false)
    fun setSwapCtrlCommand(on:Boolean) { swapCtrlCommand.value = on }
    fun setAudio(on:Boolean) { audioOn.value = on }
    fun setAvSync(on:Boolean) { avSyncOn.value = on }
    fun setHostMute(on:Boolean) { hostMute.value = RemoteSession.HostMute(on,false) }
    fun setViewOnly(on:Boolean) { access.value = RemoteSession.Access(on,false) }
    fun setGamepadEnabled(on:Boolean) { gamepadEnabled.value = on }
    fun setQuality(next:Quality) { quality.value = next }
    fun setCodec(c:Codec?) { config = config.copy(codec = c?.wire ?: ""); quality.value = quality.value.copy(codec = c ?: Codec.H264) }
    fun usableCodecs() = listOf(Codec.H264, Codec.H265)
    fun saveCurrentQualityAsDefault() { config = config.withQuality(quality.value) }
}

class MenuPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(app.airhand.android.BuildConfig.DEBUG)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val first = intent.getStringExtra("page")?.let { runCatching { SessionPage.valueOf(it) }.getOrNull() } ?: SessionPage.QUICK
        setContent {
            AirhandTheme(dark = true) {
                val s = remember { LayoutFixture() }
                val update: ((Settings)->Settings)->Unit = { change -> s.config = change(s.config) }
                var open by remember { mutableStateOf(true) }
                var mode by remember { mutableStateOf(LayoutUiMode.TRACKPAD) }
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF14253C), Color(0xFF253E52))))) {
                    Column(Modifier.align(Alignment.CenterStart).padding(20.dp)) {
                        Text("AIRHAND  /  QA", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("测试数据 · 仅布局", color = Color.White)
                        if (!open) TextButton(onClick = { open = true }) { Text("菜单") }
                    }
                }
                CompositionLocalProvider(LocalLayoutFixture provides s) {
                    if (open) LayoutSessionMenu(s, s.os, first, true, false, {open=false}, {open=false}) { page ->
                        when (page) {
                            SessionPage.QUICK -> LayoutQuickControls(s, resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE,
                                mode, {mode=it}, {}, {}, {}, null, {})
                            SessionPage.VIDEO -> LayoutVideoCategoryPage(s,s.config,update)
                            SessionPage.AUDIO -> LayoutAudioPage(s)
                            SessionPage.MOUSE_TOUCH -> LayoutMouseTouchCategoryPage(s,s.os,s.config,s.mouse,update)
                            SessionPage.KEYBOARD -> LayoutKeyboardCategoryPage(s,s.os,emptyList(),s.config,update,{},{})
                            SessionPage.FILES -> LayoutFiles()
                            SessionPage.GAME -> LayoutGamePage(s.deviceId,{},{})
                            SessionPage.GAMEPADS -> LayoutGamepadSection(s,s.os)
                            else -> Text("该页未注入布局样本")
                        }
                    }
                }
            }
        }
    }
}
'''
MANIFEST='''<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
    <application android:name="android.app.Application" tools:replace="android:name">
        <activity android:name="app.airhand.android.ui.session.MenuPreviewActivity" android:exported="true"
                  android:theme="@style/Theme.Airhand.Session" android:screenOrientation="landscape" />
    </application>
</manifest>
'''
def main():
    if os.environ.get("GITHUB_ACTIONS")!="true" or os.environ.get("AIRHAND_MENU_PREVIEW")!="1":
        raise SystemExit("Refusing to generate outside opted-in screenshot CI.")
    target=BASE/"debug"
    paths={target/"AndroidManifest.xml":MANIFEST,target/"java"/PKG.replace(".","/")/"MenuPreviewActivity.kt":build(SRC)}
    if any(p.exists() for p in paths): raise SystemExit("Refusing to overwrite existing debug sources.")
    for p,contents in paths.items():
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text(contents,encoding="utf8")
        print(f"{p.relative_to(REPO)}  {hashlib.sha256(contents.encode()).hexdigest()[:12]}")
if __name__=="__main__": main()
