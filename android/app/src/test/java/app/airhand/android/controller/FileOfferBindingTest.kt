package app.airhand.android.controller

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileOfferBindingTest {
    @Test fun noConnectionOrNoControlCannotCapture() {
        val b = FileOfferBinding()
        assertNull(b.capture { true })
        b.connected(7L, 1)
        assertNull(b.capture { false })
        assertNotNull(b.capture { true })
    }

    @Test fun disconnectAndReconnectInvalidateEvenReusedNativeIds() {
        val b = FileOfferBinding()
        b.connected(7L, 1)
        val selected = b.capture { true }!!
        b.disconnected()
        assertFalse(b.accepts(selected) { true })
        b.connected(7L, 1)
        assertFalse(b.accepts(selected) { true })
        assertTrue(b.accepts(b.capture { true }!!) { true })
    }

    @Test fun differentSessionCannotAcceptOriginalSelection() {
        val a = FileOfferBinding()
        val b = FileOfferBinding()
        a.connected(7L, 1)
        val selected = a.capture { true }!!
        b.connected(7L, 2)
        assertFalse(b.accepts(selected) { true })
    }

    @Test fun finalEligibilityCheckRejectsViewOnlyOrInactiveTarget() {
        val b = FileOfferBinding()
        b.connected(7L, 1)
        val selected = b.capture { true }!!
        assertFalse(b.accepts(selected) { false })
        assertTrue(b.accepts(selected) { it.handle == 7L && it.sid == 1 })
        assertFalse(b.accepts(selected) { it.sid == 2 })
    }

    @Test fun connectionReplacementDuringValidationCannotCaptureOrAccept() {
        val b = FileOfferBinding()
        b.connected(7L, 1)
        val selected = b.capture { true }!!
        assertFalse(b.accepts(selected) {
            b.disconnected()
            b.connected(7L, 2)
            true
        })
        assertNull(b.capture {
            b.disconnected()
            true
        })
    }
}
