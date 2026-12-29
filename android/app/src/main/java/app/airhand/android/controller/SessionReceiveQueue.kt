package app.airhand.android.controller

import app.airhand.android.core.ClipFiles.Entry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class ReceiveState { QUEUED, RUNNING, SAVED, FAILED, CANCELLED }

internal data class ReceiveTask(
    val entry: Entry,
    val state: ReceiveState = ReceiveState.QUEUED,
    val transferred: Long = 0,
    val destination: String? = null,
) {
    val progress get() = if (entry.size <= 0L) 0f else
        (transferred.toDouble() / entry.size).toFloat().coerceIn(0f, 1f)
}

internal data class ReceiveSnapshot(
    val offer: IncomingFileOffer? = null,
    val rows: List<ReceiveTask> = emptyList(),
    val busy: Boolean = false,
    val planning: Boolean = false,
    val cancelling: Boolean = false,
    val planFailed: Boolean = false,
    val interrupted: Boolean = false,
) {
    val canRetry get() = !busy && offer != null && (planFailed || interrupted ||
        rows.any { it.state == ReceiveState.FAILED || it.state == ReceiveState.CANCELLED })
}

/** Owned by ONE RemoteSession, never by a file-center composable or singleton.
 * Re-opening the page subscribes to the same state. Retrying requires a user action and the SAME
 * live offer; a replacement, reconnect or revocation never inherits an earlier approval.
 */
internal class SessionReceiveQueue(
    private val scope: CoroutineScope,
    private val valid: (IncomingFileOffer) -> Boolean,
    private val plan: suspend (IncomingFileOffer, List<Entry>, () -> Boolean) -> List<Entry>,
    private val batchName: () -> String,
    private val save: suspend (IncomingFileOffer, Entry, String, () -> Boolean, (Long) -> Unit, (String) -> Unit) -> Unit,
) {
    private val mutable = MutableStateFlow(ReceiveSnapshot())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var selected: List<Entry> = emptyList()
    private var batch = ""

    @Synchronized fun start(offer: IncomingFileOffer, entries: List<Entry>) {
        if (job != null || entries.isEmpty() || !valid(offer)) return
        selected = entries.toList()
        batch = batchName()
        mutable.value = ReceiveSnapshot(offer = offer, busy = true, planning = true)
        launchWork(offer, selected, replan = true)
    }

    @Synchronized fun retry(offer: IncomingFileOffer) {
        val last = state.value
        if (job != null || !last.canRetry || last.offer !== offer || !valid(offer)) return
        val replan = last.rows.isEmpty()
        val entries = if (replan) selected else last.rows.filter {
            it.state == ReceiveState.CANCELLED || it.state == ReceiveState.FAILED
        }.map { it.entry }
        if (entries.isEmpty()) return
        mutable.value = last.copy(busy = true, planning = replan, planFailed = false, interrupted = false,
            rows = last.rows.map { if (it.state == ReceiveState.CANCELLED || it.state == ReceiveState.FAILED)
                ReceiveTask(it.entry) else it })
        launchWork(offer, entries, replan)
    }

    @Synchronized fun cancel() {
        val running = job ?: return
        mutable.update { it.copy(cancelling = true) }
        running.cancel()
    }

    @Synchronized fun invalidate() {
        if (state.value.offer == null) return
        // Preserve completed receipts while the session is open, but discard retry authority now.
        selected = emptyList()
        mutable.update { it.copy(offer = null) }
        cancel()
    }

    private fun launchWork(offer: IncomingFileOffer, entries: List<Entry>, replan: Boolean) {
        val destinationBatch = batch
        val allowed = { state.value.offer === offer && valid(offer) }
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                currentCoroutineContext().ensureActive()
                check(allowed())
                val files = if (replan) plan(offer, entries, allowed) else entries
                currentCoroutineContext().ensureActive()
                check(allowed())
                if (replan) mutable.update { s -> s.copy(rows = files.map { ReceiveTask(it) }, planning = false) }
                for ((index, entry) in files.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    check(allowed())
                    // On retry the new worklist may be sparse within the list of all receipts.
                    val row = if (replan) index else state.value.rows.indexOfFirst { it.entry == entry }
                    fun change(f: (ReceiveTask) -> ReceiveTask) = mutable.update { s ->
                        s.copy(rows = s.rows.toMutableList().apply { this[row] = f(this[row]) })
                    }
                    change { it.copy(state = ReceiveState.RUNNING) }
                    var lastProgress = 0L
                    try {
                        save(offer, entry, destinationBatch, allowed, { bytes ->
                            val now = System.nanoTime()
                            if (bytes == entry.size || now - lastProgress >= 180_000_000L) {
                                lastProgress = now
                                change { it.copy(transferred = bytes) }
                            }
                        }, { path ->
                            change { it.copy(state = ReceiveState.SAVED, transferred = entry.size, destination = path) }
                        })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (!allowed()) break
                        change { if (it.state == ReceiveState.SAVED) it else it.copy(state = ReceiveState.FAILED) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (allowed()) mutable.update { it.copy(planFailed = true) }
            }
        }
        job = next
        // This also runs if scope or job is cancelled before the coroutine body starts.
        next.invokeOnCompletion { cause -> synchronized(this) {
            if (job === next) {
                mutable.update { s -> s.copy(busy = false, planning = false, cancelling = false,
                    interrupted = cause is CancellationException && s.rows.isEmpty(),
                    rows = s.rows.map { if (it.state == ReceiveState.QUEUED || it.state == ReceiveState.RUNNING)
                        it.copy(state = ReceiveState.CANCELLED) else it })
                }
                job = null
            }
        } }
        next.start()
    }
}
