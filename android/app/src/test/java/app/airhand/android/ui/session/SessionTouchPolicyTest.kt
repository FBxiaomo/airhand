package app.airhand.android.ui.session

import app.airhand.android.core.OsKind
import app.airhand.android.data.TouchMode
import org.junit.Assert.*
import org.junit.Test

class SessionTouchPolicyTest {
    @Test fun tabletRequiresWindowsExtensionAndAdvertisedTouch() {
        assertTrue(isNativeTablet(true, OsKind.WINDOWS, true))
        assertFalse(isNativeTablet(true, OsKind.WINDOWS, false))
        assertFalse(isNativeTablet(false, OsKind.WINDOWS, true))
        for (other in OsKind.entries.filter { it != OsKind.WINDOWS }) {
            assertFalse(isNativeTablet(true, other, true))
        }
    }

    @Test fun nativeTabletDefaultsToDirectTouchEvenWithTrackpadPreference() {
        for (setting in TouchMode.entries) {
            val mode = initialMode(setting, OsKind.WINDOWS, true)
            assertEquals(UiMode.TOUCH, mode)
            assertEquals(Gestures.Mode.MULTITOUCH, gestureMode(mode, OsKind.WINDOWS, true))
        }
        assertEquals(Gestures.Mode.TRACKPAD, gestureMode(UiMode.TRACKPAD, OsKind.WINDOWS, true))
    }

    @Test fun unsupportedAndNormalDesktopSessionsRetainPriorMouseBehavior() {
        for (os in listOf(OsKind.WINDOWS, OsKind.MAC, OsKind.LINUX)) {
            assertEquals(UiMode.TRACKPAD, initialMode(TouchMode.AUTO, os, false))
            assertEquals(UiMode.TRACKPAD, initialMode(TouchMode.TRACKPAD, os, false))
            assertEquals(Gestures.Mode.TOUCH, gestureMode(initialMode(TouchMode.TOUCH, os, false), os, false))
        }
    }

    @Test fun regularMobileRemoteRetainsDirectPassThrough() {
        for (os in listOf(OsKind.ANDROID, OsKind.IOS)) {
            val mode = initialMode(TouchMode.AUTO, os, false)
            assertEquals(Gestures.Mode.PASSTHROUGH, gestureMode(mode, os, false))
            assertEquals(Gestures.Mode.MULTITOUCH, gestureMode(mode, os, true))
        }
    }
}
