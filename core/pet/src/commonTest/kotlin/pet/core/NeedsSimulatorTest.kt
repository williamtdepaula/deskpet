package pet.core

import pet.domain.Needs
import pet.domain.PetEvent
import pet.domain.PetState
import pet.domain.Timestamp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

class NeedsSimulatorTest {
    private val simulator = DefaultNeedsSimulator()
    private val state = PetState.newborn(Timestamp(0))

    @Test
    fun needsDriftWithElapsedTime() {
        val later = simulator.simulate(state, 2.hours)
        assertTrue(later.needs.hunger > state.needs.hunger)
        assertTrue(later.needs.energy < state.needs.energy)
        assertTrue(later.needs.affection < state.needs.affection)
        assertEquals(Timestamp(2.hours.inWholeMilliseconds), later.lastSimulatedAt)
    }

    @Test
    fun sleepingRestoresEnergy() {
        val tired = state.copy(needs = state.needs.copy(energy = 0.1), asleep = true)
        assertTrue(simulator.simulate(tired, 1.hours).needs.energy > 0.5)
    }

    @Test
    fun longAbsenceStaysWithinBounds() {
        val needs = simulator.simulate(state, 30.days).needs
        assertEquals(Needs(1.0, 0.0, 0.0, 0.0), needs)
    }

    @Test
    fun resultDoesNotDependOnStepSize() {
        val once = simulator.simulate(state, 2.hours).needs
        val twice = simulator.simulate(simulator.simulate(state, 1.hours), 1.hours).needs
        assertEquals(once.hunger, twice.hunger, 1e-9)
        assertEquals(once.energy, twice.energy, 1e-9)
    }

    @Test
    fun zeroTimeChangesNothing() = assertEquals(state, simulator.simulate(state, Duration.ZERO))

    @Test
    fun foodReducesHunger() {
        val hungry = state.needs.copy(hunger = 0.9)
        assertEquals(0.3, simulator.react(hungry, PetEvent.Fed).hunger, 1e-9)
    }
}
