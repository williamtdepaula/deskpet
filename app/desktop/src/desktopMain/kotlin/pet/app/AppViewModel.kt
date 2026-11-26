package pet.app

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.Point

data class AppUiState(
    val paused: Boolean = false,
    val settingsOpen: Boolean = false,
    val debugOpen: Boolean = false,
    val menuAt: Point? = null,
    /** What the pointer is resting on, if it shows the pet's mood. */
    val hovered: HoverTarget? = null,
)

enum class HoverTarget { PET, HOUSE }

class AppViewModel(private val pet: PetRuntime, private val scope: CoroutineScope) : ViewModel() {
    private val mutableState = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = mutableState.asStateFlow()

    init {
        scope.launch {
            pet.snapshot.map { it.quiet }.distinctUntilChanged().collect { quiet ->
                if (quiet) mutableState.update { it.copy(settingsOpen = false, debugOpen = false, menuAt = null, hovered = null) }
            }
        }
    }

    fun feed() = act(PetInput.Feed)
    fun call() = act(PetInput.CallTo(null))
    fun goHome() = act(PetInput.GoHome)
    fun throwToy() = act(PetInput.ThrowToy())
    fun play() = act(PetInput.Play)
    fun startQuiet() = act(PetInput.StartQuiet)
    fun endQuiet() = act(PetInput.EndQuiet)

    fun setPaused(paused: Boolean) {
        if (paused == state.value.paused) return
        mutableState.update { it.copy(paused = paused, menuAt = null) }
        if (paused) scope.launch { pet.stop() } else pet.start()
    }

    fun hover(target: HoverTarget) = unlessQuiet { it.copy(hovered = target) }
    /** Ignored when the pointer has already moved on to something else. */
    fun unhover(target: HoverTarget) = mutableState.update { if (it.hovered == target) it.copy(hovered = null) else it }

    fun openMenu(at: Point) = unlessQuiet { it.copy(menuAt = at) }
    fun closeMenu() = mutableState.update { it.copy(menuAt = null) }
    fun showSettings(open: Boolean) = unlessQuiet { it.copy(settingsOpen = open, menuAt = null) }
    fun showDebug(open: Boolean) = unlessQuiet { it.copy(debugOpen = open) }

    fun quit(exit: () -> Unit) {
        scope.launch {
            try {
                if (!state.value.paused) pet.stop()
            } finally {
                exit()
            }
        }
    }

    private fun unlessQuiet(change: (AppUiState) -> AppUiState) {
        if (!pet.snapshot.value.quiet) mutableState.update(change)
    }

    private fun act(input: PetInput) {
        setPaused(false)
        closeMenu()
        pet.send(input)
    }
}
