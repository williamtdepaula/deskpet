package pet.platform.macos

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import pet.domain.GlobalHotkeys
import pet.domain.Hotkey
import pet.domain.HotkeyEvent
import pet.domain.HotkeyKey
import pet.domain.HotkeyModifier
import java.util.concurrent.ConcurrentHashMap

@Structure.FieldOrder("signature", "id")
internal open class HotKeyId : Structure(), Structure.ByValue {
    @JvmField var signature: Int = 0
    @JvmField var id: Int = 0
}

internal fun interface HotKeyHandler : Callback {
    fun invoke(nextHandler: Pointer?, event: Pointer, userData: Pointer?): Int
}

@Suppress("FunctionName")
private interface Carbon : Library {
    fun GetApplicationEventTarget(): Pointer
    fun InstallEventHandler(
        target: Pointer, handler: HotKeyHandler, count: Long, types: Pointer, data: Pointer?, out: PointerByReference?,
    ): Int
    fun GetEventKind(event: Pointer): Int
    fun GetEventParameter(
        event: Pointer, name: Int, type: Int, actualType: Pointer?, size: Long, actualSize: Pointer?, data: Pointer,
    ): Int
    fun RegisterEventHotKey(
        code: Int, modifiers: Int, id: HotKeyId, target: Pointer, options: Int, out: PointerByReference,
    ): Int
    fun UnregisterEventHotKey(reference: Pointer): Int

    companion object {
        val instance: Carbon = Native.load("Carbon", Carbon::class.java)
    }
}

/** Carbon hotkeys work system wide without the Accessibility permission. One listener per hotkey id. */
class MacHotkeys : GlobalHotkeys {
    private val listeners = ConcurrentHashMap<Int, (HotkeyEvent) -> Unit>()
    private var installed = false

    private val handler = HotKeyHandler { _, event, _ ->
        val kind = Carbon.instance.GetEventKind(event)
        // The event carries the id of the hotkey: its signature followed by its number.
        val id = Memory(HOTKEY_ID_BYTES)
        val status = Carbon.instance.GetEventParameter(
            event, DIRECT_OBJECT, HOTKEY_ID_TYPE, null, HOTKEY_ID_BYTES, null, id,
        )
        if (status == 0) {
            listeners[id.getInt(4)]?.invoke(if (kind == RELEASED) HotkeyEvent.RELEASED else HotkeyEvent.PRESSED)
        }
        0
    }

    override fun events(hotkey: Hotkey): Flow<HotkeyEvent> = register(TALK, hotkey)

    override fun pauseSpeech(hotkey: Hotkey): Flow<Unit> =
        register(PAUSE, hotkey).filter { it == HotkeyEvent.PRESSED }.map {}

    private fun register(number: Int, hotkey: Hotkey): Flow<HotkeyEvent> = callbackFlow {
        val registration = PointerByReference()
        val own: (HotkeyEvent) -> Unit = { trySend(it) }
        MainQueue.post {
            install()
            listeners[number] = own
            val id = HotKeyId().apply { signature = SIGNATURE; id = number }
            val status = Carbon.instance.RegisterEventHotKey(
                keyCode(hotkey.key), modifierMask(hotkey), id, Carbon.instance.GetApplicationEventTarget(), 0, registration,
            )
            if (status != 0) System.err.println("Não foi possível registrar o atalho ${hotkey.label} (erro $status)")
        }
        awaitClose {
            MainQueue.post {
                registration.value?.let { Carbon.instance.UnregisterEventHotKey(it) }
                listeners.remove(number, own)
            }
        }
    }

    private fun install() {
        if (installed) return
        val types = Memory(16)
        listOf(PRESSED, RELEASED).forEachIndexed { index, kind ->
            types.setInt(index * 8L, KEYBOARD_CLASS)
            types.setInt(index * 8L + 4, kind)
        }
        Carbon.instance.InstallEventHandler(Carbon.instance.GetApplicationEventTarget(), handler, 2, types, null, null)
        installed = true
    }

    private companion object {
        const val TALK = 1
        const val PAUSE = 2
        const val HOTKEY_ID_BYTES = 8L
        const val DIRECT_OBJECT = 0x2D2D2D2D // '----'
        const val HOTKEY_ID_TYPE = 0x686B6964 // 'hkid'
        const val KEYBOARD_CLASS = 0x6B657962 // 'keyb'
        const val SIGNATURE = 0x50455421 // 'PET!'
        const val PRESSED = 5
        const val RELEASED = 6
    }
}

internal fun modifierMask(hotkey: Hotkey): Int = hotkey.modifiers.fold(0) { mask, modifier ->
    mask or when (modifier) {
        HotkeyModifier.COMMAND -> 0x0100
        HotkeyModifier.SHIFT -> 0x0200
        HotkeyModifier.OPTION -> 0x0800
        HotkeyModifier.CONTROL -> 0x1000
    }
}

/** macOS virtual key codes, which name positions on the keyboard (as laid out on a US one). */
internal fun keyCode(key: HotkeyKey): Int = when (key) {
    HotkeyKey.A -> 0
    HotkeyKey.S -> 1
    HotkeyKey.D -> 2
    HotkeyKey.F -> 3
    HotkeyKey.H -> 4
    HotkeyKey.G -> 5
    HotkeyKey.Z -> 6
    HotkeyKey.X -> 7
    HotkeyKey.C -> 8
    HotkeyKey.V -> 9
    HotkeyKey.B -> 11
    HotkeyKey.Q -> 12
    HotkeyKey.W -> 13
    HotkeyKey.E -> 14
    HotkeyKey.R -> 15
    HotkeyKey.Y -> 16
    HotkeyKey.T -> 17
    HotkeyKey.DIGIT_1 -> 18
    HotkeyKey.DIGIT_2 -> 19
    HotkeyKey.DIGIT_3 -> 20
    HotkeyKey.DIGIT_4 -> 21
    HotkeyKey.DIGIT_6 -> 22
    HotkeyKey.DIGIT_5 -> 23
    HotkeyKey.DIGIT_9 -> 25
    HotkeyKey.DIGIT_7 -> 26
    HotkeyKey.DIGIT_8 -> 28
    HotkeyKey.DIGIT_0 -> 29
    HotkeyKey.O -> 31
    HotkeyKey.U -> 32
    HotkeyKey.I -> 34
    HotkeyKey.P -> 35
    HotkeyKey.L -> 37
    HotkeyKey.J -> 38
    HotkeyKey.K -> 40
    HotkeyKey.N -> 45
    HotkeyKey.M -> 46
    HotkeyKey.SPACE -> 49
    HotkeyKey.F5 -> 96
    HotkeyKey.F6 -> 97
    HotkeyKey.F7 -> 98
    HotkeyKey.F3 -> 99
    HotkeyKey.F8 -> 100
    HotkeyKey.F9 -> 101
    HotkeyKey.F11 -> 103
    HotkeyKey.F10 -> 109
    HotkeyKey.F12 -> 111
    HotkeyKey.F4 -> 118
    HotkeyKey.F2 -> 120
    HotkeyKey.F1 -> 122
    HotkeyKey.LEFT -> 123
    HotkeyKey.RIGHT -> 124
    HotkeyKey.DOWN -> 125
    HotkeyKey.UP -> 126
}
