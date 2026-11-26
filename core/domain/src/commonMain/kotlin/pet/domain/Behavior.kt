package pet.domain

import kotlin.time.Duration

enum class BehaviorId {
    WANDER, IDLE, SIT, GO_HOME_AND_SLEEP, ASK_FOR_FOOD, EAT, TANTRUM, SAD_UNDER_RAIN,
    HAPPY_SUN, BORED, GRUMPY, FOLLOW_CURSOR, WATCH_TYPING,
    /** Only starts when the user throws the toy. */
    FETCH,
    CHASE_MOUSE, ZOOMIES, CHASE_TAIL,
    /** A short show of the current mood, on the spot. */
    EMOTE
}

sealed interface MovementGoal {
    data object Stay : MovementGoal
    data class WalkTo(val to: Point) : MovementGoal
    data class RunTo(val to: Point) : MovementGoal
    data object Jump : MovementGoal
}

/** [animation] and [effect] apply once the pet has arrived; while travelling it walks or runs. */
data class BehaviorPlan(
    val id: BehaviorId,
    val animation: Animation,
    val effect: Effect?,
    val movement: MovementGoal,
    val duration: Duration,
)

data class BehaviorContext(
    val now: Timestamp,
    val ground: Rect,
    val pet: Point,
    val petWidth: Double,
    val home: Point,
    val species: Species,
    val isTyping: Boolean = false,
    val userIdleFor: Duration = Duration.ZERO,
    val cursor: Point? = null,
    val focusedWindow: Rect? = null,
    val food: Point? = null,
    val specialEventsFrequency: Double = 0.5,
    val currentBehavior: BehaviorId? = null,
)

data class Body(
    val position: Point,
    val velocity: Point = Point(0.0, 0.0),
    val facingRight: Boolean = true,
    /** How far above the floor the pet is while jumping. */
    val height: Double = 0.0,
    /** Upward speed of a jump. */
    val lift: Double = 0.0,
) {
    val grounded: Boolean get() = height <= 0.0 && lift <= 0.0
}

interface NeedsSimulator {
    fun simulate(state: PetState, elapsed: Duration): PetState
    fun react(needs: Needs, event: PetEvent): Needs
}

interface MoodEngine {
    fun evaluate(state: PetState, events: List<PetEvent>, now: Timestamp): MoodState
}

interface BehaviorSelector {
    fun select(state: PetState, context: BehaviorContext): BehaviorPlan
    fun cooldownFor(behavior: BehaviorId, specialEventsFrequency: Double): Duration
}

interface Locomotion {
    /** [Body.position] is the point between the pet's feet, anywhere on [area]. */
    fun step(body: Body, goal: MovementGoal, area: Rect, petSize: Double, speedScale: Double, dt: Duration): Body
    fun hasArrived(body: Body, goal: MovementGoal): Boolean
}
