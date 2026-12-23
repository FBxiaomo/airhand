package app.airhand.android.host

/**
 * Ownership of key sequences observed by accessibility before system policy/IME.
 *
 * A key passed on its initial DOWN stays local for repeats and UP. A claimed key
 * stays consumed until UP, including after a session loses focus (the old
 * session has already released its remote keys). Only physical shortcut
 * sequences are claimed; ordinary text must still reach the local IME.
 */
internal class ShortcutKeyCapture {
    data class Id(val device: Int, val scan: Int, val code: Int)

    private val captured = HashMap<Id, Boolean>() // value: shortcut modifier
    private val draining = HashSet<Id>()
    val hasDrainingKeys: Boolean get() = draining.isNotEmpty()

    fun key(
        id: Id, down: Boolean, repeat: Int, shortcut: Boolean, modifier: Boolean,
        active: Boolean, forward: () -> Boolean,
    ): Boolean {
        if (!down) {
            if (draining.remove(id)) return true
            if (captured.remove(id) != null) {
                if (active) forward()
                return true
            }
            return false
        }
        if (repeat > 0) {
            if (id in draining) return true
            if (id in captured) {
                if (active) forward()
                return true
            }
            return false // initial DOWN was not ours (or was before capture started)
        }
        // A fresh DOWN is a new sequence even if the device lost an earlier UP.
        draining.remove(id)
        captured.remove(id)
        if (active && (shortcut || captured.containsValue(true)) && forward()) {
            captured[id] = modifier
            return true
        }
        return false
    }

    /** Remote keys were released already; consume only the corresponding local UP. */
    fun retire() {
        draining.addAll(captured.keys)
        captured.clear()
    }

    fun expireDrain() = draining.clear()
    fun clear() {
        captured.clear()
        draining.clear()
    }
}
