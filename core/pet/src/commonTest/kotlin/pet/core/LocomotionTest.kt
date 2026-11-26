package pet.core

import pet.domain.Body
import pet.domain.MovementGoal
import pet.domain.Point
import pet.domain.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class LocomotionTest {
    private val locomotion = PlaneLocomotion()
    private val area = Rect(0.0, 0.0, 1000.0, 700.0)

    private fun run(start: Body, goal: MovementGoal, steps: Int): Body =
        (1..steps).fold(start) { body, _ -> locomotion.step(body, goal, area, 96.0, 1.0, 16.milliseconds) }

    @Test
    fun walksDiagonallyToTheTargetAndStops() {
        val goal = MovementGoal.WalkTo(Point(200.0, 600.0))
        val body = run(Body(Point(100.0, 700.0)), goal, 300)
        assertTrue(locomotion.hasArrived(body, goal))
        assertTrue(body.facingRight)
    }

    @Test
    fun walkingStraightUpKeepsFacingTheSameWay() {
        val body = run(Body(Point(100.0, 700.0), facingRight = false), MovementGoal.WalkTo(Point(100.0, 300.0)), 20)
        assertTrue(body.position.y < 700.0)
        assertFalse(body.facingRight)
    }

    @Test
    fun jumpRisesAboveTheSameSpotAndComesBack() {
        val up = run(Body(Point(100.0, 400.0)), MovementGoal.Jump, 3)
        assertTrue(up.height > 0.0)
        val landed = run(up, MovementGoal.Stay, 120)
        assertTrue(landed.grounded)
        assertEquals(Point(100.0, 400.0), landed.position)
    }

    @Test
    fun staysInsideTheScreen() {
        val body = run(Body(Point(60.0, 150.0)), MovementGoal.RunTo(Point(-500.0, -500.0)), 100)
        assertEquals(48.0, body.position.x, 1.5)
        assertEquals(96.0, body.position.y, 1.5)
    }
}
