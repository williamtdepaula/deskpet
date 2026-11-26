package pet.core

import pet.domain.Mood
import pet.domain.MoodState
import pet.domain.Needs
import pet.domain.PetEvent
import pet.domain.PetState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class MoodEngineTest {
    private val clock = FakeClock()
    private val engine = DefaultMoodEngine(clock, FakeRandom())

    private fun state(needs: Needs, mood: Mood = Mood.NEUTRAL, heldFor: Int = 60) = PetState.newborn(clock.now())
        .copy(needs = needs, mood = MoodState(mood, clock.now() + (-heldFor).minutes))

    private val average = Needs(0.4, 0.6, 0.5, 0.6)

    @Test
    fun starvingAndNeglectedBecomesFurious() {
        val mood = engine.evaluate(state(Needs(1.0, 0.5, 0.0, 0.5)), emptyList(), clock.now())
        assertEquals(Mood.FURIOUS, mood.current)
    }

    @Test
    fun lateNightMakesSleepy() {
        clock.hour = 3
        assertEquals(Mood.SLEEPY, engine.evaluate(state(average), emptyList(), clock.now()).current)
    }

    @Test
    fun ignoredForHoursBecomesMelancholic() {
        val ignored = state(Needs(0.3, 0.5, 0.15, 0.5)).copy(lastInteractionAt = clock.now() + (-9).hours)
        assertEquals(Mood.MELANCHOLIC, engine.evaluate(ignored, emptyList(), clock.now()).current)
    }

    @Test
    fun freshMoodDoesNotFlipWithoutEvents() {
        val fresh = state(Needs(1.0, 0.5, 0.0, 0.5), Mood.NEUTRAL, heldFor = 0)
        assertEquals(Mood.NEUTRAL, engine.evaluate(fresh, emptyList(), clock.now() + 5.seconds).current)
    }

    @Test
    fun moodHintTakesEffectImmediately() {
        val fresh = state(average, Mood.NEUTRAL, heldFor = 0)
        val mood = engine.evaluate(fresh, listOf(PetEvent.MoodHint(Mood.EXCITED)), clock.now())
        assertEquals(Mood.EXCITED, mood.current)
    }

    @Test
    fun eventPressureFadesOverTime() {
        val first = engine.evaluate(state(average), listOf(PetEvent.TaskFailed), clock.now())
        clock.advance(3.hours)
        val later = engine.evaluate(state(average).copy(mood = first), emptyList(), clock.now())
        assertEquals(null, later.pressure[Mood.MELANCHOLIC])
    }

    @Test
    fun aMoodHeldForLongGivesWayToAnother() {
        val steady = state(average, Mood.HAPPY, heldFor = 10)
        val next = engine.evaluate(steady, emptyList(), clock.now())
        assertNotEquals(Mood.HAPPY, next.current)
        assertEquals(clock.now(), next.since)
    }
}
