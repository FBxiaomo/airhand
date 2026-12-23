package app.airhand.android.host

import org.junit.Assert.*
import org.junit.Test

class ShortcutKeyCaptureTest {
    private val capture = ShortcutKeyCapture()
    private val win = ShortcutKeyCapture.Id(1, 125, 117)
    private val alt = ShortcutKeyCapture.Id(1, 56, 57)
    private val tab = ShortcutKeyCapture.Id(1, 15, 61)
    private val letter = ShortcutKeyCapture.Id(1, 30, 29)
    private val sent = mutableListOf<Pair<ShortcutKeyCapture.Id, Boolean>>()

    private fun send(id: ShortcutKeyCapture.Id, down: Boolean, shortcut: Boolean = false,
                     modifier: Boolean = false, repeat: Int = 0, active: Boolean = true,
                     accepts: Boolean = true): Boolean =
        capture.key(id, down, repeat, shortcut, modifier, active) {
            if (accepts) sent += id to down
            accepts
        }

    @Test fun standaloneWinIsConsumedBothWays() {
        assertTrue(send(win, true, shortcut = true, modifier = true))
        assertTrue(send(win, false)) // UP may no longer contain META
        assertEquals(listOf(win to true, win to false), sent)
    }

    @Test fun altTabAndAutoRepeatRetainOwnership() {
        assertTrue(send(alt, true, shortcut = true, modifier = true))
        assertTrue(send(tab, true)) // also works with missing metaState
        assertTrue(send(tab, true, repeat = 2))
        assertTrue(send(alt, false))
        assertTrue(send(tab, false))
        assertEquals(listOf(alt to true, tab to true, tab to true, alt to false, tab to false), sent)
    }

    @Test fun plainImeInputNeverMovesMidSequence() {
        assertFalse(send(letter, true))
        assertTrue(send(win, true, shortcut = true, modifier = true))
        assertFalse(send(letter, true, shortcut = true, repeat = 1))
        assertFalse(send(letter, false, shortcut = true))
        assertTrue(send(win, false))
        assertEquals(listOf(win to true, win to false), sent)
    }

    @Test fun deniedOrLateDownNeverClaimsUp() {
        assertFalse(send(win, true, shortcut = true, modifier = true, accepts = false))
        assertFalse(send(win, true, shortcut = true, modifier = true, repeat = 1))
        assertFalse(send(win, false))
        assertFalse(send(tab, true, shortcut = true, repeat = 1))
        assertFalse(send(tab, false))
        assertTrue(sent.isEmpty())
    }

    @Test fun retiringSessionDrainsOnlyPreviouslyCapturedKeys() {
        assertTrue(send(win, true, shortcut = true, modifier = true))
        assertTrue(send(tab, true))
        capture.retire()
        assertTrue(capture.hasDrainingKeys)
        assertFalse(send(letter, true, active = false))
        assertTrue(send(win, true, repeat = 1, active = false))
        assertTrue(send(tab, false, active = false))
        // Even when another session gains focus, old release must not reach it.
        assertTrue(send(win, false, active = true))
        assertFalse(capture.hasDrainingKeys)
        assertEquals(listOf(win to true, tab to true), sent)
    }

    @Test fun expiryAndFreshDownCannotKeepInputCapturedForever() {
        assertTrue(send(win, true, shortcut = true, modifier = true))
        capture.retire()
        assertTrue(capture.hasDrainingKeys)
        capture.expireDrain()
        assertFalse(capture.hasDrainingKeys)
        assertFalse(send(win, false, active = false))
        assertTrue(send(win, true, shortcut = true, modifier = true))
        assertTrue(send(win, false))
        capture.clear()
        assertFalse(capture.hasDrainingKeys)
    }

    @Test fun deviceIdentityDoesNotConsumeAnotherKeyboardsRelease() {
        val other = win.copy(device = 2)
        assertTrue(send(win, true, shortcut = true, modifier = true))
        assertFalse(send(other, false))
        assertTrue(send(win, false))
    }
}
