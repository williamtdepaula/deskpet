package pet.core

import pet.domain.Animation
import pet.domain.Effect
import pet.domain.Mood
import pet.domain.RandomSource

/** One of [options], by chance. */
fun <T> RandomSource.pick(options: List<T>): T =
    options[(nextDouble() * options.size).toInt().coerceIn(0, options.lastIndex)]

private val LOW_SPIRITS = setOf(Mood.MELANCHOLIC, Mood.SLEEPY, Mood.BORED, Mood.GRUMPY)

/** The ways of walking that suit [mood]. */
fun walksFor(mood: Mood): List<Animation> = if (mood in LOW_SPIRITS) {
    listOf(Animation.WALK, Animation.WALK_SNEAK)
} else {
    listOf(Animation.WALK, Animation.WALK_TROT, Animation.WALK_PROUD, Animation.WALK_SNEAK)
}

val RUNS = listOf(Animation.RUN, Animation.RUN_GALLOP, Animation.RUN_ZOOM, Animation.RUN_HOP)

/** Something the pet does on the spot to show how it feels. */
data class Emote(val animation: Animation, val effect: Effect? = null)

private fun emotes(vararg animations: Animation) = animations.map { Emote(it) }

/** Little tricks any pet that is not upset may come up with. */
private val WHIMS = emotes(
    Animation.PLAYBOW, Animation.ROLL, Animation.DIG, Animation.YAWN, Animation.JUMP_FLIP, Animation.JUMP_HIGH,
    Animation.SHY, Animation.SCARED, Animation.DIZZY,
)

fun emotesFor(mood: Mood): List<Emote> = when (mood) {
    Mood.RADIANT -> emotes(Animation.PROUD, Animation.JUMP_JOY, Animation.LAUGH, Animation.JUMP_FLIP) +
        Emote(Animation.HAPPY, Effect.SUN)
    Mood.HAPPY -> emotes(Animation.LAUGH, Animation.JUMP_JOY, Animation.PROUD, Animation.LOVE, Animation.PLAYBOW) +
        WHIMS
    Mood.NEUTRAL -> WHIMS + Emote(Animation.PROUD)
    Mood.AFFECTIONATE -> emotes(Animation.LOVE, Animation.SHY, Animation.LAUGH, Animation.ROLL) +
        Emote(Animation.PETTED, Effect.HEARTS) + WHIMS
    Mood.EXCITED -> emotes(
        Animation.JUMP_JOY, Animation.JUMP_FLIP, Animation.JUMP_HIGH, Animation.PLAYBOW, Animation.LAUGH,
    ) + Emote(Animation.EXCITED, Effect.SPARKLES)
    Mood.BORED -> emotes(Animation.YAWN, Animation.ROLL, Animation.DIG) + Emote(Animation.BORED, Effect.BUBBLE)
    Mood.SLEEPY -> emotes(Animation.YAWN)
    Mood.MELANCHOLIC -> emotes(Animation.CRY, Animation.SHY) + Emote(Animation.SAD, Effect.RAIN)
    Mood.GRUMPY -> listOf(Emote(Animation.GRUMPY, Effect.SMOKE), Emote(Animation.TANTRUM, Effect.ANGER))
    Mood.FURIOUS -> listOf(Emote(Animation.TANTRUM, Effect.ANGER), Emote(Animation.GRUMPY, Effect.SMOKE))
}
