package app.airhand.android.ui.session

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.airhand.android.AirhandApp
import app.airhand.android.R
import app.airhand.android.ui.SessionControlMetrics
import app.airhand.android.controller.MobileFileTransfers
import app.airhand.android.controller.ReceiveState
import app.airhand.android.controller.ReceiveTask
import app.airhand.android.controller.RemoteSession
import app.airhand.android.core.ClipFiles
import app.airhand.android.core.ExtensionState
import kotlinx.coroutines.CancellationException

/** Keep an active receive queue visible after the user returns to the remote screen. */
@Composable
internal fun ActiveFileTransfer(session: RemoteSession, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val queue = session.receiveQueue
    val transfer by queue.state.collectAsState()
    if (!transfer.busy || transfer.offer == null) return

    val current = transfer.rows.firstOrNull { it.state == ReceiveState.RUNNING }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpen, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.transfer_center_title))
                }
                TextButton(onClick = queue::cancel, enabled = !transfer.cancelling) {
                    Text(stringResource(R.string.cancel))
                }
            }
            Text(
                when {
                    transfer.cancelling -> stringResource(R.string.transfer_center_cancelling)
                    transfer.planning -> stringResource(R.string.transfer_center_planning)
                    else -> stringResource(R.string.transfer_center_summary,
                        transfer.rows.count { it.state == ReceiveState.SAVED }, transfer.rows.size)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            val bar = Modifier.fillMaxWidth().padding(vertical = 6.dp)
            if (current == null || transfer.cancelling) LinearProgressIndicator(modifier = bar)
            else LinearProgressIndicator(progress = { current.progress }, modifier = bar)
        }
    }
}

private const val TASK_PAGE_SIZE = 5

/** Keep receipt pages stable while progress changes. Pin the running item even on another page. */
internal fun receiveTaskPage(tasks: List<ReceiveTask>, page: Int): List<ReceiveTask> {
    if (tasks.isEmpty()) return emptyList()
    val start = page.coerceIn(0, tasks.lastIndex / TASK_PAGE_SIZE) * TASK_PAGE_SIZE
    val slice = tasks.subList(start, minOf(start + TASK_PAGE_SIZE, tasks.size))
    val running = tasks.firstOrNull { it.state == ReceiveState.RUNNING } ?: return slice
    return listOf(running) + slice.filterNot { it === running }
}

@Composable
private fun PageButtons(page: Int, last: Int, enabled: Boolean = true, onPage: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = enabled && page > 0, onClick = { onPage(page - 1) }) {
            Text(stringResource(R.string.transfer_center_prev))
        }
        Text("${page + 1}/${last + 1}", style = MaterialTheme.typography.labelLarge)
        TextButton(enabled = enabled && page < last, onClick = { onPage(page + 1) }) {
            Text(stringResource(R.string.transfer_center_next))
        }
    }
}

/** A real independent session page, not a remote file explorer.
 * Only the most recent explicitly offered remote clipboard tree is browseable.
 * Receiving belongs to the live session, not this page. Reconnection requires a fresh offer.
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

    val queue = session.receiveQueue
    val transfer by queue.state.collectAsState()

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
    Column(Modifier.fillMaxWidth().padding(start = SessionControlMetrics.inset, end = SessionControlMetrics.inset, top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.transfer_center_title), style = MaterialTheme.typography.titleMedium)
        if (transfer.busy || transfer.rows.isNotEmpty() || transfer.planFailed || transfer.interrupted) {
            HorizontalDivider()
            Text(stringResource(R.string.transfer_center_tasks), style = MaterialTheme.typography.titleSmall)
            val tasks = transfer.rows
            if (transfer.busy) {
                Text(stringResource(R.string.transfer_session_active_hint), style = MaterialTheme.typography.bodySmall)
                if (transfer.planning) {
                    Text(stringResource(R.string.transfer_center_planning))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                TextButton(enabled = !transfer.cancelling, onClick = queue::cancel) {
                    Text(stringResource(if (transfer.cancelling) R.string.transfer_center_cancelling else R.string.transfer_center_cancel))
                }
            }
            if (transfer.planFailed) Text(stringResource(R.string.transfer_center_plan_failed), color = MaterialTheme.colorScheme.error)
            if (transfer.interrupted && transfer.offer != null) Text(stringResource(R.string.transfer_center_cancelled))
            if (transfer.offer == null && (transfer.planFailed || transfer.interrupted || tasks.any { it.state != ReceiveState.SAVED }))
                Text(stringResource(R.string.transfer_session_expired), style = MaterialTheme.typography.bodySmall)
            val sameOffer = offer
            if (transfer.canRetry && sameOffer != null && sameOffer === transfer.offer) {
                TextButton(onClick = { queue.retry(sameOffer) }) {
                    Text(stringResource(R.string.transfer_center_retry))
                }
            }
            val savedCount = tasks.count { it.state == ReceiveState.SAVED }
            if (tasks.isNotEmpty()) Text(stringResource(R.string.transfer_center_summary, savedCount, tasks.size))
            var receiptPage by remember(transfer.offer) { mutableIntStateOf(0) }
            val lastReceiptPage = tasks.lastIndex.coerceAtLeast(0) / TASK_PAGE_SIZE
            if (lastReceiptPage > 0) {
                PageButtons(receiptPage.coerceAtMost(lastReceiptPage), lastReceiptPage) { receiptPage = it }
            }
            for (task in receiveTaskPage(tasks, receiptPage)) {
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
                        LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
                        Text("${Formatter.formatFileSize(context, task.transferred)} / ${Formatter.formatFileSize(context, task.entry.size)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    task.destination?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Button(modifier = Modifier.fillMaxWidth().heightIn(min = SessionControlMetrics.height),
            shape = SessionControlMetrics.shape, onClick = picker.onClick, enabled = eligible && picker.enabled) {
            Text(stringResource(R.string.clipboard_files_send))
        }
        Text(stringResource(picker.hint), style = MaterialTheme.typography.bodySmall)
        picker.selectedCount?.let { Text(stringResource(R.string.transfer_center_selected, it), style = MaterialTheme.typography.bodySmall) }
        picker.result?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                color = if (it == R.string.transfer_center_offer_ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
        HorizontalDivider()
        if (eligible) Text(stringResource(R.string.transfer_center_received), style = MaterialTheme.typography.titleSmall)
        val current = offer
        if (current == null) {
            if (eligible) Text(stringResource(R.string.transfer_center_wait_offer),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (folders.isNotEmpty()) {
                TextButton(onClick = { folders = folders.dropLast(1) }, enabled = !transfer.busy && !loading) {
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
                val pageSize = 10
                val maxPage = ((listing.size - 1).coerceAtLeast(0)) / pageSize
                for (entry in listing.drop(page.coerceAtMost(maxPage) * pageSize).take(pageSize)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val selectable = entry.kind != "link" && !transfer.busy
                        Row(
                            Modifier.weight(1f).heightIn(min = SessionControlMetrics.height)
                                .toggleable(entry in selected, enabled = selectable, role = Role.Checkbox) { on ->
                                    selected = if (on) selected + entry else selected - entry
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(checked = entry in selected, onCheckedChange = null, enabled = selectable)
                            Column(Modifier.weight(1f)) {
                                Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(when (entry.kind) {
                                    "dir" -> stringResource(R.string.transfer_center_folder)
                                    "link" -> stringResource(R.string.transfer_center_link)
                                    else -> Formatter.formatFileSize(context, entry.size)
                                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (entry.kind == "dir") {
                            TextButton(onClick = { folders = folders + entry }, enabled = !transfer.busy) {
                                Text(stringResource(R.string.transfer_center_open))
                            }
                        }
                    }
                }
                if (maxPage > 0) {
                    PageButtons(page, maxPage, enabled = !transfer.busy) { page = it }
                }
                Button(modifier = Modifier.fillMaxWidth().heightIn(min = SessionControlMetrics.height),
                    shape = SessionControlMetrics.shape, enabled = selected.isNotEmpty() && !transfer.busy,
                    onClick = { queue.start(current, selected.toList()) }) {
                    Text(stringResource(R.string.transfer_center_download, selected.size))
                }
            }
        }
        if (eligible) Text(stringResource(R.string.transfer_center_description), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
