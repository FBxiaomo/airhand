package app.airhand.android.ui.session

import kotlin.math.roundToInt

/** A PiP request suppresses remote input before the system starts the window animation.
 * Leaving PiP only returns control after the full-sized Activity is resumed and focused.
 */
internal class PipSessionState {
    private enum class Phase { FULL, ENTERING, ACTIVE, RETURNING }
    private var phase = Phase.FULL
    val compact get() = phase != Phase.FULL

    fun begin(): Boolean {
        if (compact) return false
        phase = Phase.ENTERING
        return true
    }

    fun rejected() { phase = Phase.FULL }

    fun modeChanged(inPip: Boolean) {
        if (inPip) phase = Phase.ACTIVE
        else if (compact) phase = Phase.RETURNING
    }

    fun restoreIfExpanded(resumed: Boolean, focused: Boolean, inPip: Boolean) {
        if (resumed && focused && !inPip && phase == Phase.RETURNING) {
            phase = Phase.FULL
        }
    }

    /** A compact window that is no longer visible must not leave a remote session running. */
    fun disconnectOnStop(): Boolean = compact
}

/** Android's permitted aspect-ratio range is approximately 1:2.39 to 2.39:1. */
internal fun pipRatio(width: Int, height: Int): Pair<Int, Int> {
    val ratio = if (width > 0 && height > 0) width.toDouble() / height else 16.0 / 9.0
    return (ratio.coerceIn(0.42, 2.38) * 1000).roundToInt() to 1000
}
