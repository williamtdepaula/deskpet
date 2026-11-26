package pet.core

import pet.domain.Mood
import pet.domain.MoodEngine
import pet.domain.MoodState
import pet.domain.Clock
import pet.domain.PetEvent
import pet.domain.PetState
import pet.domain.RandomSource
import pet.domain.Sky
import pet.domain.Timestamp
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit
import kotlin.math.pow

class DefaultMoodEngine(private val clock: Clock, private val random: RandomSource) : MoodEngine {
    private var lastEvaluation: Timestamp? = null

    override fun evaluate(state: PetState, events: List<PetEvent>, now: Timestamp): MoodState {
        val pressure = events.fold(decayed(state.mood.pressure, now), ::apply)
        lastEvaluation = now

        val scores = Mood.entries.associateWith { mood ->
            baseScore(mood, state, now) + (pressure[mood] ?: 0.0) + random.nextDouble() * JITTER
        }
        val best = scores.maxBy { it.value }.key
        val current = state.mood.current

        val hinted = events.any { it is PetEvent.MoodHint && it.mood == best }
        val settled = now - state.mood.since >= MIN_DURATION
        val clearlyBetter = scores.getValue(best) - scores.getValue(current) > HYSTERESIS
        val shouldSwitch = best != current && clearlyBetter && (settled || hinted || events.isNotEmpty())

        return when {
            shouldSwitch -> MoodState(best, now, pressure)
            events.isEmpty() && now - state.mood.since >= RESTLESS_AFTER -> changeOfHeart(current, pressure, now)
            else -> state.mood.copy(pressure = pressure)
        }
    }

    /**
     * A mood held too long gives way to another for no particular reason. The extra pressure keeps the new
     * one around for a few minutes before needs and past events take over again.
     */
    private fun changeOfHeart(current: Mood, pressure: Map<Mood, Double>, now: Timestamp): MoodState {
        val next = random.pick(PASSING_MOODS.filter { it != current })
        // Old pressure is halved, or a much petted pet would swing straight back.
        val eased = pressure.mapValues { it.value * 0.5 }
        return MoodState(next, now, eased + (next to PASSING_PRESSURE))
    }

    private fun decayed(pressure: Map<Mood, Double>, now: Timestamp): Map<Mood, Double> {
        val elapsed = lastEvaluation?.let { now - it } ?: return pressure
        val factor = 0.5.pow(elapsed.toDouble(DurationUnit.MINUTES) / HALF_LIFE_MINUTES)
        return pressure.mapValues { it.value * factor }.filterValues { it > 0.02 }
    }

    private fun apply(pressure: Map<Mood, Double>, event: PetEvent): Map<Mood, Double> {
        val deltas = when (event) {
            PetEvent.Petted -> mapOf(Mood.AFFECTIONATE to 0.35, Mood.HAPPY to 0.2, Mood.FURIOUS to -0.5, Mood.GRUMPY to -0.3)
            PetEvent.Fed -> mapOf(Mood.HAPPY to 0.4, Mood.FURIOUS to -0.4, Mood.GRUMPY to -0.3)
            PetEvent.Thanked -> mapOf(Mood.RADIANT to 0.45, Mood.AFFECTIONATE to 0.2)
            PetEvent.TaskFailed -> mapOf(Mood.MELANCHOLIC to 0.45, Mood.GRUMPY to 0.2)
            PetEvent.Dragged -> mapOf(Mood.GRUMPY to 0.15)
            PetEvent.Played -> mapOf(Mood.EXCITED to 0.35, Mood.HAPPY to 0.2, Mood.BORED to -0.5, Mood.MELANCHOLIC to -0.2)
            is PetEvent.MoodHint -> mapOf(event.mood to 0.8)
            is PetEvent.WeatherFelt -> weatherPull(event)
        }
        return deltas.entries.fold(pressure) { acc, (mood, delta) ->
            acc + (mood to ((acc[mood] ?: 0.0) + delta).coerceIn(-1.0, 1.0))
        }
    }

    /** A nudge that fades like any other, so care and play still win on a rainy day. */
    private fun weatherPull(weather: PetEvent.WeatherFelt): Map<Mood, Double> = when (weather.sky) {
        Sky.CLEAR -> if (weather.isDay) mapOf(Mood.RADIANT to 0.6, Mood.HAPPY to -0.15) else emptyMap()
        Sky.RAIN, Sky.STORM -> mapOf(Mood.MELANCHOLIC to 0.6, Mood.HAPPY to -0.2, Mood.RADIANT to -0.2)
        Sky.DRIZZLE -> mapOf(Mood.MELANCHOLIC to 0.4, Mood.HAPPY to -0.1)
        Sky.SNOW -> mapOf(Mood.EXCITED to 0.5)
        Sky.CLOUDY, Sky.FOG -> emptyMap()
    }

    private fun baseScore(mood: Mood, state: PetState, now: Timestamp): Double {
        val needs = state.needs
        val ignoredHours = (now - state.lastInteractionAt).toDouble(DurationUnit.HOURS)
        val wellbeing = ((1 - needs.hunger) + needs.energy + needs.affection + needs.amusement) / 4
        val night = clock.hourOfDay() < 6 || clock.hourOfDay() >= 23
        return when (mood) {
            Mood.RADIANT -> ramp(wellbeing, 0.75, 1.0) * 0.8
            Mood.HAPPY -> wellbeing * 0.6
            Mood.NEUTRAL -> 0.35
            Mood.MELANCHOLIC -> ramp(0.4 - needs.affection, 0.0, 0.4) * 0.7 + ramp(ignoredHours, 2.0, 8.0) * 0.4
            Mood.GRUMPY -> ramp(needs.hunger, 0.6, 0.95) * 0.75
            Mood.FURIOUS -> ramp(needs.hunger, 0.85, 1.0) * ramp(0.4 - needs.affection, 0.0, 0.4) * 1.1
            Mood.BORED -> ramp(0.5 - needs.amusement, 0.0, 0.5) * 0.75
            Mood.SLEEPY -> ramp(0.35 - needs.energy, 0.0, 0.35) * 0.9 + if (night) 0.65 else 0.0
            Mood.EXCITED -> ramp(needs.energy, 0.8, 1.0) * ramp(needs.amusement, 0.7, 1.0) * 0.65
            Mood.AFFECTIONATE -> ramp(needs.affection, 0.85, 1.0) * 0.6
        }
    }

    private fun ramp(value: Double, from: Double, to: Double) = ((value - from) / (to - from)).coerceIn(0.0, 1.0)

    private companion object {
        val MIN_DURATION = 3.minutes
        const val HYSTERESIS = 0.15
        const val JITTER = 0.08
        const val HALF_LIFE_MINUTES = 15.0
        val RESTLESS_AFTER = 6.minutes
        const val PASSING_PRESSURE = 0.8
        /** Good moods appear twice, so they come up twice as often. */
        val PASSING_MOODS = listOf(
            Mood.HAPPY, Mood.HAPPY, Mood.EXCITED, Mood.EXCITED, Mood.AFFECTIONATE, Mood.AFFECTIONATE,
            Mood.RADIANT, Mood.NEUTRAL, Mood.BORED, Mood.MELANCHOLIC, Mood.GRUMPY,
        )
    }
}
