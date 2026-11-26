package pet.platform.macos

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.LongByReference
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
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Suppress("FunctionName")
private interface CoreGraphics : Library {
    fun CGEventSourceCounterForEventType(state: Int, type: Int): Int
    fun CGEventSourceSecondsSinceLastEventType(state: Int, type: Int): Double
    fun CGWindowListCopyWindowInfo(option: Int, relativeTo: Int): Pointer?
    fun CGRectMakeWithDictionaryRepresentation(dictionary: Pointer, rect: Pointer): Boolean

    companion object {
        val instance: CoreGraphics = Native.load("CoreGraphics", CoreGraphics::class.java)
    }
}

@Suppress("FunctionName")
private interface CoreFoundation : Library {
    fun CFArrayGetCount(array: Pointer): Long
    fun CFArrayGetValueAtIndex(array: Pointer, index: Long): Pointer
    fun CFDictionaryGetValue(dictionary: Pointer, key: Pointer): Pointer?
    fun CFNumberGetValue(number: Pointer, type: Long, value: LongByReference): Boolean
    fun CFStringCreateWithCString(allocator: Pointer?, text: String, encoding: Int): Pointer
    fun CFRelease(reference: Pointer)

    companion object {
        val instance: CoreFoundation = Native.load("CoreFoundation", CoreFoundation::class.java)
    }
}

/** Uses event counters and timestamps only, which carry no key content and need no permission. */
class MacInputSensor : InputSensor {
    override val typingPermission = MutableStateFlow(PermissionStatus.GRANTED)

    override fun cursorPosition(): Point? =
        MouseInfo.getPointerInfo()?.location?.let { Point(it.x.toDouble(), it.y.toDouble()) }

    override fun cursor(hz: Int): Flow<Point> = flow {
        while (currentCoroutineContext().isActive) {
            cursorPosition()?.let { emit(it) }
            delay((1000 / hz).milliseconds)
        }
    }.distinctUntilChanged()

    override fun keystrokeCount(): Long =
        Integer.toUnsignedLong(CoreGraphics.instance.CGEventSourceCounterForEventType(COMBINED_SESSION, KEY_DOWN))

    override fun idleTime(): Duration =
        CoreGraphics.instance.CGEventSourceSecondsSinceLastEventType(COMBINED_SESSION, ANY_EVENT).seconds

    private companion object {
        const val COMBINED_SESSION = 0
        const val KEY_DOWN = 10
        const val ANY_EVENT = -1
    }
}

private data class ScreenWindow(val ownerPid: Long, val bounds: Rect)

private object WindowList {
    private val keys by lazy {
        fun key(name: String) = CoreFoundation.instance.CFStringCreateWithCString(null, name, UTF8)
        Triple(key("kCGWindowOwnerPID"), key("kCGWindowLayer"), key("kCGWindowBounds"))
    }

    /** The frontmost normal window of another app. Reading bounds needs no permission. */
    fun frontmost(): ScreenWindow? {
        val list = CoreGraphics.instance.CGWindowListCopyWindowInfo(ON_SCREEN or NO_DESKTOP, 0) ?: return null
        try {
            val ownPid = ProcessHandle.current().pid()
            for (index in 0 until CoreFoundation.instance.CFArrayGetCount(list)) {
                val info = CoreFoundation.instance.CFArrayGetValueAtIndex(list, index)
                val window = read(info) ?: continue
                val usable = window.ownerPid != ownPid && window.bounds.width > 100 && window.bounds.height > 100
                if (usable) return window
            }
            return null
        } finally {
            CoreFoundation.instance.CFRelease(list)
        }
    }

    private fun read(info: Pointer): ScreenWindow? {
        val (pidKey, layerKey, boundsKey) = keys
        if (number(info, layerKey) != 0L) return null
        val pid = number(info, pidKey) ?: return null
        val dictionary = CoreFoundation.instance.CFDictionaryGetValue(info, boundsKey) ?: return null
        val rect = Memory(4L * Double.SIZE_BYTES)
        if (!CoreGraphics.instance.CGRectMakeWithDictionaryRepresentation(dictionary, rect)) return null
        return ScreenWindow(pid, Rect(rect.getDouble(0), rect.getDouble(8), rect.getDouble(16), rect.getDouble(24)))
    }

    private fun number(info: Pointer, key: Pointer): Long? {
        val value = CoreFoundation.instance.CFDictionaryGetValue(info, key) ?: return null
        val result = LongByReference()
        return if (CoreFoundation.instance.CFNumberGetValue(value, SINT64, result)) result.value else null
    }

    private const val ON_SCREEN = 1
    private const val NO_DESKTOP = 16
    private const val SINT64 = 4L
    private const val UTF8 = 0x08000100
}

/** Private but long-standing HIServices call; the Dock simply stays unclimbable if it ever goes away. */
private object CoreDock {
    private val getRect by lazy {
        runCatching { NativeLibrary.getInstance("ApplicationServices").getFunction("CoreDockGetRect") }.getOrNull()
    }

    fun rect(): Rect? {
        val function = getRect ?: return null
        val rect = Memory(4L * Double.SIZE_BYTES).apply { clear() }
        function.invokeVoid(arrayOf<Any>(rect))
        return Rect(rect.getDouble(0), rect.getDouble(8), rect.getDouble(16), rect.getDouble(24))
    }
}

class MacWindowSensor : WindowSensor {
    override fun focusedWindow(): Rect? = WindowList.frontmost()?.bounds
}

class MacScreenSensor : ScreenSensor {
    private var sharing = false
    private var sharingCheckedAt = 0L

    override fun visibleArea(): Rect {
        val configuration = mainScreen()
        val bounds = configuration.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        return Rect(
            (bounds.x + insets.left).toDouble(),
            (bounds.y + insets.top).toDouble(),
            (bounds.width - insets.left - insets.right).toDouble(),
            (bounds.height - insets.top - insets.bottom).toDouble(),
        )
    }

    override fun walkArea(): Rect {
        val bounds = mainScreen().bounds
        val visible = visibleArea()
        return visible.copy(height = bounds.y + bounds.height - visible.top)
    }

    override fun dockArea(): Rect? {
        val visible = visibleArea()
        val bottom = walkArea().bottom
        // A hidden or side Dock leaves the bottom of the screen free.
        if (visible.bottom >= bottom) return null
        return CoreDock.rect()?.takeIf { it.width > it.height && it.top < bottom && it.bottom <= bottom + 1 }
    }

    override fun quietReasons(): Set<QuietReason> = buildSet {
        if (isFullscreen()) add(QuietReason.FULLSCREEN_APP)
        if (isDoNotDisturb()) add(QuietReason.DO_NOT_DISTURB)
        if (isSharingScreen()) add(QuietReason.SCREEN_SHARING)
    }

    private fun mainScreen() =
        GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration

    private fun isFullscreen(): Boolean {
        val window = WindowList.frontmost()?.bounds ?: return false
        val configuration = mainScreen()
        val screen = configuration.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        // With a hidden Dock a maximized window also reaches the bottom, so only the full height counts then.
        val dockHidden = insets.bottom == 0 && insets.left == 0 && insets.right == 0
        val minimumHeight = if (dockHidden) screen.height else screen.height - NOTCH
        return window.left <= screen.x && window.right >= screen.x + screen.width &&
            window.height >= minimumHeight && window.bottom >= screen.y + screen.height
    }

    /** Best effort: macOS only lets apps with Full Disk Access read this file. */
    private fun isDoNotDisturb(): Boolean = runCatching {
        val file = File(System.getProperty("user.home"), "Library/DoNotDisturb/DB/Assertions.json")
        file.readText().contains("\"storeAssertionRecords\"")
    }.getOrDefault(false)

    /** Best effort: detects the helper process Zoom runs while sharing the screen. */
    private fun isSharingScreen(): Boolean {
        val now = System.currentTimeMillis()
        if (now - sharingCheckedAt > SHARING_CACHE_MILLIS) {
            sharingCheckedAt = now
            sharing = ProcessHandle.allProcesses().anyMatch { process ->
                val command = process.info().command().orElse("")
                SHARING_PROCESSES.any { command.endsWith("/$it") }
            }
        }
        return sharing
    }

    private companion object {
        const val NOTCH = 50
        const val SHARING_CACHE_MILLIS = 10_000L
        val SHARING_PROCESSES = listOf("CptHost")
    }
}
