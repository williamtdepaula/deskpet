package pet.domain

import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration

/** ATTENTIVE: the chat panel is open and the pet waits beside it. */
enum class ConversationPhase { IDLE, ATTENTIVE, LISTENING, THINKING, TALKING }

data class PetSnapshot(
    val body: Body,
    val animation: Animation,
    val effect: Effect?,
    val behavior: BehaviorId,
    val mood: Mood,
    val needs: Needs,
    val species: SpeciesId,
    /** Screen pixels per sprite pixel. */
    val scale: Double,
    val homeX: Double,
    val groundY: Double,
    val foodY: Double = groundY,
    val foodX: Double? = null,
    /** Nothing makes a sound; everything else carries on. */
    val quiet: Boolean = false,
    /** Paused and hidden: nothing works until the pet is started again. */
    val paused: Boolean = false,
    val isMoving: Boolean = false,
    /** Bottom centre of the toy on screen, wherever it is; null when none is out. */
    val toy: Point? = null,
)

sealed interface PetInput {
    data class DragStart(val at: Point) : PetInput
    data class DragMove(val to: Point) : PetInput
    data object DragEnd : PetInput
    data object Stroke : PetInput
    data object Poke : PetInput
    data object Feed : PetInput
    data object GoHome : PetInput
    data class CallTo(val point: Point?) : PetInput
    /** Mutes every sound until [EndQuiet]. */
    data object StartQuiet : PetInput
    data object EndQuiet : PetInput
    /** A burst of chasing the pointer around. */
    data object Play : PetInput
    /** The user picked the toy up and is holding it at [at]. */
    data class HoldToy(val at: Point) : PetInput
    /** Throws the toy. Without a [velocity] it flies to a spot of its own; without [from] it leaves the pointer. */
    data class ThrowToy(val from: Point? = null, val velocity: Point? = null) : PetInput
    data class Conversation(val phase: ConversationPhase, val confused: Boolean = false) : PetInput
    data class Event(val event: PetEvent) : PetInput
}

interface PetRuntime {
    val snapshot: StateFlow<PetSnapshot>
    fun send(input: PetInput)
    /** Advances physics; only needs to be called while [PetSnapshot.isMoving]. */
    fun advance(dt: Duration)
    fun start()
    suspend fun stop()
}
