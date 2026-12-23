package app.airhand.android.ui.session

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.airhand.android.AirhandApp
import app.airhand.android.R
import app.airhand.android.controller.IncomingFileOffer
import app.airhand.android.controller.MobileFileTransfers
import app.airhand.android.controller.RemoteSession
import app.airhand.android.core.ClipFiles
import app.airhand.android.core.ExtensionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private enum class ReceiveState { QUEUED, RUNNING, SAVED, FAILED, CANCELLED }
private data class ReceiveTask(
    val entry: ClipFiles.Entry,
    val state: ReceiveState = ReceiveState.QUEUED,
    val transferred: Long = 0,
    val destination: String? = null,
)

/** A real independent session page, not a remote file explorer.
 * Only the most recent explicitly offered remote clipboard tree is browseable.
 * Closing this page cancels its local jobs. Reconnection requires a fresh offer.
 */
@Composable
internal fun MobileFileCenter(session: RemoteSession) {
    val context = LocalContext.current
    val app = AirhandApp.instance
    val active by app.session.collectAsState()
    val phase by session.phase.collectAsState()
    val access by session.access.collectAsState()
    val extension by session.extensionDisplay.collectAsState()
    val offered by session.incomingFiles.collectAsState()
    val scope = rememberCoroutineScope()
    val eligible = active === session && phase == RemoteSession.Phase.Live && !access.viewOnly &&
        !access.pending && (session.mode == RemoteSession.Mode.CONTROL ||
        session.mode == RemoteSession.Mode.EXTENSION && extension?.state == ExtensionState.ON) && session.canOfferFiles()
    val offer = offered?.takeIf { eligible && session.isIncomingFileOffer(it) }

    val picker = rememberClipboardFilePicker(session) {}
    DisposableEffect(session) { onDispose { picker.onMenuHidden() } }

    var folders by remember(offer) { mutableStateOf<List<ClipFiles.Entry>>(emptyList()) }
    var listing by remember(offer, folders) { mutableStateOf<List<ClipFiles.Entry>>(emptyList()) }
    var loading by remember(offer, folders) { mutableStateOf(false) }
    var listError by remember(offer, folders) { mutableStateOf(false) }
    var refresh by remember(offer, folders) { mutableIntStateOf(0) }
    var selected by remember(offer, folders) { mutableStateOf<Set<ClipFiles.Entry>>(emptySet()) }
    var page by remember(offer, folders) { mutableIntStateOf(0) }

    val rows = remember(session) { MutableStateFlow<List<ReceiveTask>>(emptyList()) }
    val tasks by rows.collectAsState()
    var job by remember(session) { mutableStateOf<Job?>(null) }
    var cancelling by remember(session) { mutableStateOf(false) }
    var planning by remember(session) { mutableStateOf(false) }
    var planFailed by remember(session) { mutableStateOf(false) }
    var savedOffer by remember(session) { mutableStateOf<IncomingFileOffer?>(null) }

    LaunchedEffect(offer, folders, refresh) {
        listing = emptyList()
        listError = false
        selected = emptySet()
        page = 0
        val current = offer ?: return@LaunchedEffect
        if (folders.isEmpty()) {
            listing = current.entries
            return@LaunchedEffect
        }
        loading = true
        try {
            val result = MobileFileTransfers.list(current, folders.last(), recursive = false) {
                session.isIncomingFileOffer(current)
            }
            if (session.isIncomingFileOffer(current)) listing = result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            listError = true
        } finally {
            loading = false
        }
    }
    // Loss of the original offer cancels pending work even if the session remains connected.
    LaunchedEffect(offer) {
        if (savedOffer != null && offer !== savedOffer) {
            cancelling = job != null
            job?.cancel()
        }
    }

    fun start(current: IncomingFileOffer, chosen: List<ClipFiles.Entry>, retry: Boolean) {
        if (job != null || !session.isIncomingFileOffer(current) || chosen.isEmpty()) return
        savedOffer = current
        cancelling = false
        planFailed = false
        if (!retry) rows.value = emptyList()
        val nextJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                planning = true
                val valid = { session.isIncomingFileOffer(current) }
                val files = if (retry) chosen else MobileFileTransfers.plan(current, chosen, valid)
                currentCoroutineContext().ensureActive()
                check(valid())
                val batch = MobileFileTransfers.batchName()
                if (retry) {
                    rows.update { old ->
                        old.map { task ->
                            if (task.entry in files) ReceiveTask(task.entry) else task
                        }
                    }
                } else rows.value = files.map { ReceiveTask(it) }
                planning = false
                fun change(entry: ClipFiles.Entry, f: (ReceiveTask) -> ReceiveTask) {
                    rows.update { list -> list.map { if (it.entry == entry) f(it) else it } }
                }
                for (entry in files) {
                    currentCoroutineContext().ensureActive()
                    check(valid())
                    change(entry) { it.copy(state = ReceiveState.RUNNING) }
                    try {
                        var lastProgress = 0L
                        MobileFileTransfers.save(
                            context.applicationContext, current, entry, batch, valid,
                            progress = { bytes ->
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (bytes == entry.size || now - lastProgress >= 180) {
                                    lastProgress = now
                                    change(entry) { it.copy(transferred = bytes) }
                                }
                            },
                            complete = { path -> change(entry) {
                                it.copy(state = ReceiveState.SAVED, transferred = entry.size, destination = path)
                            } },
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        change(entry) { if (it.state == ReceiveState.SAVED) it else it.copy(state = ReceiveState.FAILED) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                planFailed = true
            } finally {
                rows.update { list -> list.map {
                    if (it.state == ReceiveState.QUEUED || it.state == ReceiveState.RUNNING)
                        it.copy(state = ReceiveState.CANCELLED)
                    else it
                } }
                planning = false
                cancelling = false
                job = null
            }
        }
        job = nextJob
        nextJob.start()
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.transfer_center_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.transfer_center_description), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = picker.onClick, enabled = eligible && picker.enabled) {
            Text(stringResource(R.string.clipboard_files_send))
        }
        Text(stringResource(picker.hint), style = MaterialTheme.typography.bodySmall)
        picker.selectedCount?.let { Text(stringResource(R.string.transfer_center_selected, it), style = MaterialTheme.typography.bodySmall) }
        picker.result?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                color = if (it == R.string.transfer_center_offer_ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
        HorizontalDivider()
        Text(stringResource(R.string.transfer_center_received), style = MaterialTheme.typography.titleSmall)
        val current = offer
        if (current == null) {
            Text(stringResource(if (eligible) R.string.transfer_center_wait_offer else R.string.clipboard_files_unavailable),
                style = MaterialTheme.typography.bodySmall)
        } else {
            if (folders.isNotEmpty()) {
                TextButton(onClick = { folders = folders.dropLast(1) }, enabled = job == null && !loading) {
                    Text(stringResource(R.string.transfer_center_parent))
                }
                Text(folders.last().path.joinToString("/"), style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (listError) {
                Text(stringResource(R.string.transfer_center_list_failed), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.transfer_center_retry)) }
            } else {
                if (listing.isEmpty()) Text(stringResource(R.string.transfer_center_empty))
                val pageSize = 40
                val maxPage = ((listing.size - 1).coerceAtLeast(0)) / pageSize
                for (entry in listing.drop(page.coerceAtMost(maxPage) * pageSize).take(pageSize)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = entry in selected,
                            onCheckedChange = { on -> selected = if (on) selected + entry else selected - entry },
                            enabled = entry.kind != "link" && job == null)
                        Column(Modifier.weight(1f)) {
                            Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(when (entry.kind) {
                                "dir" -> stringResource(R.string.transfer_center_folder)
                                "link" -> stringResource(R.string.transfer_center_link)
                                else -> Formatter.formatFileSize(context, entry.size)
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (entry.kind == "dir") {
                            TextButton(onClick = { folders = folders + entry }, enabled = job == null) {
                                Text(stringResource(R.string.transfer_center_open))
                            }
                        }
                    }
                }
                if (maxPage > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled = page > 0 && job == null, onClick = { page-- }) {
                            Text(stringResource(R.string.transfer_center_prev))
                        }
                        Text("${page + 1}/${maxPage + 1}", Modifier.align(Alignment.CenterVertically))
                        TextButton(enabled = page < maxPage && job == null, onClick = { page++ }) {
                            Text(stringResource(R.string.transfer_center_next))
                        }
                    }
                }
                Button(enabled = selected.isNotEmpty() && job == null,
                    onClick = { start(current, selected.toList(), retry = false) }) {
                    Text(stringResource(R.string.transfer_center_download, selected.size))
                }
            }
        }
        if (planning || tasks.isNotEmpty() || planFailed) {
            HorizontalDivider()
            Text(stringResource(R.string.transfer_center_tasks), style = MaterialTheme.typography.titleSmall)
            if (planning) {
                Text(stringResource(R.string.transfer_center_planning))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (planFailed) Text(stringResource(R.string.transfer_center_plan_failed), color = MaterialTheme.colorScheme.error)
            if (job != null) {
                TextButton(enabled = !cancelling, onClick = { cancelling = true; job?.cancel() }) {
                    Text(stringResource(if (cancelling) R.string.transfer_center_cancelling else R.string.transfer_center_cancel))
                }
            }
            val failed = tasks.filter { it.state == ReceiveState.FAILED || it.state == ReceiveState.CANCELLED }
            if (failed.isNotEmpty() && job == null && current != null && current === savedOffer) {
                TextButton(onClick = { start(current, failed.map { it.entry }, retry = true) }) {
                    Text(stringResource(R.string.transfer_center_retry))
                }
            }
            val savedCount = tasks.count { it.state == ReceiveState.SAVED }
            Text(stringResource(R.string.transfer_center_summary, savedCount, tasks.size))
            // Bound composition for very large directory trees. All tasks still run sequentially.
            for (task in tasks.filter { it.state != ReceiveState.SAVED }.take(20) +
                tasks.filter { it.state == ReceiveState.SAVED }.takeLast(10)) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(task.entry.path.joinToString("/"), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(when (task.state) {
                        ReceiveState.QUEUED -> R.string.transfer_center_queued
                        ReceiveState.RUNNING -> R.string.transfer_center_running
                        ReceiveState.SAVED -> R.string.transfer_center_saved
                        ReceiveState.FAILED -> R.string.transfer_center_failed
                        ReceiveState.CANCELLED -> R.string.transfer_center_cancelled
                    }))
                    if (task.state == ReceiveState.RUNNING) {
                        val progress = if (task.entry.size == 0L) 0f else
                            (task.transferred.toDouble() / task.entry.size.toDouble()).toFloat().coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text("${Formatter.formatFileSize(context, task.transferred)} / ${Formatter.formatFileSize(context, task.entry.size)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    task.destination?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
