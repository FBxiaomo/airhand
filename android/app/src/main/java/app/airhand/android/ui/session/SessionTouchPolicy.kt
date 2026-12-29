package app.airhand.android.ui.session

import app.airhand.android.core.OsKind
import app.airhand.android.data.TouchMode

internal enum class UiMode { TRACKPAD, TOUCH }

// The host advertises native touch only when its Windows touch device was initialized.
internal fun isNativeTablet(os: OsKind, nativeTouch: Boolean): Boolean =
    os == OsKind.WINDOWS && nativeTouch

internal fun gestureMode(mode: UiMode, os: OsKind, nativeTouch: Boolean): Gestures.Mode = when {
    mode == UiMode.TRACKPAD -> Gestures.Mode.TRACKPAD
    nativeTouch -> Gestures.Mode.MULTITOUCH
    os == OsKind.ANDROID || os == OsKind.IOS -> Gestures.Mode.PASSTHROUGH
    else -> Gestures.Mode.TOUCH
}

internal fun initialMode(setting: TouchMode, os: OsKind, nativeExtension: Boolean): UiMode {
    if (nativeExtension) return UiMode.TOUCH
    return when (setting) {
        TouchMode.TRACKPAD -> UiMode.TRACKPAD
        TouchMode.TOUCH -> UiMode.TOUCH
        TouchMode.AUTO -> if (os == OsKind.ANDROID || os == OsKind.IOS) UiMode.TOUCH else UiMode.TRACKPAD
    }
}
