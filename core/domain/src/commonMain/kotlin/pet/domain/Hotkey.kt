package pet.domain

/** Declared in the order macOS writes them. */
enum class HotkeyModifier(val symbol: String) { CONTROL("⌃"), OPTION("⌥"), SHIFT("⇧"), COMMAND("⌘") }

enum class HotkeyKey(val label: String) {
    SPACE("Espaço"),
    A("A"), B("B"), C("C"), D("D"), E("E"), F("F"), G("G"), H("H"), I("I"), J("J"), K("K"), L("L"), M("M"),
    N("N"), O("O"), P("P"), Q("Q"), R("R"), S("S"), T("T"), U("U"), V("V"), W("W"), X("X"), Y("Y"), Z("Z"),
    DIGIT_0("0"), DIGIT_1("1"), DIGIT_2("2"), DIGIT_3("3"), DIGIT_4("4"),
    DIGIT_5("5"), DIGIT_6("6"), DIGIT_7("7"), DIGIT_8("8"), DIGIT_9("9"),
    F1("F1"), F2("F2"), F3("F3"), F4("F4"), F5("F5"), F6("F6"),
    F7("F7"), F8("F8"), F9("F9"), F10("F10"), F11("F11"), F12("F12"),
    LEFT("←"), RIGHT("→"), UP("↑"), DOWN("↓");

    /** Function keys type nothing, so they may be a shortcut on their own. */
    val standsAlone: Boolean get() = this in F1..F12
}

/** A system wide key combination. */
data class Hotkey(val modifiers: Set<HotkeyModifier>, val key: HotkeyKey) {
    val label: String
        get() {
            val symbols = HotkeyModifier.entries.filter { it in modifiers }.joinToString("") { it.symbol }
            return if (symbols.isEmpty()) key.label else "$symbols ${key.label}"
        }

    /** Why this combination cannot be used, or null when it can. */
    fun problem(): String? = when {
        !key.standsAlone && modifiers.none { it != HotkeyModifier.SHIFT } ->
            "Use ⌃, ⌥ ou ⌘ junto da tecla, senão ela deixaria de digitar."
        modifiers == setOf(HotkeyModifier.COMMAND) ->
            "⌘ com uma só tecla é usado pelo sistema e pelos apps (copiar, colar, Spotlight). Junte ⌃, ⌥ ou ⇧."
        else -> null
    }

    fun encode(): String = (HotkeyModifier.entries.filter { it in modifiers }.map { it.name } + key.name).joinToString("+")

    companion object {
        val TALK = Hotkey(setOf(HotkeyModifier.OPTION), HotkeyKey.SPACE)
        val PAUSE_SPEECH = Hotkey(setOf(HotkeyModifier.OPTION), HotkeyKey.P)

        /** The names saved when there were only three choices. */
        private val OLD_NAMES = mapOf(
            "OPTION_SPACE" to TALK,
            "CONTROL_OPTION_SPACE" to
                Hotkey(setOf(HotkeyModifier.CONTROL, HotkeyModifier.OPTION), HotkeyKey.SPACE),
            "COMMAND_SHIFT_SPACE" to Hotkey(setOf(HotkeyModifier.COMMAND, HotkeyModifier.SHIFT), HotkeyKey.SPACE),
        )

        fun decode(text: String): Hotkey? {
            OLD_NAMES[text]?.let { return it }
            val parts = text.split("+")
            val key = HotkeyKey.entries.find { it.name == parts.last() } ?: return null
            val modifiers = parts.dropLast(1).map { name -> HotkeyModifier.entries.find { it.name == name } ?: return null }
            return Hotkey(modifiers.toSet(), key).takeIf { it.problem() == null }
        }
    }
}
