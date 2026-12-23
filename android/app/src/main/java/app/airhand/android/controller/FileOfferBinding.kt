package app.airhand.android.controller

/**
 * A document picker may finish after reconnecting or switching devices. The
 * target belongs to one concrete native connection, not just one device code.
 */
internal class FileOfferBinding {
    class Target internal constructor(val handle: Long, val sid: Int)

    @Volatile private var current: Target? = null

    fun connected(handle: Long, sid: Int) {
        current = Target(handle, sid)
    }

    fun disconnected() {
        current = null
    }

    fun capture(eligible: (Target) -> Boolean): Target? {
        val target = current ?: return null
        return target.takeIf { eligible(it) && current === it }
    }

    fun accepts(target: Target, eligible: (Target) -> Boolean): Boolean = capture(eligible) === target
}
