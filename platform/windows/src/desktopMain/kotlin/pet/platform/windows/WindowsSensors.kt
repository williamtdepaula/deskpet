package pet.platform.windows

import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import pet.domain.InputSensor
import pet.domain.PermissionStatus
import pet.domain.Point
import pet.domain.QuietReason
import pet.domain.Rect
import pet.domain.ScreenSensor
import pet.domain.WindowSensor
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Toolkit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Typing is not sensed on Windows: counting keys would need a keyboard hook, which sees which keys. */
class WindowsInputSensor : InputSensor {
    override val typingPermission = MutableStateFlow(PermissionStatus.DENIED)

    override fun cursorPosition(): Point? =
        MouseInfo.getPointerInfo()?.location?.let { Point(it.x.toDouble(), it.y.toDouble()) }

    override fun cursor(hz: Int): Flow<Point> = flow {
        while (currentCoroutineContext().isActive) {
            cursorPosition()?.let { emit(it) }
            delay((1000 / hz).milliseconds)
        }
    }.distinctUntilChanged()

    override fun keystrokeCount(): Long? = null

    override fun idleTime(): Duration {
        val info = LastInputInfo()
        if (!User32.instance.GetLastInputInfo(info)) return Duration.ZERO
        // Both are 32-bit millisecond ticks, so the subtraction survives their wrapping around.
        return Integer.toUnsignedLong(Kernel32.instance.GetTickCount() - info.dwTime).milliseconds
    }
}

/** The focused window is only used to stay out of the way while typing, which is not sensed here. */
class WindowsWindowSensor : WindowSensor {
    override fun focusedWindow(): Rect? = null
}

class WindowsScreenSensor : ScreenSensor {
    override fun visibleArea(): Rect {
        val configuration =
            GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val bounds = configuration.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        return Rect(
            (bounds.x + insets.left).toDouble(),
            (bounds.y + insets.top).toDouble(),
            (bounds.width - insets.left - insets.right).toDouble(),
            (bounds.height - insets.top - insets.bottom).toDouble(),
        )
    }

    /** The pet walks above the taskbar. */
    override fun walkArea(): Rect = visibleArea()

    override fun dockArea(): Rect? = null

    override fun quietReasons(): Set<QuietReason> {
        val state = IntByReference()
        if (Shell32.instance.SHQueryUserNotificationState(state) != 0) return emptySet()
        return setOfNotNull(quietReason(state.value))
    }
}

/**
 * From the values of `QUERY_USER_NOTIFICATION_STATE`. "Quiet time" (6) is left out: it only covers the first hour
 * of a new account, when the pet should be seen.
 */
internal fun quietReason(state: Int): QuietReason? = when (state) {
    2, 3, 7 -> QuietReason.FULLSCREEN_APP
    4 -> QuietReason.SCREEN_SHARING
    else -> null
}
