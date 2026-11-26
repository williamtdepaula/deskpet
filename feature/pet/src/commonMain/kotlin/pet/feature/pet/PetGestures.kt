package pet.feature.pet

import pet.domain.Point
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

sealed interface Gesture {
    data object Click : Gesture
    data class DragStart(val at: Point) : Gesture
    data class DragMove(val to: Point) : Gesture
    data object DragEnd : Gesture
    data object Stroke : Gesture
}

/**
 * Tells clicks, drags and caresses apart. Positions are in screen coordinates,
 * because the window moves together with the pointer while dragging.
 */
class PetGestureRecognizer {
    private var pressedAt: Point? = null
    private var pressedMillis = 0L
    private var dragging = false
    private var held = false

    private var hoverX: Double? = null
    private var direction = 0.0
    private var travel = 0.0
    private val reversals = ArrayDeque<Long>()

    fun press(at: Point, millis: Long) {
        pressedAt = at
        pressedMillis = millis
        dragging = false
        held = false
    }

    fun drag(to: Point): List<Gesture> {
        val start = pressedAt ?: return emptyList()
        if (!dragging && hypot(to.x - start.x, to.y - start.y) < DRAG_THRESHOLD) return emptyList()
        if (dragging) return listOf(Gesture.DragMove(to))
        dragging = true
        return listOf(Gesture.DragStart(to))
    }

    /** Call periodically while pressed: holding still is a caress. */
    fun holding(millis: Long): Gesture? {
        if (pressedAt == null || dragging || millis - pressedMillis < HOLD_MILLIS) return null
        held = true
        return Gesture.Stroke
    }

    fun release(): Gesture? {
        val pressed = pressedAt != null
        pressedAt = null
        return when {
            dragging -> Gesture.DragEnd.also { dragging = false }
            pressed && !held -> Gesture.Click
            else -> null
        }
    }

    fun hover(x: Double, millis: Long): Gesture? {
        val previous = hoverX
        hoverX = x
        if (previous == null || pressedAt != null) return null
        val delta = x - previous
        if (abs(delta) < 1.0) return null
        if (direction != 0.0 && sign(delta) != direction) {
            if (travel >= MIN_SWING) reversals.addLast(millis)
            travel = 0.0
        }
        direction = sign(delta)
        travel += abs(delta)
        while (reversals.isNotEmpty() && millis - reversals.first() > STROKE_WINDOW_MILLIS) reversals.removeFirst()
        return if (reversals.size >= REVERSALS) Gesture.Stroke.also { reversals.clear() } else null
    }

    fun exit() {
        hoverX = null
        direction = 0.0
        travel = 0.0
        reversals.clear()
    }

    private companion object {
        const val DRAG_THRESHOLD = 5.0
        const val HOLD_MILLIS = 600L
        const val MIN_SWING = 12.0
        const val STROKE_WINDOW_MILLIS = 1500L
        const val REVERSALS = 3
    }
}
