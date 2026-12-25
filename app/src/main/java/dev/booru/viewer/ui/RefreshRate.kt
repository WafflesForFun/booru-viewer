package dev.booru.viewer.ui

import android.os.Build
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay

private const val TARGET_HZ = 90f
private const val IDLE_GRACE_MILLIS = 1500L

/**
 * Asks for at least 90 Hz while [active] and withdraws the request shortly after, so the system's
 * adaptive refresh stays in charge when nothing is moving. It is a hint the system may ignore.
 */
@Composable
fun HighRefreshWhile(active: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    LaunchedEffect(window, active) {
        if (active) {
            val display = view.display ?: return@LaunchedEffect
            val rates = display.supportedModes
                .filter { it.physicalWidth == display.mode.physicalWidth && it.physicalHeight == display.mode.physicalHeight }
                .map { it.refreshRate }
            // The slowest mode that reaches the target, or else the fastest there is.
            window.prefer(rates.filter { it >= TARGET_HZ - 0.5f }.minOrNull() ?: rates.maxOrNull() ?: 0f)
        } else {
            delay(IDLE_GRACE_MILLIS)
            window.prefer(0f)
        }
    }
    DisposableEffect(window) { onDispose { window.prefer(0f) } }
}

private fun Window.prefer(rate: Float) {
    if (attributes.preferredRefreshRate != rate) {
        attributes = attributes.also { it.preferredRefreshRate = rate }
    }
}
