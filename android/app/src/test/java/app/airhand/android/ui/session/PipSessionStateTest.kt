package app.airhand.android.ui.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipSessionStateTest {
    @Test
    fun explicitRequestClosesInputBeforeSystemTransition() {
        val state = PipSessionState()
        assertFalse(state.compact)
        assertTrue(state.begin())
        assertTrue(state.compact)
        assertFalse(state.begin())
        state.restoreIfExpanded(resumed = true, focused = true, inPip = false)
        assertTrue(state.compact)
        state.modeChanged(true)
        assertTrue(state.compact)
    }

    @Test
    fun rejectedSystemRequestRestoresFullscreenStateWithoutDisconnecting() {
        val state = PipSessionState()
        state.begin()
        state.rejected()
        assertFalse(state.compact)
        assertFalse(state.disconnectOnStop())
    }

    @Test
    fun expandingRestoresInputOnlyWithFullscreenResumeAndFocus() {
        val state = PipSessionState()
        state.begin()
        state.modeChanged(true)
        state.restoreIfExpanded(resumed = true, focused = true, inPip = true)
        assertTrue(state.compact)
        // Even if the reported OS property changes early, do not unlock before
        // the exit callback confirms that the window is leaving PiP.
        state.restoreIfExpanded(resumed = true, focused = true, inPip = false)
        assertTrue(state.compact)
        state.modeChanged(false)
        state.restoreIfExpanded(resumed = false, focused = true, inPip = false)
        assertTrue(state.compact)
        state.restoreIfExpanded(resumed = true, focused = false, inPip = false)
        assertTrue(state.compact)
        state.restoreIfExpanded(resumed = true, focused = true, inPip = false)
        assertFalse(state.compact)
        assertFalse(state.disconnectOnStop())
    }

    @Test
    fun closingPipAndInterruptedEntryDisconnectInsteadOfHidingASession() {
        val state = PipSessionState()
        assertFalse(state.disconnectOnStop())
        state.begin()
        assertTrue(state.disconnectOnStop())
        state.modeChanged(true)
        assertTrue(state.disconnectOnStop())
        state.modeChanged(false)
        assertTrue(state.disconnectOnStop())
    }

    @Test
    fun pictureRatiosCoverLandscapePortraitAndExtremeDisplays() {
        assertEquals(1778 to 1000, pipRatio(1920, 1080))
        assertEquals(563 to 1000, pipRatio(1080, 1920))
        assertEquals(2380 to 1000, pipRatio(5120, 1080))
        assertEquals(420 to 1000, pipRatio(100, 2000))
        assertEquals(1778 to 1000, pipRatio(0, 0))
    }
}
