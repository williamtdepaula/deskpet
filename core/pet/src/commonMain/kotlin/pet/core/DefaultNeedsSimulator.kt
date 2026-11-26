package pet.core

import pet.domain.Needs
import pet.domain.NeedsSimulator
import pet.domain.PetEvent
import pet.domain.PetState
import kotlin.time.Duration
import kotlin.time.DurationUnit

class DefaultNeedsSimulator : NeedsSimulator {
    override fun simulate(state: PetState, elapsed: Duration): PetState {
        if (elapsed <= Duration.ZERO) return state
        val hours = elapsed.toDouble(DurationUnit.HOURS)
        val rest = if (state.asleep) SLEEP_RECOVERY else -ENERGY_DRAIN
        val needs = Needs(
            hunger = state.needs.hunger + HUNGER_GROWTH * hours * if (state.asleep) 0.5 else 1.0,
            energy = state.needs.energy + rest * hours,
            affection = state.needs.affection - AFFECTION_DRAIN * hours,
            amusement = state.needs.amusement - AMUSEMENT_DRAIN * hours * if (state.asleep) 0.25 else 1.0,
        ).clamped()
        return state.copy(needs = needs, lastSimulatedAt = state.lastSimulatedAt + elapsed)
    }

    override fun react(needs: Needs, event: PetEvent): Needs = when (event) {
        PetEvent.Petted -> needs.copy(affection = needs.affection + 0.08, amusement = needs.amusement + 0.03)
        PetEvent.Fed -> needs.copy(hunger = needs.hunger - 0.6, affection = needs.affection + 0.05)
        PetEvent.Thanked -> needs.copy(affection = needs.affection + 0.1)
        PetEvent.Dragged -> needs.copy(amusement = needs.amusement + 0.05)
        PetEvent.Played -> needs.copy(
            amusement = needs.amusement + 0.2,
            affection = needs.affection + 0.05,
            energy = needs.energy - 0.03,
        )
        PetEvent.TaskFailed, is PetEvent.MoodHint, is PetEvent.WeatherFelt -> needs
    }.clamped()

    private companion object {
        const val HUNGER_GROWTH = 0.12
        const val ENERGY_DRAIN = 0.08
        const val SLEEP_RECOVERY = 0.6
        const val AFFECTION_DRAIN = 0.08
        const val AMUSEMENT_DRAIN = 0.10
    }
}
