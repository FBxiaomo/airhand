package app.airhand.android.controller

import app.airhand.android.core.ClipFiles.Entry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SessionReceiveQueueTest {
    private val a = Entry(listOf("a.txt"), "file", 8, 0)
    private val b = Entry(listOf("b.txt"), "file", 8, 0)
    private fun offer() = IncomingFileOffer(1, FileOfferBinding.Target(1, 2), listOf(a, b))
    private suspend fun idle(queue: SessionReceiveQueue) = withTimeout(2_000) { queue.state.first { !it.busy } }

    @Test fun changingObserversDoesNotCancelOrRestartWork() = runBlocking {
        val o = offer()
        val gate = CompletableDeferred<Unit>()
        var saves = 0
        val q = SessionReceiveQueue(this, { it === o }, { _, entries, _ -> entries }, { "batch" }) {
            _, _, _, _, progress, done ->
            saves++
            progress(4)
            gate.await()
            done("Downloads/a.txt")
        }
        q.start(o, listOf(a))
        // first() takes a snapshot and then unsubscribes, like leaving the file page.
        val whileOpen = withTimeout(2_000) { q.state.first { it.rows.firstOrNull()?.transferred == 4L } }
        assertTrue(whileOpen.busy)
        gate.complete(Unit)
        assertEquals("Downloads/a.txt", idle(q).rows.single().destination)
        assertEquals(1, saves)
    }

    @Test fun sameNativeIdsOnReplacementNeverReuseOldAuthority() = runBlocking {
        val first = offer()
        val next = offer()
        var active = first
        val gate = CompletableDeferred<Unit>()
        var committed = 0
        val q = SessionReceiveQueue(this, { it === active }, { _, entries, _ -> entries }, { "batch" }) {
            _, _, _, valid, _, done -> gate.await(); check(valid()); done("saved"); committed++
        }
        q.start(first, listOf(a))
        withTimeout(2_000) { q.state.first { it.rows.firstOrNull()?.state == ReceiveState.RUNNING } }
        active = next
        q.invalidate()
        assertEquals(ReceiveState.CANCELLED, idle(q).rows.single().state)
        q.retry(first); q.retry(next); q.start(first, listOf(a))
        gate.complete(Unit)
        assertFalse(q.state.value.busy)
        assertFalse(q.state.value.canRetry)
        assertEquals(0, committed)
        q.start(next, listOf(b))
        assertEquals(ReceiveState.SAVED, idle(q).rows.single().state)
        assertEquals(1, committed)
    }

    @Test fun canCancelVisibleProgressAfterLeavingTheFilePage() = runBlocking {
        val o = offer()
        val gate = CompletableDeferred<Unit>()
        val q = SessionReceiveQueue(this, { it === o }, { _, entries, _ -> entries }, { "batch" }) {
            _, entry, _, _, progress, done ->
            if (entry == a) {
                done("Downloads/a.txt")
            } else {
                progress(4)
                gate.await()
                done("Downloads/b.txt")
            }
        }
        q.start(o, listOf(a, b))
        val active = withTimeout(2_000) { q.state.first { it.rows.lastOrNull()?.transferred == 4L } }
        assertTrue(active.busy)
        assertEquals(0.5f, active.rows.last().progress)

        q.cancel()
        val stopped = idle(q)
        assertEquals(listOf(ReceiveState.SAVED, ReceiveState.CANCELLED), stopped.rows.map { it.state })
        assertEquals("Downloads/a.txt", stopped.rows.first().destination)
        assertTrue(stopped.canRetry)
    }

    @Test fun retryOnlyReplaysUncommittedFilesIntoSameBatch() = runBlocking {
        val o = offer()
        val seen = mutableListOf<Pair<Entry, String>>()
        var plans = 0
        var batches = 0
        val q = SessionReceiveQueue(this, { it === o }, { _, entries, _ -> plans++; entries }, { "batch-${++batches}" }) {
            _, entry, batch, _, _, done ->
            seen += entry to batch
            if (entry == b && seen.size == 2) error("no space")
            done(entry.name)
        }
        q.start(o, listOf(a, b))
        assertEquals(listOf(ReceiveState.SAVED, ReceiveState.FAILED), idle(q).rows.map { it.state })
        q.retry(o)
        assertTrue(idle(q).rows.all { it.state == ReceiveState.SAVED })
        assertEquals(listOf(a, b, b), seen.map { it.first })
        assertEquals(1, seen.map { it.second }.distinct().size)
        assertEquals(1, plans)
    }

    @Test fun planFailureExplicitlyRetriesOriginalSelection() = runBlocking {
        val o = offer()
        var plans = 0
        val q = SessionReceiveQueue(this, { it === o }, { _, entries, _ ->
            if (++plans == 1) error("cannot list offered folder"); entries
        }, { "batch" }) { _, entry, _, _, _, done -> done(entry.name) }
        q.start(o, listOf(a))
        assertTrue(idle(q).planFailed)
        q.retry(o)
        assertEquals(ReceiveState.SAVED, idle(q).rows.single().state)
        assertEquals(2, plans)
    }

    @Test fun endingOwnerScopeCancelsEvenWithoutAVisibleFilePage() = runBlocking {
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gate = CompletableDeferred<Unit>()
        val o = offer()
        var published = false
        val q = SessionReceiveQueue(owner, { it === o }, { _, entries, _ -> entries }, { "batch" }) {
            _, _, _, _, _, _ -> gate.await(); published = true
        }
        q.start(o, listOf(a))
        owner.cancel()
        assertEquals(ReceiveState.CANCELLED, idle(q).rows.single().state)
        assertFalse(published)
    }
}
