package pet.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pet.domain.Hotkey
import pet.domain.HotkeyKey
import pet.domain.HotkeyModifier
import pet.domain.Settings

/** The shortcuts the user can choose. */
enum class HotkeySlot(
    val title: String,
    val default: Hotkey,
    val read: (Settings) -> Hotkey,
    val write: (Settings, Hotkey) -> Settings,
) {
    TALK("Falar (segure enquanto fala)", Hotkey.TALK, { it.hotkey }, { s, h -> s.copy(hotkey = h) }),
    PAUSE(
        "Pausar a fala", Hotkey.PAUSE_SPEECH, { it.pauseHotkey }, { s, h -> s.copy(pauseHotkey = h) },
    ),
}

class HotkeyRecorder(
    val recording: HotkeySlot? = null,
    val problem: String? = null,
    val onRecord: (HotkeySlot) -> Unit = {},
    val onCapture: (Hotkey) -> Unit = {},
    val onCancel: () -> Unit = {},
)

private val KEYS: Map<Key, HotkeyKey> = listOf(
    Key.Spacebar,
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
    Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine,
    Key.F1, Key.F2, Key.F3, Key.F4, Key.F5, Key.F6, Key.F7, Key.F8, Key.F9, Key.F10, Key.F11, Key.F12,
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
).zip(HotkeyKey.entries).toMap()

/** The combination a key press stands for, or null for keys that cannot be a shortcut, modifiers included. */
fun hotkeyOf(key: Key, control: Boolean, option: Boolean, shift: Boolean, command: Boolean): Hotkey? {
    val pressed = KEYS[key] ?: return null
    val modifiers = listOfNotNull(
        HotkeyModifier.CONTROL.takeIf { control },
        HotkeyModifier.OPTION.takeIf { option },
        HotkeyModifier.SHIFT.takeIf { shift },
        HotkeyModifier.COMMAND.takeIf { command },
    )
    return Hotkey(modifiers.toSet(), pressed)
}

private fun hotkeyOf(event: KeyEvent) =
    hotkeyOf(event.key, event.isCtrlPressed, event.isAltPressed, event.isShiftPressed, event.isMetaPressed)

@Composable
fun Hotkeys(settings: Settings, recorder: HotkeyRecorder, onChange: ((Settings) -> Settings) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Atalhos do teclado", fontWeight = FontWeight.Bold)
        HotkeySlot.entries.forEach { slot ->
            val current = slot.read(settings)
            val recording = recorder.recording == slot
            val taken = HotkeySlot.entries.any { it != slot && it.read(settings) == slot.default }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(slot.title, Modifier.weight(1f).padding(end = 8.dp))
                HotkeyField(current, recording, { recorder.onRecord(slot) }, recorder)
                TextButton(
                    onClick = {
                        recorder.onCancel()
                        onChange { slot.write(it, slot.default) }
                    },
                    enabled = current != slot.default && !taken,
                ) { Text("Padrão") }
            }
        }
        recorder.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        Text(
            "Clique no atalho e aperte a nova combinação (Esc cancela). Se não funcionar, outro app ou o macOS " +
                "já pode estar usando essa combinação.",
            fontSize = 12.sp,
        )
    }
}

/** Shows a shortcut; once clicked, the next combination pressed replaces it. */
@Composable
private fun HotkeyField(current: Hotkey, recording: Boolean, onClick: () -> Unit, recorder: HotkeyRecorder) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(recording) { if (recording) focus.requestFocus() }
    val shape = RoundedCornerShape(8.dp)
    val color = if (recording) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Text(
        if (recording) "Aperte as teclas…" else current.label,
        Modifier.widthIn(min = 150.dp)
            .border(if (recording) 2.dp else 1.dp, color, shape)
            .background(Color.Transparent, shape)
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (!recording) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    if (event.key == Key.Escape) recorder.onCancel() else hotkeyOf(event)?.let(recorder.onCapture)
                }
                true
            }
            .focusable()
            // Not clickable: that would also react to the space bar being recorded.
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        textAlign = TextAlign.Center,
        fontSize = 14.sp,
    )
}
