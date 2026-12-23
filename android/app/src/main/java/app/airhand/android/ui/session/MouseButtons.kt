package app.airhand.android.ui.session

import android.view.MotionEvent
import app.airhand.android.controller.Input

/** Combines generic button edges and touch/captured pointer snapshots without duplicate presses. */
internal class MouseButtons {
    data class Edge(val name: String, val down: Boolean)

    private var mask = 0
    val pressed: Boolean get() = mask != 0

    fun update(action: Int, snapshot: Int, actionButton: Int = 0): List<Edge> = set(when (action) {
        MotionEvent.ACTION_CANCEL -> 0
        MotionEvent.ACTION_BUTTON_PRESS -> snapshot or actionButton
        MotionEvent.ACTION_BUTTON_RELEASE -> snapshot and actionButton.inv()
        else -> snapshot
    })

    fun release(): List<Edge> = set(0)

    private fun set(snapshot: Int): List<Edge> {
        val next = snapshot and ALL
        val changed = next xor mask
        if (changed == 0) return emptyList()
        mask = next
        return buttons.mapNotNull { (bit, name) ->
            if (changed and bit != 0) Edge(name, next and bit != 0) else null
        }
    }

    companion object {
        private val buttons = listOf(
            MotionEvent.BUTTON_PRIMARY to Input.LEFT,
            MotionEvent.BUTTON_SECONDARY to Input.RIGHT,
            MotionEvent.BUTTON_TERTIARY to Input.MIDDLE,
            MotionEvent.BUTTON_BACK to Input.BACK,
            MotionEvent.BUTTON_FORWARD to Input.FORWARD,
        )
        private val ALL = buttons.fold(0) { mask, (bit, _) -> mask or bit }
    }
}
