package app.airhand.android.controller

import org.json.JSONObject

/** Never use a release event in a mixed batch as permission to send an unrelated press. */
internal fun isInputRelease(event: Any): Boolean {
    val e = event as? JSONObject ?: return false
    return when (e.optString("type")) {
        "releaseAll", "gamepadRemoved" -> true
        "key", "mouseButton" -> e.opt("down") == false
        "touch" -> e.optString("phase") in listOf(Input.UP, Input.CANCEL)
        "gamepad" -> listOf("buttons", "leftTrigger", "rightTrigger", "leftX", "leftY", "rightX", "rightY")
            .all { e.optInt(it, -1) == 0 }
        else -> false
    }
}
