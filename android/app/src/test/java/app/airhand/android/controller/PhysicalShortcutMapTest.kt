package app.airhand.android.controller

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class PhysicalShortcutMapTest {
    @Test fun winAliasesOnlyUseRecognizedKeyboardScanCodes() {
        assertEquals("MetaLeft", KeyMap.physicalCode(KeyEvent.KEYCODE_HOME, 125, true))
        assertEquals("MetaRight", KeyMap.physicalCode(KeyEvent.KEYCODE_APP_SWITCH, 126, true))
        assertEquals("MetaLeft", KeyMap.physicalCode(KeyEvent.KEYCODE_UNKNOWN, 125, true))
        assertNull(KeyMap.physicalCode(KeyEvent.KEYCODE_HOME, 125, false))
        assertNull(KeyMap.physicalCode(KeyEvent.KEYCODE_HOME, 102, true))
        assertNull(KeyMap.physicalCode(KeyEvent.KEYCODE_APP_SWITCH, 0, true))
        assertEquals("Home", KeyMap.physicalCode(KeyEvent.KEYCODE_MOVE_HOME, 102, true))
        assertEquals("AltLeft", KeyMap.physicalCode(KeyEvent.KEYCODE_ALT_LEFT, 56, true))
        assertEquals("MetaRight", KeyMap.physicalCode(KeyEvent.KEYCODE_META_RIGHT, 0, true))
        assertEquals("Tab", KeyMap.physicalCode(KeyEvent.KEYCODE_TAB, 15, true))
    }
}
