package app.airhand.android.ui.session

import org.junit.Assert.*
import org.junit.Test

class TouchSequenceTest {
    private val remote = TouchOwner.REMOTE
    private val local = TouchOwner.VIEWPORT

    @Test fun downBeforeFirstFrameCannotBecomeClick() {
        val gate = TouchSequence()
        assertNull(gate.accept(true, false, null, 0))
        assertNull(gate.accept(false, true, remote, 0))
        assertEquals(remote, gate.accept(true, false, remote, 0))
        assertEquals(remote, gate.accept(false, true, remote, 0))
    }

    @Test fun focusEpochAndPipInvalidateEveryRemainingPointer() {
        val gate = TouchSequence()
        gate.accept(true, false, remote, 2)
        gate.cancel() // loss of focus or rotation
        assertNull(gate.accept(false, true, remote, 2))
        gate.accept(true, false, remote, 2)
        assertNull(gate.accept(false, false, remote, 3)) // decoder reset between samples
        assertNull(gate.accept(false, true, remote, 3))
        gate.accept(true, false, remote, 3)
        assertNull(gate.accept(false, false, null, 4)) // PiP
        assertNull(gate.accept(false, true, remote, 5))
    }

    @Test fun viewOnlyDoesNotPromoteExistingTouchToRemote() {
        val gate = TouchSequence()
        assertEquals(local, gate.accept(true, false, local, 1))
        assertNull(gate.accept(false, true, remote, 1))
        assertEquals(remote, gate.accept(true, false, remote, 1))
        assertNull(gate.accept(false, true, local, 1))
    }

    @Test fun pinchPanRebasesWhenSecondFingerLifts() {
        val scale = mutableListOf<Float>()
        val moves = mutableListOf<Pair<Float, Float>>()
        val vp = LocalViewport({ k, _, _ -> scale.add(k) }, { x, y -> moves.add(x to y) })
        vp.sample(mapOf(0 to (0f to 0f)))
        vp.sample(mapOf(0 to (0f to 0f), 1 to (4f to 0f)))
        vp.sample(mapOf(0 to (1f to 2f), 1 to (9f to 2f)))
        vp.sample(mapOf(1 to (9f to 2f)))
        vp.sample(mapOf(1 to (12f to 3f)))
        vp.reset()
        vp.sample(mapOf(1 to (99f to 99f)))
        assertEquals(listOf(2f), scale)
        assertEquals(listOf(3f to 2f, 3f to 1f), moves)
    }
}
