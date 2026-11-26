package pet.data

import pet.domain.Hotkey
import pet.domain.HotkeyKey
import pet.domain.HotkeyModifier
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HotkeyTest {
    private fun hotkey(key: HotkeyKey, vararg modifiers: HotkeyModifier) = Hotkey(modifiers.toSet(), key)

    @Test
    fun refusesCombinationsThatWouldGetInTheWay() {
        assertNotNull(hotkey(HotkeyKey.A).problem())
        assertNotNull(hotkey(HotkeyKey.A, HotkeyModifier.SHIFT).problem())
        assertNotNull(hotkey(HotkeyKey.C, HotkeyModifier.COMMAND).problem())
    }

    @Test
    fun acceptsModifiedKeysAndFunctionKeys() {
        assertNull(hotkey(HotkeyKey.SPACE, HotkeyModifier.COMMAND, HotkeyModifier.SHIFT).problem())
        assertNull(hotkey(HotkeyKey.P, HotkeyModifier.OPTION).problem())
        assertNull(hotkey(HotkeyKey.F5).problem())
    }

    @Test
    fun ignoresUnreadableValues() {
        assertNull(Hotkey.decode("OPTION+NOPE"))
        assertNull(Hotkey.decode("HYPER+A"))
        assertNull(Hotkey.decode("A"))
    }
}
