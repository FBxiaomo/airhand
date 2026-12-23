package app.airhand.android.controller

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionFrameInputTest {
    @Test fun mixedBatchCannotSmuggleAPressBeforeVideo() {
        val up = Input.key("AltLeft", false)
        val release = Input.releaseAll()
        val mixed = listOf(up, Input.move(1f, 1f), Input.key("Tab", true), Input.text("x"), release)
        assertEquals(listOf(up, release), mixed.filter(::isInputRelease))
        assertFalse(isInputRelease(JSONObject().put("type", "key")))
        assertFalse(isInputRelease(Input.touch(0, Input.DOWN, 0f, 0f)))
        assertTrue(isInputRelease(Input.touch(0, Input.CANCEL, 0f, 0f)))
        assertTrue(isInputRelease(Input.button(Input.LEFT, false)))
        assertTrue(isInputRelease(Input.gamepadRemoved(0)))
        assertFalse(isInputRelease(JSONObject().put("type", "gamepad")))
    }
}
