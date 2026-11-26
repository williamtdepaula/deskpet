package pet.platform.macos

import com.sun.jna.Pointer
import pet.domain.AppActivator
import pet.domain.OverlayWindowStyler

class MacOverlayWindowStyler : OverlayWindowStyler {
    override fun makeOverlay(windowTitle: String, level: Int) = MainQueue.post {
        val windows = ObjC.pointer(ObjC.application(), "windows") ?: return@post
        val count = ObjC.long(windows, "count")
        for (index in 0 until count) {
            val window = ObjC.pointer(windows, "objectAtIndex:", index) ?: continue
            if (ObjC.string(ObjC.pointer(window, "title")) == windowTitle) style(window, level)
        }
    }

    private fun style(window: Pointer, level: Int) {
        if (ObjC.long(window, "isKindOfClass:", ObjC.type("NSPanel")) and 0xff != 0L) {
            val mask = ObjC.long(window, "styleMask")
            ObjC.call(window, "setStyleMask:", mask or NONACTIVATING_PANEL)
            ObjC.call(window, "setHidesOnDeactivate:", false)
        }
        // Private but long-standing: clicking the window leaves the frontmost app active.
        if (ObjC.responds(window, "_setPreventsActivation:")) ObjC.call(window, "_setPreventsActivation:", true)
        ObjC.call(window, "setLevel:", (STATUS_LEVEL + level).toLong())
        ObjC.call(window, "setHasShadow:", false)
        ObjC.call(window, "setCollectionBehavior:", ALL_SPACES or STATIONARY or IGNORES_CYCLE)
    }

    private companion object {
        const val NONACTIVATING_PANEL = 1L shl 7
        const val STATUS_LEVEL = 25
        const val ALL_SPACES = 1L
        const val STATIONARY = 1L shl 4
        const val IGNORES_CYCLE = 1L shl 6
    }
}

class MacAppActivator : AppActivator {
    override fun activate() = MainQueue.post { ObjC.call(ObjC.application(), "activateIgnoringOtherApps:", true) }

    override fun deactivate() = MainQueue.post { ObjC.call(ObjC.application(), "deactivate") }
}
