package pet.feature.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pet.domain.HotkeyEvent
import kotlin.time.Duration.Companion.milliseconds

/** A tap on the hotkey toggles the panel; holding it records until released. */
class PushToTalk(
    private val scope: CoroutineScope,
    private val onTap: () -> Unit,
    private val onHoldStart: () -> Unit,
    private val onHoldEnd: () -> Unit,
) {
    private var pending: Job? = null
    private var holding = false

    fun handle(event: HotkeyEvent) {
        when (event) {
            HotkeyEvent.PRESSED -> {
                pending?.cancel()
                pending = scope.launch {
                    delay(HOLD)
                    holding = true
                    onHoldStart()
                }
            }
            HotkeyEvent.RELEASED -> {
                pending?.cancel()
                if (holding) onHoldEnd() else onTap()
                holding = false
            }
        }
    }

    private companion object {
        val HOLD = 350.milliseconds
    }
}
