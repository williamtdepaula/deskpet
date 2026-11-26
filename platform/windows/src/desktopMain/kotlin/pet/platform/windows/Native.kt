package pet.platform.windows

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

@Structure.FieldOrder("cbSize", "dwTime")
internal class LastInputInfo : Structure() {
    @JvmField var cbSize: Int = 8
    @JvmField var dwTime: Int = 0
}

@Structure.FieldOrder("hwnd", "message", "wParam", "lParam", "time", "x", "y", "extra")
internal class Message : Structure() {
    @JvmField var hwnd: Pointer? = null
    @JvmField var message: Int = 0
    @JvmField var wParam: Pointer? = null
    @JvmField var lParam: Pointer? = null
    @JvmField var time: Int = 0
    @JvmField var x: Int = 0
    @JvmField var y: Int = 0
    @JvmField var extra: Int = 0
}

@Suppress("FunctionName")
internal interface User32 : StdCallLibrary {
    fun FindWindowExW(parent: Pointer?, after: Pointer?, className: com.sun.jna.WString?, title: com.sun.jna.WString?): Pointer?
    fun GetWindowThreadProcessId(window: Pointer, processId: IntByReference): Int
    fun GetWindowLongW(window: Pointer, index: Int): Int
    fun SetWindowLongW(window: Pointer, index: Int, value: Int): Int
    fun SetWindowPos(window: Pointer, after: Pointer?, x: Int, y: Int, width: Int, height: Int, flags: Int): Boolean
    fun GetLastInputInfo(info: LastInputInfo): Boolean
    fun RegisterHotKey(window: Pointer?, id: Int, modifiers: Int, key: Int): Boolean
    fun UnregisterHotKey(window: Pointer?, id: Int): Boolean
    fun PeekMessageW(message: Message, window: Pointer?, min: Int, max: Int, remove: Int): Boolean
    fun GetAsyncKeyState(key: Int): Short

    companion object {
        val instance: User32 by lazy { Native.load("user32", User32::class.java, W32APIOptions.DEFAULT_OPTIONS) }
    }
}

@Suppress("FunctionName")
internal interface Kernel32 : StdCallLibrary {
    fun GetTickCount(): Int

    companion object {
        val instance: Kernel32 by lazy { Native.load("kernel32", Kernel32::class.java) }
    }
}

@Suppress("FunctionName")
internal interface Shell32 : StdCallLibrary {
    fun SHQueryUserNotificationState(state: IntByReference): Int

    companion object {
        val instance: Shell32 by lazy { Native.load("shell32", Shell32::class.java) }
    }
}
