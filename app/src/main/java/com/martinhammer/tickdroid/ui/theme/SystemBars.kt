package com.martinhammer.tickdroid.ui.theme

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Gives the status and navigation bar icons Tickdroid's own theme ([darkTheme]), not the phone's.
 *
 * A bare `enableEdgeToEdge()` picks light or dark icons from the phone's night mode, so with the
 * app's Theme set to Light on a dark phone (or the reverse) the icons vanished against the app.
 * This calls it again with the app's choice whenever that changes, as Now in Android's
 * `MainActivity` does. The styles are the bare call's own: transparent status bar, and on the
 * navigation bar the default scrims, which show only with three-button navigation (activity
 * 1.13 keeps them `@VisibleForTesting`, hence the copies).
 *
 * Modal bottom sheets need nothing: material3 sets their window's icons from the sheet's own
 * content colour.
 */
@Composable
fun AppThemedSystemBars(darkTheme: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(activity, darkTheme) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
            navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { darkTheme },
        )
        onDispose {}
    }
}

/** `androidx.activity.EdgeToEdge`'s `DefaultLightScrim` / `DefaultDarkScrim`. */
private val LightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
