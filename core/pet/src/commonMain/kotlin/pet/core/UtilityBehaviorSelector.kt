package pet.core

import pet.domain.Animation
import pet.domain.BehaviorContext
import pet.domain.BehaviorId
import pet.domain.BehaviorPlan
import pet.domain.BehaviorSelector
import pet.domain.CursorStyle
import pet.domain.Effect
import pet.domain.Mood
import pet.domain.MovementGoal
import pet.domain.PetState
import pet.domain.Point
import pet.domain.RandomSource
import pet.domain.Rect
import kotlin.math.hypot
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class UtilityBehaviorSelector(private val random: RandomSource) : BehaviorSelector {
    override fun select(state: PetState, context: BehaviorContext): BehaviorPlan {
        val best = BehaviorId.entries
            .filter { isAvailable(it, state, context) }
            .map { it to score(it, state, context) + random.nextDouble() * NOISE }
            .maxByOrNull { it.second }
            ?.first ?: BehaviorId.IDLE
        return plan(best, state, context)
    }

    override fun cooldownFor(behavior: BehaviorId, specialEventsFrequency: Double): Duration {
        val rarity = 1.0 / specialEventsFrequency.coerceIn(0.1, 1.0)
        return when (behavior) {
            BehaviorId.TANTRUM -> 20.minutes * rarity
            BehaviorId.SAD_UNDER_RAIN -> 10.minutes * rarity
            BehaviorId.HAPPY_SUN -> 6.minutes * rarity
            BehaviorId.ASK_FOR_FOOD -> 15.minutes
            BehaviorId.BORED, BehaviorId.GRUMPY -> 4.minutes
            BehaviorId.FOLLOW_CURSOR -> 90.seconds
            BehaviorId.WATCH_TYPING -> 2.minutes
            BehaviorId.EMOTE -> 75.seconds * rarity
            BehaviorId.CHASE_MOUSE -> 2.minutes * rarity
            BehaviorId.CHASE_TAIL -> 3.minutes * rarity
            BehaviorId.ZOOMIES -> 4.minutes * rarity
            BehaviorId.WANDER, BehaviorId.IDLE, BehaviorId.SIT,
            BehaviorId.GO_HOME_AND_SLEEP, BehaviorId.EAT, BehaviorId.FETCH -> Duration.ZERO
        }
    }

    private fun isAvailable(id: BehaviorId, state: PetState, context: BehaviorContext): Boolean {
        if (state.cooldowns[id]?.let { it > context.now } == true) return false
        val mood = state.mood.current
        return when (id) {
            BehaviorId.EAT -> context.food != null
            BehaviorId.ASK_FOR_FOOD -> context.food == null && state.needs.hunger > 0.75
            BehaviorId.TANTRUM -> mood == Mood.FURIOUS && !context.isTyping &&
                context.specialEventsFrequency > 0 && random.nextDouble() < context.specialEventsFrequency * 0.5
            BehaviorId.SAD_UNDER_RAIN -> mood == Mood.MELANCHOLIC &&
                random.nextDouble() < context.specialEventsFrequency
            BehaviorId.HAPPY_SUN -> (mood == Mood.RADIANT || mood == Mood.HAPPY) &&
                random.nextDouble() < context.specialEventsFrequency
            BehaviorId.EMOTE -> !context.isTyping && context.specialEventsFrequency > 0 &&
                context.userIdleFor < 10.minutes
            BehaviorId.BORED -> mood == Mood.BORED
            BehaviorId.GRUMPY -> mood == Mood.GRUMPY || mood == Mood.FURIOUS
            BehaviorId.FOLLOW_CURSOR -> context.cursor != null && !context.isTyping && context.userIdleFor < 2.minutes
            BehaviorId.WATCH_TYPING -> context.isTyping && typingSpot(context) != null
            BehaviorId.WANDER -> !context.isTyping
            BehaviorId.IDLE, BehaviorId.SIT, BehaviorId.GO_HOME_AND_SLEEP -> true
            BehaviorId.FETCH -> false
            BehaviorId.CHASE_MOUSE -> context.cursor != null && context.userIdleFor < 2.minutes &&
                isPlayful(state, context)
            BehaviorId.ZOOMIES -> state.needs.energy > 0.5 && isPlayful(state, context)
            BehaviorId.CHASE_TAIL -> isPlayful(state, context)
        }
    }

    private fun isPlayful(state: PetState, context: BehaviorContext): Boolean =
        !context.isTyping && context.specialEventsFrequency > 0 && state.needs.energy > 0.3 &&
            state.mood.current !in LOW_SPIRITS

    private fun score(id: BehaviorId, state: PetState, context: BehaviorContext): Double {
        val needs = state.needs
        val mood = state.mood.current
        val sleeping = context.currentBehavior == BehaviorId.GO_HOME_AND_SLEEP
        return when (id) {
            BehaviorId.EAT -> 2.0
            BehaviorId.GO_HOME_AND_SLEEP -> when {
                sleeping && needs.energy < RESTED -> 1.6
                needs.energy < TIRED -> 1.5
                mood == Mood.SLEEPY -> 0.9
                context.userIdleFor > 10.minutes -> 0.7
                else -> (1 - needs.energy) * 0.2
            }
            BehaviorId.ASK_FOR_FOOD -> 1.2
            BehaviorId.TANTRUM -> 1.1
            BehaviorId.SAD_UNDER_RAIN -> 0.85
            BehaviorId.HAPPY_SUN -> 0.8
            BehaviorId.BORED -> 0.7
            BehaviorId.GRUMPY -> 0.7
            BehaviorId.WATCH_TYPING -> 0.75
            BehaviorId.FOLLOW_CURSOR -> 0.35 + (1 - needs.amusement) * 0.3 +
                if (mood == Mood.EXCITED || mood == Mood.AFFECTIONATE) 0.2 else 0.0
            BehaviorId.WANDER -> 0.4 + needs.energy * 0.15
            BehaviorId.IDLE -> if (context.isTyping) 0.45 else 0.35
            BehaviorId.SIT -> 0.32
            BehaviorId.FETCH -> 0.0
            // Above any stroll, below the scenes of a strong mood.
            BehaviorId.EMOTE -> 0.78
            BehaviorId.CHASE_MOUSE -> 0.45 + (1 - needs.amusement) * 0.15
            BehaviorId.ZOOMIES -> 0.42 + (1 - needs.amusement) * 0.12
            BehaviorId.CHASE_TAIL -> 0.40 + (1 - needs.amusement) * 0.12
        }
    }

    private fun plan(id: BehaviorId, state: PetState, context: BehaviorContext): BehaviorPlan {
        fun stay(animation: Animation, effect: Effect?, duration: Duration) =
            BehaviorPlan(id, animation, effect, MovementGoal.Stay, duration)

        return when (id) {
            BehaviorId.WANDER -> BehaviorPlan(id, Animation.IDLE, null, MovementGoal.WalkTo(wanderTarget(context)), between(6, 14))
            BehaviorId.IDLE -> stay(Animation.IDLE, null, between(4, 10))
            BehaviorId.SIT -> stay(Animation.SIT, null, between(6, 15))
            BehaviorId.GO_HOME_AND_SLEEP ->
                BehaviorPlan(id, Animation.SLEEP, Effect.ZZZ, MovementGoal.WalkTo(context.home), between(40, 90))
            BehaviorId.ASK_FOR_FOOD -> stay(Animation.SURPRISED, Effect.EXCLAIM, 6.seconds)
            BehaviorId.EAT -> BehaviorPlan(id, Animation.EAT, null, MovementGoal.WalkTo(foodSpot(context)), 5.seconds)
            BehaviorId.TANTRUM -> BehaviorPlan(
                id,
                Animation.TANTRUM,
                if (random.nextDouble() < 0.4) Effect.STORM else Effect.ANGER,
                MovementGoal.RunTo(center(context.ground, context.petWidth)),
                between(4, 7),
            )
            BehaviorId.SAD_UNDER_RAIN -> stay(Animation.SAD, Effect.RAIN, between(10, 20))
            BehaviorId.HAPPY_SUN -> stay(Animation.HAPPY, Effect.SUN, between(6, 12))
            BehaviorId.BORED -> stay(Animation.BORED, Effect.BUBBLE, between(10, 20))
            BehaviorId.GRUMPY -> stay(Animation.GRUMPY, Effect.SMOKE, between(8, 15))
            BehaviorId.FOLLOW_CURSOR -> followCursor(context)
            BehaviorId.FETCH -> stay(Animation.EXCITED, null, 20.seconds)
            BehaviorId.EMOTE -> random.pick(emotesFor(state.mood.current)).let {
                stay(it.animation, it.effect, between(5, 9))
            }
            BehaviorId.CHASE_MOUSE -> BehaviorPlan(
                id,
                Animation.EXCITED,
                Effect.SPARKLES,
                MovementGoal.RunTo(
                    cursorTarget(CursorStyle.FOLLOW_AND_SNIFF, context.cursor ?: context.pet, context.pet, context.petWidth),
                ),
                between(5, 9),
            )
            BehaviorId.ZOOMIES ->
                BehaviorPlan(id, Animation.EXCITED, null, MovementGoal.RunTo(wanderTarget(context)), between(6, 10))
            BehaviorId.CHASE_TAIL -> stay(Animation.RUN, null, between(3, 5))
            BehaviorId.WATCH_TYPING -> BehaviorPlan(
                id,
                if (context.species.cursorStyle == CursorStyle.FOLLOW_AND_SNIFF) Animation.SIT else Animation.SIGNATURE,
                null,
                MovementGoal.WalkTo(typingSpot(context) ?: context.pet),
                between(8, 15),
            )
        }
    }

    private fun followCursor(context: BehaviorContext): BehaviorPlan {
        val cursor = context.cursor ?: context.pet
        val style = context.species.cursorStyle
        val pounce = style == CursorStyle.STALK_AND_POUNCE && random.nextDouble() < 0.3
        // Even a pounce lands beside the cursor, so the pet never sits on what is being pointed at.
        val target = cursorTarget(if (pounce) CursorStyle.PECK_NEAR else style, cursor, context.pet, context.petWidth)
        val movement = if (pounce) MovementGoal.RunTo(target) else MovementGoal.WalkTo(target)
        return BehaviorPlan(BehaviorId.FOLLOW_CURSOR, Animation.SIGNATURE, null, movement, between(7, 12))
    }

    private fun typingSpot(context: BehaviorContext): Point? = context.focusedWindow?.let {
        watchSpot(it, context.ground, context.pet, context.petWidth)
    }

    private fun foodSpot(context: BehaviorContext): Point {
        val food = context.food ?: return context.pet
        val side = if (context.pet.x < food.x) -1 else 1
        return Point(food.x + side * context.petWidth * 0.4, food.y)
    }

    private fun center(area: Rect, petSize: Double) = Point(area.centerX, (area.top + area.bottom + petSize) / 2)

    private fun wanderTarget(context: BehaviorContext): Point {
        val area = context.ground
        val size = context.petWidth
        val corner = area.clampFeet(Point(area.left, area.top), size)
        val width = (area.width - size).coerceAtLeast(0.0)
        val height = (area.bottom - corner.y).coerceAtLeast(0.0)
        val x = random.nextDouble() * width
        val y = random.nextDouble() * height
        val target = Point(corner.x + x, corner.y + y)
        // A spot right under its nose is no walk at all: go to the opposite side instead.
        if (hypot(target.x - context.pet.x, target.y - context.pet.y) >= size) return target
        return Point(corner.x + width - x, corner.y + height - y)
    }

    private fun between(minSeconds: Int, maxSeconds: Int): Duration =
        (minSeconds + random.nextDouble() * (maxSeconds - minSeconds)).seconds

    private companion object {
        const val NOISE = 0.15
        const val TIRED = 0.2
        const val RESTED = 0.6
        val LOW_SPIRITS = setOf(Mood.MELANCHOLIC, Mood.FURIOUS, Mood.SLEEPY)
    }
}

/** Ducks stop beside the cursor, dogs come closest and cats keep their distance, level with the pointer. */
fun cursorTarget(style: CursorStyle, cursor: Point, pet: Point, petSize: Double): Point {
    val distance = petSize * when (style) {
        CursorStyle.PECK_NEAR -> 0.9
        CursorStyle.FOLLOW_AND_SNIFF -> 0.7
        CursorStyle.STALK_AND_POUNCE -> 1.8
    }
    val x = if (pet.x < cursor.x) cursor.x - distance else cursor.x + distance
    return Point(x, cursor.y + petSize / 2)
}
