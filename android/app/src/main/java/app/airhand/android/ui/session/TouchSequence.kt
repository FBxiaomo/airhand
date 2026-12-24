package app.airhand.android.ui.session

import kotlin.math.hypot

internal enum class TouchOwner { REMOTE, VIEWPORT }

/** A newly available frame or grant doesn't adopt a stream which started before it. */
internal class TouchSequence {
    private var owner: TouchOwner? = null
    private var generation = -1L

    fun invalid(current: TouchOwner?, epoch: Long): Boolean =
        owner != null && (owner != current || generation != epoch)

    fun accept(down: Boolean, end: Boolean, current: TouchOwner?, epoch: Long): TouchOwner? {
        if (invalid(current, epoch)) cancel()
        if (down) {
            owner = current
            generation = epoch
        }
        val result = owner
        if (end) cancel()
        return result
    }

    fun cancel() {
        owner = null
        generation = -1
    }
}

/** Local-only viewport recognizer. No remote pointer, keyboard or gamepad callbacks by design.
 * Rebase on pointer count or ID changes so lifting one finger doesn't jump the picture. */
internal class LocalViewport(
    private val zoom: (Float, Float, Float) -> Unit,
    private val pan: (Float, Float) -> Unit,
) {
    private var previous: Map<Int, Pair<Float, Float>> = emptyMap()

    fun reset() { previous = emptyMap() }

    fun sample(points: Map<Int, Pair<Float, Float>>) {
        val last = previous
        previous = points
        if (last.keys != points.keys || points.size !in 1..2) return
        val ids = points.keys.toList()
        val a = last.getValue(ids[0]); val b = points.getValue(ids[0])
        if (ids.size == 1) {
            pan(b.first - a.first, b.second - a.second)
            return
        }
        val c = last.getValue(ids[1]); val d = points.getValue(ids[1])
        val span = hypot(c.first - a.first, c.second - a.second)
        val next = hypot(d.first - b.first, d.second - b.second)
        val x = (a.first + c.first) / 2f; val y = (a.second + c.second) / 2f
        if (span > 1f && next > 1f) zoom(next / span, x, y)
        pan((b.first + d.first) / 2f - x, (b.second + d.second) / 2f - y)
    }
}
