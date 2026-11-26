package pet.platform.windows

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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Option is Alt and Command is the Windows key. Each combination has its own thread, as Windows requires. */
class WindowsHotkeys : GlobalHotkeys {
    override fun events(hotkey: Hotkey): Flow<HotkeyEvent> = register(TALK, hotkey)

    override fun pauseSpeech(hotkey: Hotkey): Flow<Unit> =
        register(PAUSE, hotkey).filter { it == HotkeyEvent.PRESSED }.map {}

    private fun register(id: Int, hotkey: Hotkey): Flow<HotkeyEvent> = callbackFlow {
        val active = AtomicBoolean(true)
        val worker = thread(isDaemon = true, name = "pet-hotkey-$id") {
            val user = User32.instance
            val key = virtualKey(hotkey.key)
            if (!user.RegisterHotKey(null, id, modifierMask(hotkey) or NO_REPEAT, key)) {
                System.err.println("Não foi possível registrar o atalho ${hotkey.label}")
                return@thread
            }
            try {
                val message = Message()
                var held = false
                while (active.get()) {
                    while (user.PeekMessageW(message, null, HOTKEY_MESSAGE, HOTKEY_MESSAGE, REMOVE)) {
                        held = true
                        trySend(HotkeyEvent.PRESSED)
                    }
                    // Windows reports only the press, so the release is watched.
                    if (held && user.GetAsyncKeyState(key).toInt() and DOWN == 0) {
                        held = false
                        trySend(HotkeyEvent.RELEASED)
                    }
                    Thread.sleep(POLL_MILLIS)
                }
            } finally {
                user.UnregisterHotKey(null, id)
            }
        }
        awaitClose {
            active.set(false)
            // The next registration may reuse the id, so this one must be gone first.
            worker.join(JOIN_MILLIS)
        }
    }

    private companion object {
        const val TALK = 1
        const val PAUSE = 2
        const val NO_REPEAT = 0x4000
        const val HOTKEY_MESSAGE = 0x0312
        const val REMOVE = 1
        const val DOWN = 0x8000
        const val POLL_MILLIS = 20L
        const val JOIN_MILLIS = 500L
    }
}

internal fun modifierMask(hotkey: Hotkey): Int = hotkey.modifiers.fold(0) { mask, modifier ->
    mask or when (modifier) {
        HotkeyModifier.OPTION -> 0x1
        HotkeyModifier.CONTROL -> 0x2
        HotkeyModifier.SHIFT -> 0x4
        HotkeyModifier.COMMAND -> 0x8
    }
}

internal fun virtualKey(key: HotkeyKey): Int = when {
    key == HotkeyKey.SPACE -> 0x20
    key == HotkeyKey.LEFT -> 0x25
    key == HotkeyKey.UP -> 0x26
    key == HotkeyKey.RIGHT -> 0x27
    key == HotkeyKey.DOWN -> 0x28
    key in HotkeyKey.F1..HotkeyKey.F12 -> 0x70 + (key.ordinal - HotkeyKey.F1.ordinal)
    // Letters and digits use the code of the character itself.
    else -> key.label.single().code
}
