package app.airhand.android.ui.session

import app.airhand.android.controller.RemoteSession.Mode
import app.airhand.android.controller.ReceiveState
import app.airhand.android.controller.ReceiveTask
import app.airhand.android.core.ClipFiles.Entry
import app.airhand.android.core.OsKind
import app.airhand.android.ui.sessionChoiceColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionMenuTest {
    @Test
    fun shortcutsKeepTheirOrderAndLongNamesUseTheWholeRow() {
        val system = listOf(96, 118, 70, 107, 140, 83, 116, 180)
        assertEquals(listOf(0..1, 2..3, 4..5, 6..6, 7..7), shortcutRows(system, 146))
        assertEquals(listOf(0..0, 1..1, 2..3, 4..4), shortcutRows(listOf(72, 170, 140, 82, 85), 140))
        assertTrue(shortcutRows(emptyList(), 100).isEmpty())
        for (width in listOf(0, 80, 110, 175, 200)) {
            val rows = shortcutRows(system, width)
            assertEquals(system.indices.toList(), rows.flatten())
            assertTrue(rows.all { it.count() == 1 || it.count() == 2 && it.all { key -> system[key] <= width } })
        }
    }

    @Test
    fun avoidHalfButtonsAtTheFirstFoldWhileRetainingAnUnboundedScrollRange() {
        assertEquals(232, sessionRowTop(232, 56, 288, 72))
        assertEquals(288, sessionRowTop(240, 56, 288, 72))
        assertEquals(288, sessionRowTop(287, 56, 288, 72))
        assertEquals(0, sessionRowTop(0, 400, 288, 72))
        assertEquals(210, sessionRowTop(210, 164, 288, 72))
        assertEquals(296, sessionRowTop(296, 56, 288, 72))
        assertEquals(242, sessionRowTop(242, 600, 288, 72))
    }

    @Test
    fun scrollingToTheEndCanClearASliverWithoutLeavingALargeGap() {
        val tops = intArrayOf(0, 48, 112, 168)
        assertEquals(9, sessionEndSpace(tops, 103, 24))
        assertEquals(0, sessionEndSpace(tops, 112, 24))
        assertEquals(0, sessionEndSpace(tops, 62, 24))
        assertEquals(0, sessionEndSpace(tops, -1, 24))
        assertEquals(0, sessionEndSpace(tops, 192, 24))
    }

    @Test
    fun balanceQualityAndCodecChoicesWithoutShrinkingLabels() {
        assertEquals(5, sessionChoiceColumns(5, 5))
        assertEquals(3, sessionChoiceColumns(5, 4))
        assertEquals(2, sessionChoiceColumns(4, 3))
        assertEquals(1, sessionChoiceColumns(3, 0))
    }

    @Test
    fun activeFileRemainsVisibleBeyondTwentyFailuresAndAllReceiptsAreReachable() {
        val tasks = (0..42).map { index ->
            val state = when {
                index < 20 -> ReceiveState.FAILED
                index == 20 -> ReceiveState.RUNNING
                else -> ReceiveState.QUEUED
            }
            ReceiveTask(Entry(listOf("file-$index.txt"), "file", 8, 0), state)
        }
        val pages = (0..8).map { receiveTaskPage(tasks, it) }
        assertTrue(pages.all { it.first() == tasks[20] && it.count { row -> row == tasks[20] } == 1 })
        assertEquals(tasks.toSet(), pages.flatten().toSet())
        assertEquals(pages.last(), receiveTaskPage(tasks, 50))
        assertTrue(receiveTaskPage(emptyList(), 0).isEmpty())
        val saved = tasks.map { it.copy(state = ReceiveState.SAVED) }
        assertEquals(saved, (0..8).flatMap { receiveTaskPage(saved, it) })
    }

    @Test
    fun viewerHasNoInputTabsEvenIfHostSupportsGamepads() {
        val tabs = sessionPages(Mode.VIEW_ONLY, OsKind.WINDOWS, displays = 2, gamepads = true)
        assertEquals(listOf(SessionTab.QUICK, SessionTab.MEDIA), tabs.keys.toList())
        assertEquals(listOf(SessionPage.VIDEO, SessionPage.AUDIO, SessionPage.DISPLAYS), tabs[SessionTab.MEDIA])
    }

    @Test
    fun extendDisplayAndSingleScreenOmitTheDisplayPicker() {
        for ((mode, count) in listOf(Mode.CONTROL to 1, Mode.EXTENSION to 2)) {
            val tabs = sessionPages(mode, OsKind.MAC, count, gamepads = false)
            assertEquals(listOf(SessionPage.VIDEO, SessionPage.AUDIO), tabs[SessionTab.MEDIA])
            assertEquals(listOf(SessionPage.GAME), tabs[SessionTab.GAME])
        }
    }

    @Test
    fun phoneHasNavigationKeysInsteadOfGameControls() {
        for (os in listOf(OsKind.ANDROID, OsKind.IOS)) {
            val tabs = sessionPages(Mode.CONTROL, os, displays = 1, gamepads = true)
            assertFalse(SessionTab.GAME in tabs)
            assertEquals(listOf(SessionPage.NAVIGATION), tabs[SessionTab.KEYS])
            assertEquals(listOf(SessionPage.MOUSE_TOUCH, SessionPage.KEYBOARD, SessionPage.CLIPBOARD), tabs[SessionTab.INPUT])
        }
        val desktop = sessionPages(Mode.CONTROL, OsKind.WINDOWS, displays = 2, gamepads = true)
        assertFalse(SessionTab.KEYS in desktop)
        assertEquals(listOf(SessionPage.GAME, SessionPage.GAMEPADS), desktop[SessionTab.GAME])
        assertEquals(listOf(SessionPage.FILES), desktop[SessionTab.FILES])
        assertFalse(SessionTab.FILES in sessionPages(Mode.TV, OsKind.WINDOWS, 1, false))
        assertTrue(SessionTab.HELP in desktop)
    }
}
