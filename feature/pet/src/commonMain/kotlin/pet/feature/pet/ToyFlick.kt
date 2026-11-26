package pet.feature.pet

import pet.domain.Point
import kotlin.math.hypot

/** Measures how fast the pointer was going when it let the toy go. */
class ToyFlick {
    private val samples = ArrayDeque<Pair<Long, Point>>()

    fun start(at: Point, millis: Long) {
        samples.clear()
        samples.addLast(millis to at)
    }

    fun move(to: Point, millis: Long) {
        samples.addLast(millis to to)
        while (samples.size > 1 && millis - samples.first().first > WINDOW_MILLIS) samples.removeFirst()
    }

    /** Pixels per second, or null for a plain click or a toy let go without a swing. */
    fun release(at: Point, millis: Long): Point? {
        move(at, millis)
        val (since, from) = samples.first()
        samples.clear()
        val elapsed = millis - since
        if (elapsed <= 0) return null
        val velocity = Point((at.x - from.x) * 1000 / elapsed, (at.y - from.y) * 1000 / elapsed)
        return velocity.takeIf { hypot(it.x, it.y) >= MIN_SPEED }
    }

    private companion object {
        const val WINDOW_MILLIS = 120L
        const val MIN_SPEED = 150.0
    }
}
