#!/usr/bin/env python3
"""Stage a private observation/test driver in the ephemeral debug source set only."""
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
if os.environ.get("GITHUB_ACTIONS") != "true" or not os.environ.get("QA_HOST_CONFIG"):
    raise SystemExit("Not an isolated screenshot CI job")
base=ROOT/"android/app/src/debug"
kt=base/"java/app/airhand/android/qa/NativeQaObserver.kt"
manifest=base/"AndroidManifest.xml"
if kt.exists() or manifest.exists():
    raise SystemExit("Refusing to replace an existing debug component")
kt.parent.mkdir(parents=True,exist_ok=True)
manifest.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
  <application><provider android:name="app.airhand.android.qa.NativeQaObserver"
    android:authorities="app.airhand.android.debug.isolated-qa" android:exported="false"
    android:grantUriPermissions="false" /></application>
</manifest>''',encoding="utf-8")
kt.write_text('''package app.airhand.android.qa

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.airhand.android.AirhandApp
import app.airhand.android.BuildConfig
import app.airhand.android.controller.RemoteSession
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.File

/** Private instrumentation in the disposable CI APK, never in production sources. */
class NativeQaObserver : ContentProvider() {
    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        if (!BuildConfig.DEBUG || ctx.packageName != "app.airhand.android.debug" ||
            BuildConfig.DEFAULT_SERVER != "10.0.2.2:4433" ||
            !BuildConfig.DEFAULT_SERVER_FP.matches(Regex("[a-fA-F0-9]{64}"))) return false
        Handler(Looper.getMainLooper()).post {
            val app = ctx.applicationContext as AirhandApp
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val dir = app.cacheDir
            val status = File(dir,"qa-stages.txt")
            val req = File(dir,"qa-request.json")
            val known = setOf("codeNotFound","hostOffline","serverTimeout","notConnected","serverLost",
                "pairingRequired","pairingFailed","pairingUnavailable","hostKeyChanged",
                "peerIncompatible","failed","hostEnded","rejected","invalidCode","hostBusy","rateLimited")
            fun record(tag:String) {
                if (status.length() < 8192) status.appendText(tag + "\\n")
            }
            record("ready")
            scope.launch {
                app.session.collectLatest { s ->
                    if (s == null) { record("none"); return@collectLatest }
                    record("new-session")
                    coroutineScope {
                        launch {
                            s.phase.collect { phase ->
                                val kind = when(phase) {
                                    is RemoteSession.Phase.Failed -> phase.reason.kind
                                    is RemoteSession.Phase.Ended -> phase.reason.kind
                                    is RemoteSession.Phase.Reconnecting -> phase.reason.kind
                                    else -> ""
                                }
                                record("session-" + phase.javaClass.simpleName +
                                    if (kind in known) ":" + kind else "")
                            }
                        }
                        launch { s.videoSize.filterNotNull().first { it.first > 0 && it.second > 0 }; record("video-packet") }
                        launch { s.frameReady.first { it }; record("surface-frame") }
                        launch { s.decoderStats.filterNotNull().first { it.decodeMs != null }; record("decoded-frame") }
                    }
                }
            }
            scope.launch {
                while (true) {
                    delay(200)
                    if (!req.isFile) continue
                    record("driver-observed-request")
                    val data = try { JSONObject(req.readText()) } catch (_: Exception) { null }
                    req.delete()
                    if (app.controller.address != BuildConfig.DEFAULT_SERVER ||
                        app.settings.value.fingerprint != BuildConfig.DEFAULT_SERVER_FP) {
                        record("fixture-rejected"); continue
                    }
                    val code = data?.optString("code") ?: ""
                    val pin = data?.optString("pin") ?: ""
                    if (!code.matches(Regex("[1-9][0-9]{5}")) || !pin.matches(Regex("[0-9]{6}"))) {
                        record("fixture-rejected"); continue
                    }
                    // The real connect command and host pairing check still run unchanged.
                    // No writes to session, presence, video-ready flags, or trust databases.
                    record("isolated-auth-request")
                    try { app.startSession(code, RemoteSession.Mode.CONTROL, pairing=pin) }
                    catch (_: Exception) { record("start-exception") }
                }
            }
        }
        return true
    }
    override fun query(uri:Uri, projection:Array<out String>?, selection:String?,
        selectionArgs:Array<out String>?, sortOrder:String?):Cursor? = null
    override fun getType(uri:Uri):String? = null
    override fun insert(uri:Uri, values:ContentValues?):Uri? = null
    override fun delete(uri:Uri, selection:String?, selectionArgs:Array<out String>?):Int = 0
    override fun update(uri:Uri, values:ContentValues?, selection:String?, selectionArgs:Array<out String>?):Int = 0
}
''',encoding="utf-8")
