package pet.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

data class Timestamp(val epochMillis: Long) : Comparable<Timestamp> {
    override fun compareTo(other: Timestamp): Int = epochMillis.compareTo(other.epochMillis)
    operator fun plus(duration: Duration) = Timestamp(epochMillis + duration.inWholeMilliseconds)
    operator fun minus(other: Timestamp): Duration = (epochMillis - other.epochMillis).milliseconds
}

data class Point(val x: Double, val y: Double)

data class Rect(val left: Double, val top: Double, val width: Double, val height: Double) {
    val right: Double get() = left + width
    val bottom: Double get() = top + height
    val centerX: Double get() = left + width / 2
}

interface Clock {
    fun now(): Timestamp
    fun hourOfDay(): Int
    /** Correct for time zones a whole number of hours away from UTC; override for the others. */
    fun minuteOfHour(): Int = ((now().epochMillis / 60_000) % 60).toInt()
}

interface RandomSource {
    fun nextDouble(): Double
}
