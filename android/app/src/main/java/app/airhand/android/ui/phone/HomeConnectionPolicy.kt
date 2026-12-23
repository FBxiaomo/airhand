package app.airhand.android.ui.phone

internal enum class ScreenStart { START, CONFIRM_REPLACEMENT, KEEP_CURRENT }

/** Presence is advisory: a missing snapshot is not evidence that a peer is offline. */
internal fun screenStart(protectCurrent: Boolean, relayOnline: Boolean, targetOnline: Boolean?): ScreenStart = when {
    !protectCurrent -> ScreenStart.START
    !relayOnline || targetOnline == false -> ScreenStart.KEEP_CURRENT
    else -> ScreenStart.CONFIRM_REPLACEMENT
}

/** Only a temporary code actually offered in this preview may go to the system sharesheet. */
internal fun sharedTemporaryCode(optedIn: Boolean, previewed: String?, live: String?): String? =
    live?.takeIf { optedIn && it == previewed }
