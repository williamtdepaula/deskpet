package pet.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import pet.domain.WeatherReport
import pet.domain.Weather
import pet.domain.Sky
import pet.domain.Mood
import pet.domain.Animation
import pet.domain.BehaviorId
import pet.domain.ConversationPhase
import pet.domain.Effect
import pet.domain.PetInput
import pet.domain.Point
import pet.domain.QuietReason
import pet.domain.Rect
import pet.domain.SpeciesId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class PetRuntimeTest {
    private val clock = FakeClock()
    private val screen = FakeScreen()
    private val states = FakeStates()
    private val random = FakeRandom(0.5)
    private val sounds = FakeSounds()
    private val weather = FakeWeather()
    private val input = FakeInput()

    private fun TestScope.runtime() = DefaultPetRuntime(
        DefaultNeedsSimulator(), DefaultMoodEngine(clock, random), UtilityBehaviorSelector(random),
        PlaneLocomotion(), states, FakeSettings(), screen, input, FakeWindows(), FakeNotifier(), sounds, weather, clock,
        random,
        backgroundScope,
    )

    private fun DefaultPetRuntime.walk(steps: Int = 2000) = repeat(steps) { advance(16.milliseconds) }

    private fun TestScope.pass(seconds: Int) = repeat(seconds) {
        clock.advance(1.seconds)
        advanceTimeBy(1.seconds)
        runCurrent()
    }

    @Test
    fun draggedPetStaysWhereItIsDropped() = runTest {
        val pet = runtime()
        pet.send(PetInput.DragStart(Point(300.0, 200.0)))
        assertEquals(Animation.DRAGGED, pet.snapshot.value.animation)
        assertEquals(Effect.SWEAT, pet.snapshot.value.effect)
        pet.send(PetInput.DragEnd)
        assertEquals(Point(300.0, 200.0), pet.snapshot.value.body.position)
        assertFalse(pet.snapshot.value.isMoving)
    }

    @Test
    fun feedingWalksToTheFoodAndEatsIt() = runTest {
        val pet = runtime()
        pet.start()
        runCurrent()
        val hunger = pet.snapshot.value.needs.hunger
        pet.send(PetInput.Feed)
        assertEquals(BehaviorId.EAT, pet.snapshot.value.behavior)
        pet.walk()
        assertEquals(Animation.EAT, pet.snapshot.value.animation)
        pass(7)
        assertNull(pet.snapshot.value.foodX)
        assertTrue(pet.snapshot.value.needs.hunger < hunger)
    }

    private val dock = Rect(400.0, 745.0, 640.0, 80.0)

    /** Walks frame by frame, returning how many times the pet left the floor. */
    private fun DefaultPetRuntime.countHops(): Int {
        var hops = 0
        var grounded = snapshot.value.body.grounded
        repeat(2000) {
            advance(16.milliseconds)
            val now = snapshot.value.body.grounded
            if (grounded && !now) hops++
            grounded = now
        }
        return hops
    }

    @Test
    fun walksAnywhereOnTheScreen() = runTest {
        val pet = runtime()
        pet.send(PetInput.CallTo(Point(300.0, 200.0)))
        pet.walk()
        assertEquals(300.0, pet.snapshot.value.body.position.x, 2.0)
        assertEquals(200.0, pet.snapshot.value.body.position.y, 2.0)
    }

    @Test
    fun hopsOntoTheDockAndOffAgain() = runTest {
        screen.dock = dock
        random.value = 0.0
        val pet = runtime()
        pet.send(PetInput.CallTo(Point(100.0, 825.0)))
        assertEquals(2, pet.countHops())
    }

    @Test
    fun sometimesCrossesTheDockWithoutHopping() = runTest {
        screen.dock = dock
        random.value = 0.99
        val pet = runtime()
        pet.send(PetInput.CallTo(Point(100.0, 825.0)))
        assertEquals(0, pet.countHops())
    }

    @Test
    fun pettingMakesASoundButNotOverAndOver() = runTest {
        val pet = runtime()
        pet.send(PetInput.Stroke)
        runCurrent()
        pass(3)
        pet.send(PetInput.Stroke)
        runCurrent()
        assertEquals(listOf(SpeciesId.DUCK), sounds.played)
        assertEquals(listOf(1.0), sounds.volumes)
    }

    @Test
    fun staysSilentDuringQuietTimeAndConversations() = runTest {
        val pet = runtime()
        pet.send(PetInput.Conversation(ConversationPhase.LISTENING))
        pet.send(PetInput.Stroke)
        pet.send(PetInput.Conversation(ConversationPhase.IDLE))
        pet.send(PetInput.StartQuiet)
        pet.send(PetInput.Stroke)
        runCurrent()
        assertTrue(sounds.played.isEmpty())
    }

    @Test
    fun strokingShowsHearts() = runTest {
        val pet = runtime()
        pet.send(PetInput.Stroke)
        assertEquals(Animation.PETTED, pet.snapshot.value.animation)
        assertEquals(Effect.HEARTS, pet.snapshot.value.effect)
    }

    @Test
    fun conversationPhasesDriveTheAnimation() = runTest {
        val pet = runtime()
        pet.send(PetInput.Conversation(ConversationPhase.LISTENING))
        assertEquals(Effect.WAVES, pet.snapshot.value.effect)
        pet.send(PetInput.Conversation(ConversationPhase.THINKING))
        assertEquals(Animation.THINK, pet.snapshot.value.animation)
    }

    @Test
    fun goesQuietForFullscreenAppsAndComesBack() = runTest {
        val pet = runtime()
        pet.start()
        runCurrent()
        screen.reasons = setOf(QuietReason.FULLSCREEN_APP)
        pass(4)
        assertTrue(pet.snapshot.value.quiet)
        screen.reasons = emptySet()
        pass(4)
        assertFalse(pet.snapshot.value.quiet)
    }

    @Test
    fun comingBackByHandHoldsUntilTheScreenIsFreeAgain() = runTest {
        val pet = runtime()
        screen.reasons = setOf(QuietReason.SCREEN_SHARING)
        pet.start()
        runCurrent()
        assertTrue(pet.snapshot.value.quiet)
        pet.send(PetInput.EndQuiet)
        pass(8)
        assertFalse(pet.snapshot.value.quiet)
        screen.reasons = emptySet()
        pass(4)
        screen.reasons = setOf(QuietReason.SCREEN_SHARING)
        pass(4)
        assertTrue(pet.snapshot.value.quiet)
    }

    @Test
    fun manualQuietLastsUntilTheUserComesBack() = runTest {
        val pet = runtime()
        pet.start()
        runCurrent()
        pet.send(PetInput.StartQuiet)
        clock.advance(5.hours)
        pass(8)
        assertTrue(pet.snapshot.value.quiet)
        pet.send(PetInput.EndQuiet)
        assertFalse(pet.snapshot.value.quiet)
    }

    @Test
    fun rainDampensTheMoodWithoutCountingAsCare() = runTest {
        weather.report = WeatherReport.Available(
            Weather("Curitiba", 17.0, 16.0, Sky.RAIN, true, 14.0, 20.0, 100, clock.now()),
        )
        val pet = runtime()
        pet.start()
        runCurrent()
        pass(2)
        assertEquals(Mood.MELANCHOLIC, pet.snapshot.value.mood)
    }

    @Test
    fun timeWhileClosedIsAppliedOnStart() = runTest {
        val first = runtime()
        first.start()
        runCurrent()
        first.stop()
        val saved = states.stored!!
        clock.advance(5.hours)
        val second = runtime()
        second.start()
        runCurrent()
        assertTrue(second.snapshot.value.needs.hunger > saved.needs.hunger)
    }

    @Test
    fun fetchesTheToyAndBringsItToThePointer() = runTest {
        input.position = Point(300.0, 400.0)
        val pet = runtime()
        pet.send(PetInput.ThrowToy())
        assertEquals(BehaviorId.FETCH, pet.snapshot.value.behavior)
        assertTrue(pet.snapshot.value.isMoving)
        pet.walk()
        val after = pet.snapshot.value
        assertEquals(Animation.HAPPY, after.animation)
        assertFalse(after.isMoving)
        assertTrue(abs(after.body.position.x - 300.0) < 70)
        assertTrue(abs(after.toy!!.x - 300.0) < 70)
    }

    @Test
    fun theToyIsPutAwayWhenNobodyThrowsItAgain() = runTest {
        val pet = runtime()
        pet.start()
        runCurrent()
        pet.send(PetInput.ThrowToy(Point(300.0, 400.0)))
        pet.walk()
        pass(25)
        assertNull(pet.snapshot.value.toy)
        assertNotEquals(BehaviorId.FETCH, pet.snapshot.value.behavior)
    }

    @Test
    fun aHeldToyKeepsThePetWaiting() = runTest {
        val pet = runtime()
        pet.send(PetInput.HoldToy(Point(200.0, 300.0)))
        assertEquals(Point(200.0, 300.0), pet.snapshot.value.toy)
        assertEquals(Animation.EXCITED, pet.snapshot.value.animation)
        assertFalse(pet.snapshot.value.isMoving)
    }

    @Test
    fun keepsPlayingDuringQuietTime() = runTest {
        val pet = runtime()
        pet.send(PetInput.StartQuiet)
        pet.send(PetInput.ThrowToy())
        assertEquals(BehaviorId.FETCH, pet.snapshot.value.behavior)
        assertTrue(pet.snapshot.value.isMoving)
    }

    @Test
    fun callingThePetKeepsItMuted() = runTest {
        val pet = runtime()
        pet.send(PetInput.StartQuiet)
        pet.send(PetInput.CallTo(Point(300.0, 200.0)))
        assertTrue(pet.snapshot.value.quiet)
        assertTrue(pet.snapshot.value.isMoving)
    }

    @Test
    fun pausingStandsStillAndSilentUntilStartedAgain() = runTest {
        val pet = runtime()
        pet.start()
        runCurrent()
        pet.send(PetInput.CallTo(Point(300.0, 200.0)))
        pet.stop()
        assertTrue(pet.snapshot.value.paused)
        assertFalse(pet.snapshot.value.isMoving)
        pet.send(PetInput.Stroke)
        runCurrent()
        assertTrue(sounds.played.isEmpty())
        pet.start()
        assertFalse(pet.snapshot.value.paused)
    }

    @Test
    fun draggingThePetEndsTheGame() = runTest {
        val pet = runtime()
        pet.send(PetInput.ThrowToy(Point(300.0, 400.0)))
        pet.send(PetInput.DragStart(Point(100.0, 200.0)))
        assertNull(pet.snapshot.value.toy)
    }

    @Test
    fun chasesThePointerForAFewSecondsThenGivesUp() = runTest {
        val pet = runtime()
        pet.start()
        runCurrent()
        input.position = Point(300.0, 400.0)
        pet.send(PetInput.Play)
        runCurrent()
        input.moves.emit(Point(900.0, 500.0))
        runCurrent()
        pet.walk(200)
        assertEquals(BehaviorId.CHASE_MOUSE, pet.snapshot.value.behavior)
        assertTrue(abs(pet.snapshot.value.body.position.x - 900.0) < 70)
        pass(9)
        assertNotEquals(BehaviorId.CHASE_MOUSE, pet.snapshot.value.behavior)
    }
}
