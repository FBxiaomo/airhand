package app.airhand.android.ui.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeConnectionPolicyTest {
    @Test fun firstConnectionCanWaitForOfflinePeer() {
        assertEquals(ScreenStart.START, screenStart(false, false, false))
    }

    @Test fun consentBeforeReplacingEvenWhenPresenceIsUnknown() {
        for (presence in listOf(true, null))
            assertEquals(ScreenStart.CONFIRM_REPLACEMENT, screenStart(true, true, presence))
    }

    @Test fun offlineOrLostRelayNeverEvictsCurrentConnection() {
        assertEquals(ScreenStart.KEEP_CURRENT, screenStart(true, true, false))
        assertEquals(ScreenStart.KEEP_CURRENT, screenStart(true, false, true))
        assertEquals(ScreenStart.KEEP_CURRENT, screenStart(true, false, null))
    }

    @Test fun noSecretSharedByDefaultOrAfterRotationOrLockout() {
        assertNull(sharedTemporaryCode(false, "111111", "111111"))
        assertNull(sharedTemporaryCode(true, "111111", "222222"))
        assertNull(sharedTemporaryCode(true, "111111", null))
        assertNull(sharedTemporaryCode(true, null, "222222"))
        assertEquals("111111", sharedTemporaryCode(true, "111111", "111111"))
    }
}
