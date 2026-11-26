package pet.core

import pet.domain.Point
import pet.domain.Rect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** A thrown toy on the same floor plane as the pet: [position] is where it touches the floor. */
data class Toy(
    val position: Point,
    val velocity: Point = Point(0.0, 0.0),
    val height: Double = 0.0,
    val lift: Double = 0.0,
) {
    val atRest: Boolean get() = height <= 0.0 && lift <= 0.0 && velocity.x == 0.0 && velocity.y == 0.0
}

private const val TOY_GRAVITY = 1400.0
private const val THROW_LIFT = 420.0
private const val BOUNCE = 0.5
private const val WALL_BOUNCE = 0.6
private const val BOUNCE_GRIP = 0.75
private const val MIN_BOUNCE = 140.0
private const val FRICTION = 2.5
private const val STOPPED = 12.0
private const val MAX_THROW = 1600.0
private const val MAX_TOY_STEP = 0.05

/** Sends the toy flying with [velocity] along the floor. */
fun throwToy(from: Point, velocity: Point): Toy {
    val speed = hypot(velocity.x, velocity.y)
    val share = if (speed > MAX_THROW) MAX_THROW / speed else 1.0
    return Toy(from, Point(velocity.x * share, velocity.y * share), lift = THROW_LIFT)
}

/** A throw whose first bounce is at [target]. */
fun tossToward(from: Point, target: Point): Toy {
    val airTime = 2 * THROW_LIFT / TOY_GRAVITY
    return throwToy(from, Point((target.x - from.x) / airTime, (target.y - from.y) / airTime))
}

/** Flies, bounces and rolls to a stop, never leaving the space a pet of [petSize] can reach. */
fun stepToy(toy: Toy, area: Rect, petSize: Double, dt: Duration): Toy {
    val seconds = dt.toDouble(DurationUnit.SECONDS).coerceIn(0.0, MAX_TOY_STEP)
    var vx = toy.velocity.x
    var vy = toy.velocity.y
    var lift = toy.lift
    var height = toy.height
    if (height > 0 || lift > 0) {
        lift -= TOY_GRAVITY * seconds
        height += lift * seconds
        if (height <= 0) {
            height = 0.0
            if (-lift > MIN_BOUNCE) {
                lift = -lift * BOUNCE
                vx *= BOUNCE_GRIP
                vy *= BOUNCE_GRIP
            } else {
                lift = 0.0
            }
        }
    } else {
        val keep = (1 - FRICTION * seconds).coerceAtLeast(0.0)
        vx *= keep
        vy *= keep
        if (hypot(vx, vy) < STOPPED) {
            vx = 0.0
            vy = 0.0
        }
    }
    val wanted = Point(toy.position.x + vx * seconds, toy.position.y + vy * seconds)
    val position = area.clampFeet(wanted, petSize)
    if (position.x != wanted.x) vx = -vx * WALL_BOUNCE
    if (position.y != wanted.y) vy = -vy * WALL_BOUNCE
    return Toy(position, Point(vx, vy), height, lift)
}
