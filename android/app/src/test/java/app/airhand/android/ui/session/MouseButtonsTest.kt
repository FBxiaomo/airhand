package app.airhand.android.ui.session

import android.view.MotionEvent
import app.airhand.android.controller.Input
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MouseButtonsTest {
    @Test
    fun rightMiddleAndSideButtonsWorkWithoutTouchEvents() {
        val tracker = MouseButtons()
        listOf(
            MotionEvent.BUTTON_SECONDARY to Input.RIGHT,
            MotionEvent.BUTTON_TERTIARY to Input.MIDDLE,
            MotionEvent.BUTTON_BACK to Input.BACK,
            MotionEvent.BUTTON_FORWARD to Input.FORWARD,
        ).forEach { (bit, name) ->
            assertEquals(listOf(MouseButtons.Edge(name, true)), tracker.update(MotionEvent.ACTION_BUTTON_PRESS, 0, bit))
            assertEquals(listOf(MouseButtons.Edge(name, false)), tracker.update(MotionEvent.ACTION_BUTTON_RELEASE, bit, bit))
        }
    }

    @Test
    fun touchAndGenericPathsDoNotDuplicatePrimaryEdges() {
        val tracker = MouseButtons()
        val bit = MotionEvent.BUTTON_PRIMARY
        assertEquals(listOf(MouseButtons.Edge(Input.LEFT, true)), tracker.update(MotionEvent.ACTION_DOWN, bit))
        assertTrue(tracker.update(MotionEvent.ACTION_BUTTON_PRESS, bit, bit).isEmpty())
        assertTrue(tracker.update(MotionEvent.ACTION_MOVE, bit).isEmpty())
        assertEquals(listOf(MouseButtons.Edge(Input.LEFT, false)), tracker.update(MotionEvent.ACTION_BUTTON_RELEASE, 0, bit))
        assertTrue(tracker.update(MotionEvent.ACTION_UP, 0).isEmpty())
    }

    @Test
    fun releasingOneButtonKeepsOtherButtonHeld() {
        val tracker = MouseButtons()
        val left = MotionEvent.BUTTON_PRIMARY
        val right = MotionEvent.BUTTON_SECONDARY
        tracker.update(MotionEvent.ACTION_DOWN, left)
        assertEquals(listOf(MouseButtons.Edge(Input.RIGHT, true)), tracker.update(MotionEvent.ACTION_BUTTON_PRESS, left or right, right))
        assertEquals(listOf(MouseButtons.Edge(Input.RIGHT, false)), tracker.update(MotionEvent.ACTION_BUTTON_RELEASE, left, right))
        assertTrue(tracker.pressed)
        assertEquals(listOf(MouseButtons.Edge(Input.LEFT, false)), tracker.release())
        assertFalse(tracker.pressed)
        assertTrue(tracker.release().isEmpty())
    }

    @Test
    fun cancelReleasesAllHeldButtonsOnce() {
        val tracker = MouseButtons()
        val mask = MotionEvent.BUTTON_PRIMARY or MotionEvent.BUTTON_SECONDARY
        tracker.update(MotionEvent.ACTION_MOVE, mask)
        assertEquals(
            listOf(MouseButtons.Edge(Input.LEFT, false), MouseButtons.Edge(Input.RIGHT, false)),
            tracker.update(MotionEvent.ACTION_CANCEL, mask),
        )
        assertFalse(tracker.pressed)
        assertTrue(tracker.release().isEmpty())
    }

    @Test
    fun pointerUpCanKeepSideButtonHeld() {
        val tracker = MouseButtons()
        val left = MotionEvent.BUTTON_PRIMARY
        val back = MotionEvent.BUTTON_BACK
        tracker.update(MotionEvent.ACTION_DOWN, left or back)
        assertEquals(listOf(MouseButtons.Edge(Input.LEFT, false)), tracker.update(MotionEvent.ACTION_UP, back))
        assertTrue(tracker.pressed)
        assertEquals(listOf(MouseButtons.Edge(Input.BACK, false)), tracker.update(MotionEvent.ACTION_BUTTON_RELEASE, 0, back))
        assertFalse(tracker.pressed)
    }
}
