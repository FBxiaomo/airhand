package app.airhand.android.ui.session

import app.airhand.android.controller.RemoteSession.Mode
import app.airhand.android.core.OsKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionDisplayAccessTest {
    @Test fun singleDisplayHostsWithAdvancedToolsHaveASecondaryPage() {
        for (mode in listOf(Mode.CONTROL, Mode.EXTENSION)) {
            val tabs = sessionPages(mode, OsKind.WINDOWS, 1, false, displayTools = true)
            assertTrue(SessionPage.DISPLAYS in tabs.getValue(SessionTab.MEDIA))
            assertEquals(listOf(SessionPage.QUICK), tabs[SessionTab.QUICK])
        }
    }

    @Test fun staleDisplayCapabilitiesCannotExposeControlsInViewOnly() {
        val single = sessionPages(Mode.VIEW_ONLY, OsKind.WINDOWS, 1, false, displayTools = true)
        assertFalse(SessionPage.DISPLAYS in single.getValue(SessionTab.MEDIA))
        val multiple = sessionPages(Mode.VIEW_ONLY, OsKind.WINDOWS, 2, false, displayTools = true)
        assertTrue(SessionPage.DISPLAYS in multiple.getValue(SessionTab.MEDIA))
        assertFalse(SessionTab.INPUT in multiple)
    }
}
