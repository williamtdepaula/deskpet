package pet.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.awt.ComposeWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import pet.domain.OverlayWindowStyler
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.Optional
import kotlin.time.Duration.Companion.milliseconds

private fun frameless(name: String) = ComposeWindow().apply {
    title = name
    isUndecorated = true
    isTransparent = true
    isResizable = false
    isAlwaysOnTop = true
}

/**
 * A small transparent window that floats over everything without ever taking focus.
 * [bounds] emits where it should be; empty hides it.
 */
@Composable
fun OverlayWindow(
    name: String,
    level: Int,
    styler: OverlayWindowStyler,
    bounds: Flow<Optional<Rectangle>>,
    content: @Composable () -> Unit,
) {
    val window = remember {
        ComposeWindow().apply {
            title = name
            // Must be set before the native window exists: utility windows are NSPanels.
            type = Window.Type.UTILITY
            isUndecorated = true
            isTransparent = true
            isResizable = false
            isAlwaysOnTop = true
            focusableWindowState = false
            isAutoRequestFocus = false
        }
    }
    DisposableEffect(window) {
        window.setContent { content() }
        onDispose { window.dispose() }
    }
    // AWT may reset native attributes shortly after a window first appears.
    LaunchedEffect(window) {
        var shownBefore = false
        bounds.distinctUntilChanged().collect { target ->
            if (!target.isPresent) {
                window.isVisible = false
                return@collect
            }
            if (window.bounds != target.get()) window.bounds = target.get()
            if (!window.isVisible) {
                window.isVisible = true
                styler.makeOverlay(name, level)
                // Windows first shown long after startup, like the toy, need the second pass too.
                if (!shownBefore) {
                    shownBefore = true
                    launch {
                        delay(800.milliseconds)
                        styler.makeOverlay(name, level)
                    }
                }
            }
        }
    }
}

/** A frameless window that takes focus: the chat panel and the context menu. */
@Composable
fun FocusWindow(
    name: String,
    bounds: Flow<Optional<Rectangle>>,
    onShown: () -> Unit,
    onHidden: () -> Unit,
    onFocusLost: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val window = remember { frameless(name) }
    DisposableEffect(window) {
        val listener = object : WindowAdapter() {
            override fun windowLostFocus(event: WindowEvent) = onFocusLost()
        }
        window.addWindowFocusListener(listener)
        window.setContent { content() }
        onDispose { window.dispose() }
    }
    LaunchedEffect(window) {
        bounds.distinctUntilChanged().collectLatest { target ->
            if (target.isPresent) {
                window.bounds = target.get()
                if (!window.isVisible) {
                    window.isVisible = true
                    onShown()
                    // Activation is asynchronous; ask for focus again once the app is in front.
                    repeat(3) {
                        delay(80.milliseconds)
                        window.toFront()
                        window.requestFocus()
                    }
                }
            } else if (window.isVisible) {
                window.isVisible = false
                onHidden()
            }
        }
    }
}
