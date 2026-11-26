package pet.feature.pet

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSnapshot
import pet.domain.Point
import kotlin.time.Duration

/** The runtime's snapshot is already an immutable UI state, so it is exposed as is. */
class PetViewModel(private val runtime: PetRuntime) : ViewModel() {
    val state: StateFlow<PetSnapshot> = runtime.snapshot
    private val gestures = PetGestureRecognizer()

    fun onFrame(elapsed: Duration) = runtime.advance(elapsed)

    /** [pointer] is where the pointer is on screen; the pet hangs below it while dragged. */
    fun onPress(pointer: Point, millis: Long) = gestures.press(pointer, millis)

    fun onDrag(pointer: Point) = gestures.drag(pointer).forEach { dispatch(it) }

    fun onHold(millis: Long) {
        gestures.holding(millis)?.let { dispatch(it) }
    }

    /** Returns true when the press was a simple click. */
    fun onRelease(): Boolean {
        val gesture = gestures.release() ?: return false
        dispatch(gesture)
        return gesture == Gesture.Click
    }

    fun onHover(x: Double, millis: Long) {
        gestures.hover(x, millis)?.let { dispatch(it) }
    }

    fun onExit() = gestures.exit()

    private val flick = ToyFlick()

    fun onToyPress(pointer: Point, millis: Long) {
        flick.start(pointer, millis)
        runtime.send(PetInput.HoldToy(under(pointer)))
    }

    fun onToyDrag(pointer: Point, millis: Long) {
        flick.move(pointer, millis)
        runtime.send(PetInput.HoldToy(under(pointer)))
    }

    fun onToyRelease(pointer: Point, millis: Long) {
        runtime.send(PetInput.ThrowToy(under(pointer), flick.release(pointer, millis)))
    }

    /** The toy is held by its middle. */
    private fun under(pointer: Point) = Point(pointer.x, pointer.y + state.value.scale * TOY_BELOW_POINTER)

    private fun dispatch(gesture: Gesture) {
        runtime.send(
            when (gesture) {
                Gesture.Click -> PetInput.Poke
                is Gesture.DragStart -> PetInput.DragStart(hanging(gesture.at))
                is Gesture.DragMove -> PetInput.DragMove(hanging(gesture.to))
                Gesture.DragEnd -> PetInput.DragEnd
                Gesture.Stroke -> PetInput.Stroke
            },
        )
    }

    private fun hanging(pointer: Point) = Point(pointer.x, pointer.y + state.value.scale * GRIP_BELOW_POINTER)

    private companion object {
        const val GRIP_BELOW_POINTER = 18
        const val TOY_BELOW_POINTER = 5
    }
}
