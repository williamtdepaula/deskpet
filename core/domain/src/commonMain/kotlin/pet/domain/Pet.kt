package pet.domain

enum class SpeciesId { DUCK, DOG, CAT }

enum class CursorStyle { PECK_NEAR, FOLLOW_AND_SNIFF, STALK_AND_POUNCE }

data class Species(val id: SpeciesId, val displayName: String, val assetName: String, val cursorStyle: CursorStyle) {
    companion object {
        fun of(id: SpeciesId): Species = when (id) {
            SpeciesId.DUCK -> Species(id, "Pato", "duck", CursorStyle.PECK_NEAR)
            SpeciesId.DOG -> Species(id, "Cachorro (shih tzu)", "dog", CursorStyle.FOLLOW_AND_SNIFF)
            SpeciesId.CAT -> Species(id, "Gato", "cat", CursorStyle.STALK_AND_POUNCE)
        }
    }
}

/** All values are in 0..1. Hunger grows toward 1; the others drain toward 0. */
data class Needs(val hunger: Double, val energy: Double, val affection: Double, val amusement: Double) {
    fun clamped() = Needs(hunger.unit(), energy.unit(), affection.unit(), amusement.unit())

    private fun Double.unit() = coerceIn(0.0, 1.0)

    companion object {
        val INITIAL = Needs(hunger = 0.2, energy = 0.8, affection = 0.7, amusement = 0.7)
    }
}

enum class Mood(val label: String) {
    RADIANT("radiante"), HAPPY("feliz"), NEUTRAL("neutro"), MELANCHOLIC("melancólico"), GRUMPY("rabugento"),
    FURIOUS("furioso"), BORED("entediado"), SLEEPY("sonolento"), EXCITED("animado"), AFFECTIONATE("carinhoso")
}

/** [pressure] holds the lingering weight that past events put on each mood. */
data class MoodState(val current: Mood, val since: Timestamp, val pressure: Map<Mood, Double> = emptyMap())

enum class Animation {
    IDLE, WALK, RUN, JUMP, SIT, SLEEP, EAT, SIGNATURE, TANTRUM, SAD, HAPPY, PETTED,
    DRAGGED, LISTEN, TALK, THINK, SURPRISED, CONFUSED, BORED, GRUMPY, EXCITED,
    WALK_TROT, WALK_SNEAK, WALK_PROUD, RUN_GALLOP, RUN_ZOOM, RUN_HOP, JUMP_HIGH, JUMP_FLIP, JUMP_JOY,
    LOVE, CRY, LAUGH, SCARED, SHY, PROUD, DIZZY, YAWN, PLAYBOW, ROLL, DIG
}

enum class Effect {
    RAIN, STORM, SUN, HEARTS, SMOKE, ZZZ, SPARKLES, QUESTION, EXCLAIM, ANGER, THINK, WAVES, BUBBLE, SWEAT
}

sealed interface PetEvent {
    data object Petted : PetEvent
    data object Fed : PetEvent
    data object Thanked : PetEvent
    data object TaskFailed : PetEvent
    data object Dragged : PetEvent
    data object Played : PetEvent
    data class MoodHint(val mood: Mood) : PetEvent
    data class WeatherFelt(val sky: Sky, val isDay: Boolean) : PetEvent
}

data class PetState(
    val needs: Needs,
    val mood: MoodState,
    val lastInteractionAt: Timestamp,
    val lastSimulatedAt: Timestamp,
    val asleep: Boolean = false,
    val cooldowns: Map<BehaviorId, Timestamp> = emptyMap(),
) {
    companion object {
        fun newborn(now: Timestamp) = PetState(Needs.INITIAL, MoodState(Mood.HAPPY, now), now, now)
    }
}
