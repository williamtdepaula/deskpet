package pet.core

import pet.domain.Body
import pet.domain.Locomotion
import pet.domain.MovementGoal
import pet.domain.Point
import pet.domain.Rect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** Walks freely over the whole screen, seen as a floor; jumps rise above that floor and come back to it. */
class PlaneLocomotion : Locomotion {
    override fun step(
        body: Body,
        goal: MovementGoal,
        area: Rect,
        petSize: Double,
        speedScale: Double,
        dt: Duration,
    ): Body {
        val seconds = dt.toDouble(DurationUnit.SECONDS).coerceIn(0.0, MAX_STEP)
        var velocity = if (body.grounded) Point(0.0, 0.0) else body.velocity
        var move = Point(velocity.x * seconds, velocity.y * seconds)
        var facingRight = body.facingRight

        val target = goal.target()?.let { area.clampFeet(it, petSize) }
        if (body.grounded && target != null) {
            val dx = target.x - body.position.x
            val dy = target.y - body.position.y
            val distance = hypot(dx, dy)
            if (distance > ARRIVAL) {
                val speed = (if (goal is MovementGoal.RunTo) RUN_SPEED else WALK_SPEED) * speedScale
                val share = (speed * seconds).coerceAtMost(distance) / distance
                move = Point(dx * share, dy * share)
                velocity = Point(dx / distance * speed, dy / distance * speed)
                // Walking almost straight up or down keeps the side it was facing.
                if (abs(dx) > ARRIVAL) facingRight = dx > 0
            }
        }

        var lift = if (body.grounded) 0.0 else body.lift - GRAVITY * seconds
        if (body.grounded && goal == MovementGoal.Jump) lift = JUMP_SPEED * speedScale
        var height = body.height + lift * seconds
        if (height <= 0 && lift <= 0) {
            height = 0.0
            lift = 0.0
        }
        val position = area.clampFeet(Point(body.position.x + move.x, body.position.y + move.y), petSize)
        return Body(position, velocity, facingRight, height, lift)
    }

    override fun hasArrived(body: Body, goal: MovementGoal): Boolean {
        val target = goal.target() ?: return body.grounded
        return body.grounded && hypot(target.x - body.position.x, target.y - body.position.y) <= ARRIVAL
    }

    private fun MovementGoal.target(): Point? = when (this) {
        is MovementGoal.WalkTo -> to
        is MovementGoal.RunTo -> to
        MovementGoal.Stay, MovementGoal.Jump -> null
    }

    private companion object {
        const val WALK_SPEED = 55.0
        const val RUN_SPEED = 170.0
        const val JUMP_SPEED = 360.0
        const val ARRIVAL = 1.5
        const val MAX_STEP = 0.05
    }
}

private const val GRAVITY = 1800.0

/** The nearest spot where a pet of [size], standing on its feet, is entirely inside the area. */
fun Rect.clampFeet(feet: Point, size: Double): Point {
    val minX = left + size / 2
    val minY = (top + size).coerceAtMost(bottom)
    return Point(
        feet.x.coerceIn(minX, (right - size / 2).coerceAtLeast(minX)),
        feet.y.coerceIn(minY, bottom),
    )
}

/** A leap reaching [height] above the floor, keeping whatever way the pet was going. */
fun hop(body: Body, height: Double): Body = body.copy(lift = sqrt(2 * GRAVITY * height))
