package app.airhand.android.data

import app.airhand.android.core.OsKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutProfilesTest {
    private val windows = OsKind.WINDOWS
    private val mac = OsKind.MAC

    @Test fun legacySystemShortcutsSurviveMigrationAndRestart() {
        val item = SavedShortcut("custom:test", "Find", listOf("ControlLeft", "KeyF"))
        val legacy = JSONObject().put(windows.wire, JSONArray(listOf(item.toJson())))
        val parsed = ShortcutState.parse(legacy)
        assertEquals(ShortcutProfile.SYSTEM, parsed.profile(windows))
        assertEquals(item, parsed.list(windows).first())
        val roundTrip = ShortcutState.parse(JSONObject(parsed.toJson().toString()))
        assertEquals(parsed.list(windows), roundTrip.list(windows))
    }

    @Test fun distinctProfilesAndRemoteOperatingSystemsDoNotOverwriteEachOther() {
        val custom = SavedShortcut("custom:save", "My save", listOf("ControlLeft", "KeyS"))
        val originalSystem = ShortcutState().list(windows)
        val state = ShortcutState()
            .select(windows, ShortcutProfile.WORK)
            .save(windows, ShortcutProfile.WORK, listOf(custom))
            .select(mac, ShortcutProfile.CODING)
        val loaded = ShortcutState.parse(JSONObject(state.toJson().toString()))
        assertEquals(ShortcutProfile.WORK, loaded.profile(windows))
        assertEquals(ShortcutProfile.CODING, loaded.profile(mac))
        assertEquals(listOf(custom), loaded.list(windows))
        assertEquals(originalSystem, loaded.list(windows, ShortcutProfile.SYSTEM))
        assertTrue(loaded.list(mac).any { it.codes == listOf("MetaLeft", "ShiftLeft", "KeyP") })
        assertEquals(ShortcutProfiles.list(windows, ShortcutProfile.CODING, null), loaded.list(windows, ShortcutProfile.CODING))
    }

    @Test fun emptyEditedProfileRemainsEmptyUntilExplicitReset() {
        val state = ShortcutState()
            .select(windows, ShortcutProfile.GAME)
            .save(windows, ShortcutProfile.GAME, emptyList())
        val loaded = ShortcutState.parse(JSONObject(state.toJson().toString()))
        assertTrue(loaded.list(windows).isEmpty())
        val reset = loaded.reset(windows, ShortcutProfile.GAME)
        assertEquals(ShortcutProfile.GAME, reset.profile(windows))
        assertEquals(ShortcutProfiles.presets(windows, ShortcutProfile.GAME).map(ShortcutPreset::saved), reset.list(windows))
    }

    @Test fun resettingOneProfileKeepsAllOtherEditsAndSelections() {
        val saved = SavedShortcut("custom:escape", "Escape", listOf("Escape"))
        val state = ShortcutState()
            .select(windows, ShortcutProfile.CODING)
            .save(windows, ShortcutProfile.CODING, listOf(saved))
            .save(windows, ShortcutProfile.WORK, emptyList())
            .save(mac, ShortcutProfile.CODING, emptyList())
        val reset = state.reset(windows, ShortcutProfile.WORK)
        assertEquals(listOf(saved), reset.list(windows))
        assertTrue(reset.list(mac, ShortcutProfile.CODING).isEmpty())
        assertEquals(ShortcutProfile.CODING, reset.profile(windows))
        assertTrue(reset.list(windows, ShortcutProfile.WORK).isNotEmpty())
    }

    @Test fun allPresetCodesAreSupportedUniqueAndOrdered() {
        for (os in listOf(windows, mac, OsKind.LINUX)) {
            for (profile in ShortcutProfile.entries) {
                val presets = ShortcutProfiles.presets(os, profile)
                assertTrue(presets.isNotEmpty())
                assertEquals(presets.size, presets.map { it.id }.distinct().size)
                presets.forEach {
                    assertTrue(SavedShortcut.validCodes(it.codes))
                    assertEquals(SavedShortcut.ordered(it.codes), it.codes)
                }
            }
        }
        assertTrue(ShortcutProfiles.presets(OsKind.ANDROID, ShortcutProfile.WORK).isEmpty())
    }

    @Test fun malformedProfilesDoNotCorruptValidLegacyLists() {
        val valid = SavedShortcut("custom:v", "Valid", listOf("KeyV"))
        val json = JSONObject().put(windows.wire, JSONArray(listOf(valid.toJson()))).put(
            "_profiles_v1", JSONObject().put(windows.wire,
                JSONObject().put("active", "future").put("layouts",
                    JSONObject().put("work", "bad").put("future", JSONArray()))))
        val loaded = ShortcutState.parse(json)
        assertEquals(ShortcutProfile.SYSTEM, loaded.profile(windows))
        assertEquals(valid, loaded.list(windows).first())
        assertTrue(loaded.list(windows, ShortcutProfile.WORK).isNotEmpty())
    }

    @Test fun rejectUnknownDuplicateAndNonKeyboardCodes() {
        assertFalse(SavedShortcut.validCodes(listOf("MadeUp")))
        assertFalse(SavedShortcut.validCodes(listOf("KeyA", "KeyA")))
        assertFalse(SavedShortcut.validCodes(listOf("mouse:left")))
        val bad = JSONObject().put("id", "custom:b").put("codes", JSONArray(listOf("KeyA", "KeyA")))
        assertNull(SavedShortcut.parse(bad))
        val valid = JSONObject().put("id", "custom:v").put("codes", JSONArray(listOf("KeyA", "ShiftLeft")))
        assertEquals(listOf("ShiftLeft", "KeyA"), SavedShortcut.parse(valid)?.codes)
    }
}
