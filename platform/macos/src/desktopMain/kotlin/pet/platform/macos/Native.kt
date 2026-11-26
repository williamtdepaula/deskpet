package pet.platform.macos

import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.util.concurrent.ConcurrentHashMap

/** Runs blocks on the AppKit main thread, which is not a Java thread we own. */
internal object MainQueue {
    private fun interface Work : Callback {
        fun invoke(context: Pointer?)
    }

    private val system = NativeLibrary.getInstance("System")
    private val queue = system.getGlobalVariableAddress("_dispatch_main_q")
    private val dispatchAsync = system.getFunction("dispatch_async_f")
    private val pending = ConcurrentHashMap.newKeySet<Work>()

    fun post(block: () -> Unit) {
        // The callback must stay referenced until native code has run it.
        lateinit var work: Work
        work = Work {
            try {
                block()
            } catch (error: Throwable) {
                System.err.println("Falha na chamada nativa: $error")
            } finally {
                pending.remove(work)
            }
        }
        pending.add(work)
        dispatchAsync.invokeVoid(arrayOf(queue, null, work))
    }
}

/** Minimal Objective-C messaging. Call only from [MainQueue]. */
internal object ObjC {
    private val runtime = NativeLibrary.getInstance("objc")
    private val send: Function = runtime.getFunction("objc_msgSend")
    private val getClass = runtime.getFunction("objc_getClass")
    private val registerName = runtime.getFunction("sel_registerName")

    private fun selector(name: String): Pointer = registerName.invokePointer(arrayOf(name))

    fun type(name: String): Pointer = getClass.invokePointer(arrayOf(name))

    fun pointer(target: Pointer, message: String, vararg arguments: Any): Pointer? =
        send.invokePointer(arrayOf(target, selector(message), *arguments))

    fun long(target: Pointer, message: String, vararg arguments: Any): Long =
        send.invokeLong(arrayOf(target, selector(message), *arguments))

    fun call(target: Pointer, message: String, vararg arguments: Any) {
        send.invokeVoid(arrayOf(target, selector(message), *arguments))
    }

    fun responds(target: Pointer, message: String): Boolean =
        (long(target, "respondsToSelector:", selector(message)) and 0xff) != 0L

    fun string(value: Pointer?): String? =
        value?.let { pointer(it, "UTF8String")?.getString(0, "UTF-8") }

    fun application(): Pointer = requireNotNull(pointer(type("NSApplication"), "sharedApplication"))
}
