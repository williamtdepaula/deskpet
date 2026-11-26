package pet.platform.windows

import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import pet.domain.AppActivator
import pet.domain.OverlayWindowStyler

/** Keeps the pet's windows on top, out of the taskbar and unable to take focus. */
class WindowsOverlayWindowStyler : OverlayWindowStyler {
    override fun makeOverlay(windowTitle: String, level: Int) {
        val user = User32.instance
        val ownPid = ProcessHandle.current().pid()
        var window = user.FindWindowExW(null, null, null, WString(windowTitle))
        while (window != null) {
            val pid = IntByReference()
            user.GetWindowThreadProcessId(window, pid)
            if (pid.value.toLong() == ownPid) {
                val style = user.GetWindowLongW(window, EXTENDED_STYLE)
                user.SetWindowLongW(window, EXTENDED_STYLE, style or NO_ACTIVATE or TOOL_WINDOW)
                user.SetWindowPos(window, TOPMOST, 0, 0, 0, 0, NO_SIZE or NO_MOVE or NO_ACTIVATE_FLAG)
            }
            window = user.FindWindowExW(null, window, null, WString(windowTitle))
        }
    }

    private companion object {
        const val EXTENDED_STYLE = -20
        const val NO_ACTIVATE = 0x08000000
        const val TOOL_WINDOW = 0x00000080
        const val NO_SIZE = 0x0001
        const val NO_MOVE = 0x0002
        const val NO_ACTIVATE_FLAG = 0x0010
        val TOPMOST = Pointer.createConstant(-1L)
    }
}

/** Windows needs no step to bring the app forward: asking the window for focus is enough. */
class WindowsAppActivator : AppActivator {
    override fun activate() = Unit
    override fun deactivate() = Unit
}
