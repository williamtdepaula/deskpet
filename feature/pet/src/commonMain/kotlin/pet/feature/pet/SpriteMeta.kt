package pet.feature.pet

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pet.domain.Animation
import pet.domain.Effect
import kotlin.time.Duration

@Serializable
data class Clip(val row: Int, val frames: Int, val fps: Int, val loop: Boolean) {
    fun frameAt(elapsed: Duration): Int {
        val index = elapsed.inWholeMilliseconds * fps / 1000
        return if (loop) (index % frames).toInt() else index.coerceAtMost(frames - 1L).toInt()
    }

    val frameMillis: Long get() = 1000L / fps
}

@Serializable
data class SpriteMeta(
    val frameWidth: Int,
    val frameHeight: Int,
    val groundY: Int,
    val animations: Map<String, Clip>,
) {
    fun clip(animation: Animation): Clip = animations.getValue(animation.name.lowercase())
}

@Serializable
data class EffectMeta(val frameWidth: Int, val frameHeight: Int, val effects: Map<String, Clip>) {
    fun clip(effect: Effect): Clip = effects.getValue(effect.name.lowercase())
}

val spriteJson = Json { ignoreUnknownKeys = true }

/** Layout of the pet window in sprite pixels: effects reach [EFFECT_HEADROOM] above the sprite. */
object PetLayout {
    const val EFFECT_HEADROOM = 20
    const val EFFECT_HEIGHT = 24

    fun height(sprite: SpriteMeta, hasEffect: Boolean): Int =
        sprite.frameHeight + if (hasEffect) EFFECT_HEADROOM else 0

    /** Distance from the window top to the line where the feet touch the ground. */
    fun feetOffset(sprite: SpriteMeta, hasEffect: Boolean): Int =
        sprite.groundY + 1 + if (hasEffect) EFFECT_HEADROOM else 0
}
