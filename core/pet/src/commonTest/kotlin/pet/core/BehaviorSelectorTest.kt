package pet.core

import pet.domain.BehaviorContext
import pet.domain.BehaviorId
import pet.domain.Effect
import pet.domain.Mood
import pet.domain.MoodState
import pet.domain.MovementGoal
import pet.domain.PetState
import pet.domain.Point
import pet.domain.Rect
import pet.domain.Species
import pet.domain.SpeciesId
import pet.domain.Timestamp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class BehaviorSelectorTest {
    private val now = Timestamp(1_000_000)
    private val selector = UtilityBehaviorSelector(FakeRandom(0.0))
    private val context = BehaviorContext(
        now = now,
        ground = Rect(0.0, 0.0, 1000.0, 700.0),
        pet = Point(500.0, 700.0),
        petWidth = 96.0,
        home = Point(928.0, 700.0),
        species = Species.of(SpeciesId.DUCK),
    )

    private fun state(mood: Mood = Mood.NEUTRAL, hunger: Double = 0.2, energy: Double = 0.8) =
        PetState.newborn(now).let {
            it.copy(mood = MoodState(mood, now), needs = it.needs.copy(hunger = hunger, energy = energy))
        }

    @Test
    fun lowEnergyGoesHomeToSleep() {
        val plan = selector.select(state(energy = 0.1), context)
        assertEquals(BehaviorId.GO_HOME_AND_SLEEP, plan.id)
        assertEquals(MovementGoal.WalkTo(Point(928.0, 700.0)), plan.movement)
        assertEquals(Effect.ZZZ, plan.effect)
    }

    @Test
    fun foodOnTheFloorIsEatenFirst() {
        val plan = selector.select(state(Mood.FURIOUS, hunger = 0.9), context.copy(food = Point(100.0, 700.0)))
        assertEquals(BehaviorId.EAT, plan.id)
    }

    @Test
    fun hungryPetAsksForFood() =
        assertEquals(BehaviorId.ASK_FOR_FOOD, selector.select(state(hunger = 0.9), context).id)

    @Test
    fun furiousPetThrowsTantrumInTheMiddle() {
        val plan = selector.select(state(Mood.FURIOUS), context)
        assertEquals(BehaviorId.TANTRUM, plan.id)
        assertEquals(MovementGoal.RunTo(Point(500.0, 398.0)), plan.movement)
    }

    @Test
    fun cooldownPreventsRepeating() {
        val cooling = state(Mood.FURIOUS).copy(cooldowns = mapOf(BehaviorId.TANTRUM to now + 5.minutes))
        assertNotEquals(BehaviorId.TANTRUM, selector.select(cooling, context).id)
    }

    @Test
    fun disabledSpecialEventsNeverThrowTantrums() {
        val plan = selector.select(state(Mood.FURIOUS), context.copy(specialEventsFrequency = 0.0))
        assertNotEquals(BehaviorId.TANTRUM, plan.id)
    }

    @Test
    fun melancholicSometimesStandsInTheRain() {
        assertEquals(BehaviorId.SAD_UNDER_RAIN, selector.select(state(Mood.MELANCHOLIC), context).id)
        val unlucky = UtilityBehaviorSelector(FakeRandom(0.99))
        assertNotEquals(BehaviorId.SAD_UNDER_RAIN, unlucky.select(state(Mood.MELANCHOLIC), context).id)
    }

    @Test
    fun watchesTypingWithoutCoveringTheWindow() {
        val window = Rect(300.0, 0.0, 600.0, 700.0)
        val plan = selector.select(state(), context.copy(isTyping = true, focusedWindow = window))
        assertEquals(BehaviorId.WATCH_TYPING, plan.id)
        val x = (plan.movement as MovementGoal.WalkTo).to.x
        assertTrue(x + 48 <= window.left)
    }

    @Test
    fun neverWandersWhileTypingInAFullWidthWindow() {
        val plan = selector.select(state(), context.copy(isTyping = true, focusedWindow = Rect(0.0, 0.0, 1000.0, 700.0)))
        assertTrue(plan.id == BehaviorId.IDLE || plan.id == BehaviorId.SIT)
    }

    @Test
    fun catKeepsItsDistanceFromTheCursor() {
        val cat = context.copy(
            species = Species.of(SpeciesId.CAT),
            cursor = Point(900.0, 100.0),
            specialEventsFrequency = 0.0,
        )
        val bored = state().copy(needs = state().needs.copy(amusement = 0.0))
        val plan = UtilityBehaviorSelector(FakeRandom(0.5)).select(bored, cat)
        assertEquals(BehaviorId.FOLLOW_CURSOR, plan.id)
        assertTrue((plan.movement as MovementGoal.WalkTo).to.x < 800.0)
    }

    @Test
    fun everyMoodGetsShownEveryNowAndThen() {
        Mood.entries.filter { it != Mood.FURIOUS && it != Mood.MELANCHOLIC && it != Mood.RADIANT && it != Mood.SLEEPY }.forEach { mood ->
            val unlucky = UtilityBehaviorSelector(FakeRandom(0.6))
            val plan = unlucky.select(state(mood), context)
            assertEquals(BehaviorId.EMOTE, plan.id, mood.name)
            assertTrue(Emote(plan.animation, plan.effect) in emotesFor(mood))
        }
    }

    @Test
    fun noShowsWhileTypingOrWithSpecialEventsOff() {
        assertNotEquals(BehaviorId.EMOTE, selector.select(state(), context.copy(isTyping = true)).id)
        assertNotEquals(BehaviorId.EMOTE, selector.select(state(), context.copy(specialEventsFrequency = 0.0)).id)
    }
}
