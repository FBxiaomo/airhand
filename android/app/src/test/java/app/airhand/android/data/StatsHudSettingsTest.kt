package app.airhand.android.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StatsHudSettingsTest {
    @Test fun oldOverlayKeepsOriginalFullStyle() {
        for (shown in listOf(true, false)) {
            val old = Settings.parse(JSONObject().put("showStats", shown))
            assertEquals(shown, old.showStats)
            assertFalse(old.compactStats)
        }
    }

    @Test fun overlayVisibilityAndStyleRoundTripIndependently() {
        for (visible in listOf(true, false)) for (compact in listOf(true, false)) {
            val saved = Settings(showStats = visible, compactStats = compact)
            val read = Settings.parse(saved.toJson())
            assertEquals(visible, read.showStats)
            assertEquals(compact, read.compactStats)
        }
    }
}
