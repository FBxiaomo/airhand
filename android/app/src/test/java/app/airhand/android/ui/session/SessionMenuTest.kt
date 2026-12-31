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
