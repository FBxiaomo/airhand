package app.airhand.android.ui.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoViewportTest {
    private val fit = VideoViewport()

    @Test
    fun oneRowReservesOnlyItsOwnHeight() {
        // 48 dp @ 400 dpi, with no software keyboard.
        val row = fit.frame(1080, 2400, 1080, 2400, 120f)
        assertEquals(27f, row.left, 0.01f)
        assertEquals(0f, row.top, 0.01f)
        assertEquals(1026f, row.width, 0.01f)
        assertEquals(2280f, row.height, 0.01f)
    }

    @Test
    fun wideDesktopFitsAboveTheLandscapeKeyboard() {
        val shown = fit.frame(1920, 1080, 2400, 1080, 540f)
        assertEquals(VideoViewport.Frame(720f, 0f, 960f, 540f), shown)
    }

    @Test
    fun usesExistingLetterboxSpaceBeforeReducingTextSize() {
        val before = fit.frame(1600, 900, 1000, 2000, 0f)
        val shown = fit.frame(1600, 900, 1000, 2000, 700f)
        assertEquals(1000f, shown.width, 0.01f)
        assertEquals(562.5f, shown.height, 0.01f)
        assertEquals(before.top - 350f, shown.top, 0.01f)
    }

    @Test
    fun animatedInputKeepsAllFourCornersVisibleAcrossAspectRatios() {
        for ((vw, vh) in listOf(2400 to 1080, 1080 to 2400, 960 to 720)) {
            for ((sw, sh) in listOf(1920 to 1080, 1080 to 2400, 1024 to 768)) {
                var previous = fit.frame(sw, sh, vw, vh, 0f)
                for (inset in 0 until vh step 13) {
                    val f = fit.frame(sw, sh, vw, vh, inset.toFloat())
                    assertTrue(f.width > 0f && f.height > 0f)
                    assertTrue(f.left >= -0.01f && f.top >= -0.01f)
                    assertTrue(f.left + f.width <= vw + 0.01f)
                    assertTrue(f.top + f.height <= vh - inset + 0.01f)
                    assertEquals(sw.toFloat() / sh, f.width / f.height, 0.0001f)
                    assertTrue(f.width <= previous.width + 0.01f)
                    assertTrue(f.top <= previous.top + 0.01f)
                    previous = f
                }
            }
        }
    }

    @Test
    fun keyboardAndResolutionChangesNeverOverwriteManualPan() {
        val zoom = VideoViewport(2f, 0.7f, 0.25f)
        val before = zoom.frame(1920, 1080, 1920, 1080, 0f)
        assertEquals(-1728f, before.left, 0.01f)
        assertEquals(0f, before.top, 0.01f)
        repeat(30) {
            // A temporarily centered horizontal axis should not forget the user's rightward pan.
            val small = zoom.frame(1920, 1080, 1920, 1080, 720f)
            assertEquals(320f, small.left, 0.01f)
            assertEquals(small, zoom.frame(1280, 720, 1920, 1080, 720f))
            assertEquals(before, zoom.frame(1920, 1080, 1920, 1080, 0f))
        }
    }

    @Test
    fun oversizeInsetDuringRotationCannotProduceAnInvertedFrame() {
        val rotating = fit.frame(1080, 2400, 2400, 1080, 1400f)
        assertEquals(1f, rotating.height, 0.001f)
        assertTrue(rotating.width > 0f)
        assertEquals(fit.frame(1080, 2400, 2400, 1080, 0f), fit.frame(1080, 2400, 2400, 1080, -1f))
    }
}
