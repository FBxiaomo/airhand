package app.airhand.android.ui.session

import app.airhand.android.core.OsKind
import app.airhand.android.data.TouchMode

internal enum class UiMode { TRACKPAD, TOUCH }

// Windows hosts advertise native touch only for tablet (extension) sessions.
// An old Windows host or a non-Windows host must not be assumed touch-capable.
internal fun isNativeTablet(extension: Boolean, os: OsKind, nativeTouch: Boolean): Boolean =
    extension && os == OsKind.WINDOWS && nativeTouch

internal fun gestureMode(mode: UiMode, os: OsKind, nativeTouch: Boolean): Gestures.Mode = when {
    mode == UiMode.TRACKPAD -> Gestures.Mode.TRACKPAD
    nativeTouch -> Gestures.Mode.MULTITOUCH
    os == OsKind.ANDROID || os == OsKind.IOS -> Gestures.Mode.PASSTHROUGH
    else -> Gestures.Mode.TOUCH
}

internal fun initialMode(setting: TouchMode, os: OsKind, nativeTablet: Boolean): UiMode {
    if (nativeTablet) return UiMode.TOUCH
    return when (setting) {
        TouchMode.TRACKPAD -> UiMode.TRACKPAD
        TouchMode.TOUCH -> UiMode.TOUCH
        TouchMode.AUTO -> if (os == OsKind.ANDROID || os == OsKind.IOS) UiMode.TOUCH else UiMode.TRACKPAD
    }
}
