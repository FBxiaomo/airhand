package app.airhand.android.ui.session

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.airhand.android.AirhandApp
import app.airhand.android.R
import app.airhand.android.controller.FileOfferBinding
import app.airhand.android.controller.RemoteSession
import app.airhand.android.controller.TransferPaths
import app.airhand.android.core.ClipFiles
import app.airhand.android.core.ExtensionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

internal class ClipboardFilePickerState(
    val enabled: Boolean,
    val hint: Int,
    val result: Int?,
    val selectedCount: Int?,
    val onClick: () -> Unit,
    val onMenuHidden: () -> Unit,
)

private class FileSelection(val target: FileOfferBinding.Target) {
    val active = AtomicBoolean(true)
}

/** Register at the session root so the picker result survives normal Activity pause/resume and menu transitions. */
@Composable
internal fun rememberClipboardFilePicker(session: RemoteSession, onDone: () -> Unit): ClipboardFilePickerState {
    val context = LocalContext.current
    val app = AirhandApp.instance
    val active by app.session.collectAsState()
    val phase by session.phase.collectAsState()
    val access by session.access.collectAsState()
    val extension by session.extensionDisplay.collectAsState()
    val scope = rememberCoroutineScope()
    // Deliberately not saved across Activity recreation: an old result must not auto-send.
    var pending by remember(session) { mutableStateOf<FileSelection?>(null) }
    var preparing by remember(session) { mutableStateOf(false) }
    var resultMessage by remember(session) { mutableStateOf<Int?>(null) }
    var selectedCount by remember(session) { mutableStateOf<Int?>(null) }
    var resultTarget by remember(session) { mutableStateOf<FileOfferBinding.Target?>(null) }

    fun toast(message: Int) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { result ->
        val selected = pending
        val files = result.distinct()
        if (files.isEmpty()) {
            pending = null
        } else {
            if (selected == null || !selected.active.get() || !session.isFileOfferTarget(selected.target)) {
                pending = null
                resultMessage = R.string.clipboard_files_target_changed
                toast(R.string.clipboard_files_target_changed)
            } else {
                preparing = true
                selectedCount = files.size
                resultTarget = selected.target
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        if (!isActive || !selected.active.get() || !session.isFileOfferTarget(selected.target)) false
                        else runCatching {
                            ClipFiles.offer(context.applicationContext, files) { opened ->
                                // Provider I/O can take time. Recheck the original target at handoff;
                                // never silently offer a partial selection or fall back to a host session.
                                val namesOk = runCatching {
                                    val names = (0 until opened.length()).map { opened.getJSONObject(it).getString("name") }
                                    names.size <= TransferPaths.MAX_OFFER && names.all(TransferPaths::validPart) &&
                                        names.map { TransferPaths.destinationKey(listOf(it)) }.toSet().size == names.size
                                }.getOrDefault(false)
                                if (!isActive || !selected.active.get() || opened.length() != files.size || !namesOk) {
                                    ClipFiles.closeFds(opened)
                                    false
                                } else session.offerFiles(opened, selected.target)
                            }
                        }.getOrDefault(false)
                    }
                    pending = null
                    preparing = false
                    resultMessage = if (ok) R.string.transfer_center_offer_ready else R.string.clipboard_files_failed
                    toast(if (ok) R.string.clip_files_offered else R.string.clipboard_files_failed)
                    if (ok) onDone()
                }
            }
        }
    }
    val eligible = active === session && phase == RemoteSession.Phase.Live && !access.viewOnly &&
        !access.pending && (session.mode == RemoteSession.Mode.CONTROL ||
        session.mode == RemoteSession.Mode.EXTENSION && extension?.state == ExtensionState.ON) && session.canOfferFiles()
    val enabled = eligible && pending == null && !preparing
    return ClipboardFilePickerState(
        enabled = enabled,
        hint = when {
            preparing -> R.string.clipboard_files_preparing
            pending != null -> R.string.clipboard_files_selecting
            eligible -> R.string.clipboard_files_send_desc
            else -> R.string.clipboard_files_unavailable
        },
        result = resultMessage?.takeUnless {
            it == R.string.transfer_center_offer_ready &&
                resultTarget?.let(session::isFileOfferTarget) != true
        },
        selectedCount = selectedCount?.takeIf { resultTarget?.let(session::isFileOfferTarget) == true },
        onClick = {
            val target = session.captureFileOfferTarget()
            if (pending == null && !preparing) {
                resultMessage = null
                selectedCount = null
                resultTarget = null
                if (target == null) {
                    toast(R.string.clipboard_files_target_changed)
                } else {
                    pending = FileSelection(target)
                    try {
                        picker.launch(arrayOf("*/*"))
                    } catch (_: RuntimeException) {
                        pending = null
                        resultMessage = R.string.clipboard_files_picker_failed
                        toast(R.string.clipboard_files_picker_failed)
                    }
                }
            }
        },
        onMenuHidden = { pending?.active?.set(false) },
    )
}
