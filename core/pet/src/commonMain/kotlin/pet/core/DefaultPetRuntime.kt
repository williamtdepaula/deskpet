package pet.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pet.domain.Animation
import pet.domain.BehaviorContext
import pet.domain.BehaviorId
import pet.domain.BehaviorPlan
import pet.domain.BehaviorSelector
import pet.domain.Body
import pet.domain.Clock
import pet.domain.ConversationPhase
import pet.domain.Corner
import pet.domain.CursorStyle
import pet.domain.Effect
import pet.domain.InputSensor
import pet.domain.Locomotion
import pet.domain.MoodEngine
import pet.domain.MovementGoal
import pet.domain.NeedsSimulator
import pet.domain.Notifier
import pet.domain.PetEvent
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSounds
import pet.domain.PetSnapshot
import pet.domain.PetState
import pet.domain.PetStateRepository
import pet.domain.Point
import pet.domain.RandomSource
import pet.domain.Rect
import pet.domain.ScreenSensor
import pet.domain.SettingsRepository
import pet.domain.Species
import pet.domain.Timestamp
import pet.domain.WeatherReport
import pet.domain.WeatherService
import pet.domain.WindowSensor
import pet.domain.pixelScale
import kotlin.math.hypot
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

const val SPRITE_SIZE = 32
const val HOUSE_WIDTH = 48

/** Owns the living pet. All calls must happen on the dispatcher of [scope]. */
class DefaultPetRuntime(
    private val needsSimulator: NeedsSimulator,
    private val moodEngine: MoodEngine,
    private val selector: BehaviorSelector,
    private val locomotion: Locomotion,
    private val states: PetStateRepository,
    private val settings: SettingsRepository,
    private val screen: ScreenSensor,
    private val input: InputSensor,
    private val windows: WindowSensor,
    private val notifier: Notifier,
    private val sounds: PetSounds,
    private val weather: WeatherService,
    private val clock: Clock,
    private val random: RandomSource,
    private val scope: CoroutineScope,
) : PetRuntime {
    private class Reaction(val animation: Animation, val effect: Effect?, val until: Timestamp)

    /** What is happening to the toy while it is out. */
    private enum class Fetch { HELD, CHASING, RETURNING, WAITING }

    private var state = PetState.newborn(clock.now())
    private var ground = screen.walkArea()
    private var dock = screen.dockArea()
    private var climbedDock = false
    private var body = Body(home())
    private var plan = BehaviorPlan(BehaviorId.IDLE, Animation.IDLE, null, MovementGoal.Stay, 3.seconds)
    private var arrived = true
    private var planEndsAt = clock.now() + 3.seconds
    private var pounced = false
    private var dragging = false
    private var phase = ConversationPhase.IDLE
    private var reaction: Reaction? = null
    private var food: Point? = null
    private var toy: Toy? = null
    private var fetch: Fetch? = null
    private var spinTime = Duration.ZERO
    private var walk = Animation.WALK
    private var sprint = Animation.RUN
    private var manualQuiet = false
    private var autoQuiet = false
    /** The user came back by hand, so what is on screen now no longer hides the pet. */
    private var autoQuietDismissed = false
    private var lastKeystrokes: Long? = null
    private var typingUntil: Timestamp? = null
    private var ticks = 0L
    private var weatherFeltAt: Timestamp? = null
    private var lastCallAt: Timestamp? = null
    private var ticker: Job? = null
    private var settingsWatcher: Job? = null
    private var cursorFollower: Job? = null

    private val mutableSnapshot = MutableStateFlow(buildSnapshot())
    override val snapshot: StateFlow<PetSnapshot> = mutableSnapshot.asStateFlow()

    override fun start() {
        if (ticker != null) return
        ticker = scope.launch {
            restore()
            while (isActive) {
                delay(TICK)
                tick()
            }
        }
        settingsWatcher = scope.launch {
            settings.settings.drop(1).collect { publish() }
        }
    }

    override suspend fun stop() {
        ticker?.cancel()
        settingsWatcher?.cancel()
        cursorFollower?.cancel()
        ticker = null
        states.save(state)
    }

    override fun send(input: PetInput) {
        when (input) {
            is PetInput.DragStart -> {
                dragging = true
                reaction = null
                putToyAway()
                idle()
                apply(PetEvent.Dragged)
                moveTo(input.at)
            }
            is PetInput.DragMove -> if (dragging) moveTo(input.to)
            PetInput.DragEnd -> if (dragging) {
                dragging = false
                idle()
                // Sometimes being carried around leaves it shaken.
                if (random.nextDouble() < SHAKEN_CHANCE) react(Animation.SCARED, null, 2.seconds)
            }
            PetInput.Stroke -> {
                if (reaction?.animation != Animation.PETTED) {
                    apply(PetEvent.Petted)
                    call(PETTING_CALL_CHANCE, PETTING_CALL_GAP)
                }
                // Petting does not end a game of fetch.
                if (plan.id != BehaviorId.FETCH) idle()
                if (reaction?.animation != Animation.LOVE) {
                    val smitten = reaction == null && random.nextDouble() < SMITTEN_CHANCE
                    react(if (smitten) Animation.LOVE else Animation.PETTED, Effect.HEARTS, 2.seconds)
                } else {
                    react(Animation.LOVE, Effect.HEARTS, 2.seconds)
                }
            }
            PetInput.Poke -> if (plan.id == BehaviorId.TANTRUM || plan.id == BehaviorId.GO_HOME_AND_SLEEP) {
                idle()
                react(Animation.SURPRISED, Effect.EXCLAIM, 1.seconds)
            }
            PetInput.Feed -> {
                food = foodDropSpot()
                reaction = null
                run(planFor(BehaviorId.EAT, Animation.EAT, null, MovementGoal.WalkTo(besideFood()), 5.seconds))
            }
            PetInput.GoHome -> {
                reaction = null
                run(planFor(BehaviorId.GO_HOME_AND_SLEEP, Animation.SLEEP, Effect.ZZZ, MovementGoal.WalkTo(home()), 90.seconds))
            }
            is PetInput.CallTo -> {
                endQuiet()
                reaction = null
                val spot = input.point ?: this.input.cursorPosition() ?: Point(ground.centerX, ground.bottom)
                run(planFor(BehaviorId.IDLE, Animation.HAPPY, null, MovementGoal.RunTo(spot), 6.seconds))
            }
            PetInput.StartQuiet -> {
                manualQuiet = true
                settleAtHome()
            }
            PetInput.EndQuiet -> endQuiet()
            PetInput.Play -> if (canPlay()) {
                reaction = null
                val cursor = this.input.cursorPosition() ?: Point(ground.centerX, ground.bottom)
                val target = cursorTarget(CursorStyle.FOLLOW_AND_SNIFF, cursor, body.position, petWidth())
                run(planFor(BehaviorId.CHASE_MOUSE, Animation.EXCITED, Effect.SPARKLES, MovementGoal.RunTo(target), 8.seconds))
            }
            is PetInput.HoldToy -> if (canPlay()) holdToy(input.at)
            is PetInput.ThrowToy -> if (canPlay()) tossToy(input.from, input.velocity)
            is PetInput.Conversation -> {
                phase = input.phase
                if (phase != ConversationPhase.IDLE) idle()
                if (input.confused) react(Animation.CONFUSED, Effect.QUESTION, 3.seconds)
            }
            is PetInput.Event -> apply(input.event)
        }
        publish()
    }

    override fun advance(dt: Duration) {
        if (!isMoving()) return
        moveToy(dt)
        if (isChasingToy()) aimAtToy()
        val goal = activeGoal()
        val before = body
        val boost = if (plan.id in PLAYS) PLAY_BOOST else 1.0
        body = locomotion.step(before, goal, ground, petWidth(), speedScale() * boost, dt)
        hopOverDockEdge(before)
        spin(dt)
        when {
            isChasingToy() -> pickUpToy()
            !arrived && locomotion.hasArrived(body, plan.movement) -> onArrival()
        }
        publish()
    }

    private suspend fun restore() {
        val now = clock.now()
        val saved = states.load()
        state = if (saved == null) {
            PetState.newborn(now)
        } else {
            val rested = needsSimulator.simulate(saved.copy(asleep = true), now - saved.lastSimulatedAt)
            rested.copy(asleep = false, lastSimulatedAt = now)
        }
        ground = screen.walkArea()
        dock = screen.dockArea()
        body = Body(home(), facingRight = settings.settings.value.homeCorner == Corner.LEFT)
        state = state.copy(mood = moodEngine.evaluate(state, emptyList(), now))
        // Opening in the middle of a meeting must not show or announce anything.
        autoQuiet = detectsQuietScreen()
        if (isQuiet()) settleAtHome() else decide()
        publish()
    }

    private suspend fun tick() {
        ticks++
        val now = clock.now()
        updateGround()
        state = needsSimulator.simulate(
            state.copy(asleep = isAsleep()),
            now - state.lastSimulatedAt,
        )
        if (ticks % MOOD_EVERY == 0L) state = state.copy(mood = moodEngine.evaluate(state, emptyList(), now))
        reaction?.let { if (now >= it.until) reaction = null }
        if (ticks % WEATHER_EVERY == 1L) feelWeather()
        if (ticks % QUIET_EVERY == 0L) updateQuiet()
        val startedTyping = updateTyping(now)

        val busy = dragging || phase != ConversationPhase.IDLE || isQuiet()
        if (!busy) {
            when {
                isTyping() && coversFocusedWindow() -> stepAside()
                startedTyping && plan.id in INTERRUPTIBLE -> decide()
                plan.id in TIMED_PLAYS && now >= planEndsAt -> endGame()
                arrived && now >= planEndsAt -> finishPlan()
                !arrived && now >= planEndsAt + TRAVEL_LIMIT -> decide()
            }
        }
        if (plan.id == BehaviorId.WANDER && !arrived) callOutOfTheBlue(WALKING_CALL_CHANCE, WALKING_CALL_GAP, WALKING_CALL_VOLUME)
        if (ticks % SAVE_EVERY == 0L) states.save(state)
        publish()
    }

    /** Each new reading of the weather sways the mood once. Looked up aside, so a slow network never stalls. */
    private fun feelWeather() {
        scope.launch {
            val current = (weather.report() as? WeatherReport.Available)?.weather ?: return@launch
            if (current.observedAt == weatherFeltAt) return@launch
            weatherFeltAt = current.observedAt
            apply(PetEvent.WeatherFelt(current.sky, current.isDay))
            publish()
        }
    }

    private fun endGame() {
        if (plan.id == BehaviorId.CHASE_TAIL) react(Animation.DIZZY, null, 3.seconds)
        decide()
    }

    private fun finishPlan() {
        if (plan.id == BehaviorId.EAT && food != null) {
            food = null
            apply(PetEvent.Fed)
        }
        putToyAway()
        decide()
    }

    private fun decide() {
        val now = clock.now()
        val configured = settings.settings.value
        val next = selector.select(
            state,
            BehaviorContext(
                now = now,
                ground = ground,
                pet = body.position,
                petWidth = petWidth(),
                home = home(),
                species = Species.of(configured.species),
                isTyping = isTyping(),
                userIdleFor = input.idleTime(),
                cursor = input.cursorPosition(),
                focusedWindow = windows.focusedWindow(),
                food = food,
                specialEventsFrequency = configured.specialEventsFrequency,
                currentBehavior = plan.id,
            ),
        )
        val cooldown = selector.cooldownFor(next.id, configured.specialEventsFrequency)
        if (cooldown > Duration.ZERO) state = state.copy(cooldowns = state.cooldowns + (next.id to now + cooldown))
        if (next.id == BehaviorId.ASK_FOR_FOOD) {
            scope.launch { notifier.notify(configured.petName, "Estou com fome! Me dá comida?") }
        }
        run(next)
        CALL_CHANCE[next.id]?.let {
            val volume = if (next.id in WALKING_BEHAVIORS) WALKING_CALL_VOLUME else FULL_VOLUME
            callOutOfTheBlue(it, MOOD_CALL_GAP, volume)
        }
    }

    /** Unprompted calls are skipped when nobody is around to hear them. */
    private fun callOutOfTheBlue(chance: Double, gap: Duration, volume: Double) {
        if (input.idleTime() < AWAY_AFTER) call(chance, gap, volume)
    }

    /** Lets out the animal's own sound, now and then and never while quiet or talking. */
    private fun call(chance: Double, gap: Duration, volume: Double = FULL_VOLUME) {
        val configured = settings.settings.value
        if (!configured.animalSounds || isQuiet() || phase != ConversationPhase.IDLE) return
        val now = clock.now()
        if (lastCallAt?.let { now < it + gap } == true || random.nextDouble() >= chance) return
        lastCallAt = now
        scope.launch { sounds.play(configured.species, volume) }
    }

    private fun run(next: BehaviorPlan) {
        cursorFollower?.cancel()
        if (next.id != BehaviorId.FETCH) putToyAway()
        plan = next.copy(movement = next.movement.insideGround())
        walk = random.pick(walksFor(state.mood.current))
        sprint = if (plan.id == BehaviorId.ZOOMIES) Animation.RUN_ZOOM else random.pick(RUNS)
        pounced = false
        arrived = false
        planEndsAt = clock.now() + plan.duration
        if (locomotion.hasArrived(body, plan.movement)) onArrival()
        val walkingAfterCursor = plan.id == BehaviorId.FOLLOW_CURSOR && plan.movement is MovementGoal.WalkTo
        if (walkingAfterCursor || plan.id == BehaviorId.CHASE_MOUSE) followCursor()
    }

    private fun onArrival() {
        arrived = true
        // Games last a set time, however far the pet has to run during them.
        if (plan.id !in TIMED_PLAYS) planEndsAt = clock.now() + plan.duration
        when (plan.id) {
            BehaviorId.EAT -> food?.let { body = body.copy(facingRight = it.x >= body.position.x) }
            BehaviorId.ZOOMIES -> dashSomewhereElse()
            BehaviorId.FETCH -> if (fetch == Fetch.RETURNING) dropToy()
            else -> Unit
        }
    }

    private fun followCursor() {
        val configured = Species.of(settings.settings.value.species).cursorStyle
        // Playing, and bringing the toy back, every species comes close and runs.
        val running = plan.id != BehaviorId.FOLLOW_CURSOR
        val style = if (running) CursorStyle.FOLLOW_AND_SNIFF else configured
        cursorFollower = scope.launch {
            input.cursor().collect { cursor ->
                if (dragging || (plan.id == BehaviorId.FETCH && fetch != Fetch.RETURNING)) return@collect
                val target = ground.clampFeet(cursorTarget(style, cursor, body.position, petWidth()), petWidth())
                val goal = if (running) MovementGoal.RunTo(target) else MovementGoal.WalkTo(target)
                val farEnough = hypot(target.x - body.position.x, target.y - body.position.y) > petWidth() / 2
                if (farEnough) {
                    plan = plan.copy(movement = goal)
                    arrived = false
                    publish()
                }
            }
        }
    }

    private fun dashSomewhereElse() {
        val half = petWidth() / 2
        // The far half of the screen, so every dash is a long one.
        val side = if (body.position.x < ground.centerX) ground.centerX else ground.left
        val x = side + random.nextDouble() * ground.width / 2
        val y = ground.top + random.nextDouble() * ground.height
        val target = ground.clampFeet(Point(x, y), petWidth())
        if (hypot(target.x - body.position.x, target.y - body.position.y) < half) return
        plan = plan.copy(movement = MovementGoal.RunTo(target))
        arrived = false
    }

    private fun spin(dt: Duration) {
        if (plan.id != BehaviorId.CHASE_TAIL || isHeld()) return
        spinTime += dt
        if (spinTime < SPIN_STEP) return
        spinTime = Duration.ZERO
        body = body.copy(facingRight = !body.facingRight)
    }

    private fun canPlay() = !isQuiet() && !dragging && phase == ConversationPhase.IDLE

    private fun holdToy(at: Point) {
        if (fetch != Fetch.HELD) {
            fetch = Fetch.HELD
            reaction = null
            run(planFor(BehaviorId.FETCH, Animation.EXCITED, null, MovementGoal.Stay, TOY_PATIENCE))
        }
        toy = Toy(at)
        body = body.copy(facingRight = at.x >= body.position.x)
    }

    private fun tossToy(from: Point?, velocity: Point?) {
        val start = ground.clampFeet(from ?: input.cursorPosition() ?: body.position, petWidth())
        toy = if (velocity != null) throwToy(start, velocity) else tossToward(start, landingSpot(start))
        fetch = Fetch.CHASING
        reaction = null
        run(planFor(BehaviorId.FETCH, Animation.EXCITED, null, MovementGoal.RunTo(start), TOY_PATIENCE))
        arrived = false
    }

    /** Toward the roomier side of the screen, a fair run away. */
    private fun landingSpot(from: Point): Point {
        val direction = if (from.x < ground.centerX) 1 else -1
        val x = from.x + direction * ground.width * (0.2 + random.nextDouble() * 0.25)
        val y = ground.top + ground.height * (0.35 + random.nextDouble() * 0.65)
        return ground.clampFeet(Point(x, y), petWidth())
    }

    private fun moveToy(dt: Duration) {
        val current = toy ?: return
        if (isToyFlying()) toy = stepToy(current, ground, petWidth(), dt)
    }

    private fun aimAtToy() {
        val target = toy ?: return
        plan = plan.copy(movement = MovementGoal.RunTo(target.position))
        arrived = false
    }

    private fun pickUpToy() {
        val target = toy ?: return
        val reach = petWidth() / 2
        val near = hypot(target.position.x - body.position.x, target.position.y - body.position.y) <= reach
        if (!near || !body.grounded || isHeld() || target.lift > 0 || target.height > reach) return
        fetch = Fetch.RETURNING
        toy = Toy(body.position)
        val cursor = input.cursorPosition()
        val back = cursor?.let { cursorTarget(CursorStyle.FOLLOW_AND_SNIFF, it, body.position, petWidth()) } ?: home()
        plan = plan.copy(movement = MovementGoal.RunTo(ground.clampFeet(back, petWidth())))
        planEndsAt = clock.now() + TOY_PATIENCE
        if (locomotion.hasArrived(body, plan.movement)) onArrival() else followCursor()
    }

    private fun dropToy() {
        cursorFollower?.cancel()
        fetch = Fetch.WAITING
        val facingRight = input.cursorPosition()?.let { it.x >= body.position.x } ?: body.facingRight
        body = body.copy(facingRight = facingRight)
        val ahead = if (facingRight) petWidth() * 0.6 else -petWidth() * 0.6
        toy = Toy(ground.clampFeet(Point(body.position.x + ahead, body.position.y), petWidth()))
        val pleased = random.pick(listOf(Animation.PLAYBOW, Animation.HAPPY, Animation.JUMP_JOY))
        plan = plan.copy(animation = pleased, effect = Effect.HEARTS, movement = MovementGoal.Stay)
        planEndsAt = clock.now() + TOY_PATIENCE
        apply(PetEvent.Played)
        call(FETCH_CALL_CHANCE, PETTING_CALL_GAP)
    }

    private fun putToyAway() {
        toy = null
        fetch = null
    }

    private fun isChasingToy() = fetch == Fetch.CHASING

    private fun isToyFlying() = fetch == Fetch.CHASING && toy?.atRest == false

    /** Where the toy is drawn: in the pet's mouth while being carried. */
    private fun toyOnScreen(): Point? {
        val current = toy ?: return null
        if (fetch != Fetch.RETURNING) return Point(current.position.x, current.position.y - current.height)
        val mouth = if (body.facingRight) MOUTH_AHEAD else -MOUTH_AHEAD
        return Point(body.position.x + mouth * scale(), body.position.y - body.height - MOUTH_UP * scale())
    }

    private fun idle() {
        run(planFor(BehaviorId.IDLE, Animation.IDLE, null, MovementGoal.Stay, 4.seconds))
    }

    private fun planFor(id: BehaviorId, animation: Animation, effect: Effect?, goal: MovementGoal, duration: Duration) =
        BehaviorPlan(id, animation, effect, goal, duration)

    private fun apply(event: PetEvent) {
        val now = clock.now()
        val interaction = event != PetEvent.TaskFailed && event !is PetEvent.MoodHint &&
            event !is PetEvent.WeatherFelt
        val updated = state.copy(
            needs = needsSimulator.react(state.needs, event),
            lastInteractionAt = if (interaction) now else state.lastInteractionAt,
        )
        state = updated.copy(mood = moodEngine.evaluate(updated, listOf(event), now))
    }

    private fun react(animation: Animation, effect: Effect?, duration: Duration) {
        reaction = Reaction(animation, effect, clock.now() + duration)
    }

    /** Wherever it is dropped is a fine place to stand. */
    private fun moveTo(point: Point) {
        body = Body(ground.clampFeet(point, petWidth()), facingRight = body.facingRight)
    }

    private fun updateGround() {
        dock = screen.dockArea()
        val current = screen.walkArea()
        if (current == ground) return
        ground = current
        body = Body(ground.clampFeet(body.position, petWidth()), facingRight = body.facingRight)
    }

    /** Crossing into the Dock the pet sometimes leaps onto it, and then leaps again on the way off. */
    private fun hopOverDockEdge(before: Body) {
        val surface = dock ?: return
        if (!before.grounded || !body.grounded || plan.id == BehaviorId.EAT) return
        val wasOn = surface.holds(before.position)
        if (wasOn == surface.holds(body.position)) return
        val leaps = if (wasOn) climbedDock else random.nextDouble() < CLIMB_CHANCE
        climbedDock = leaps && !wasOn
        if (leaps) body = hop(body, DOCK_HOP * speedScale())
    }

    private fun Rect.holds(point: Point) = point.x in left..right && point.y >= top

    private fun updateQuiet() {
        val wasQuiet = isQuiet()
        autoQuiet = detectsQuietScreen()
        if (isQuiet() && !wasQuiet) settleAtHome()
        if (!isQuiet() && wasQuiet) decide()
    }

    private fun detectsQuietScreen(): Boolean {
        val busyScreen = screen.quietReasons().isNotEmpty()
        if (!busyScreen) autoQuietDismissed = false
        return busyScreen && !autoQuietDismissed && settings.settings.value.autoQuiet
    }

    private fun endQuiet() {
        if (autoQuiet) autoQuietDismissed = true
        manualQuiet = false
        autoQuiet = false
    }

    private fun settleAtHome() {
        dragging = false
        reaction = null
        body = Body(home(), facingRight = body.facingRight)
        run(planFor(BehaviorId.GO_HOME_AND_SLEEP, Animation.SLEEP, Effect.ZZZ, MovementGoal.Stay, 60.seconds))
    }

    private fun updateTyping(now: Timestamp): Boolean {
        val count = input.keystrokeCount() ?: return false
        val previous = lastKeystrokes
        lastKeystrokes = count
        val wasTyping = isTyping()
        if (previous != null && count - previous >= TYPING_KEYS) typingUntil = now + TYPING_LINGER
        return isTyping() && !wasTyping
    }

    private fun coversFocusedWindow(): Boolean {
        if (plan.id == BehaviorId.GO_HOME_AND_SLEEP) return false
        val window = windows.focusedWindow() ?: return false
        return coversWindow(body.position, window, petWidth())
    }

    private fun stepAside() {
        val window = windows.focusedWindow() ?: return
        val spot = watchSpot(window, ground, body.position, petWidth()) ?: home()
        val goal = MovementGoal.WalkTo(spot).insideGround()
        if (plan.movement == goal) return
        run(planFor(BehaviorId.WATCH_TYPING, Animation.SIT, null, goal, 10.seconds))
    }

    private fun MovementGoal.insideGround(): MovementGoal {
        return when (this) {
            is MovementGoal.WalkTo -> MovementGoal.WalkTo(ground.clampFeet(to, petWidth()))
            is MovementGoal.RunTo -> MovementGoal.RunTo(ground.clampFeet(to, petWidth()))
            MovementGoal.Stay, MovementGoal.Jump -> this
        }
    }

    private fun activeGoal(): MovementGoal = when {
        isHeld() -> MovementGoal.Stay
        !arrived -> plan.movement
        shouldJump() -> MovementGoal.Jump.also { pounced = true }
        else -> MovementGoal.Stay
    }

    private fun shouldJump(): Boolean = arrived && body.grounded && (
        plan.id == BehaviorId.TANTRUM ||
            (plan.id == BehaviorId.FOLLOW_CURSOR && plan.movement is MovementGoal.RunTo && !pounced) ||
            (plan.id == BehaviorId.CHASE_MOUSE && !pounced)
        )

    /** Something has the pet's attention, so it stays put (it can still fall). */
    private fun isHeld() = reaction != null || phase != ConversationPhase.IDLE

    private fun isMoving(): Boolean =
        !dragging && !isQuiet() &&
            (!body.grounded || isToyFlying() || (!isHeld() && (!arrived || shouldJump() || isBusyPlaying())))

    private fun isBusyPlaying() = isChasingToy() || plan.id == BehaviorId.CHASE_TAIL

    private fun isAsleep() = plan.id == BehaviorId.GO_HOME_AND_SLEEP && arrived

    private fun isQuiet() = autoQuiet || manualQuiet

    private fun isTyping() = typingUntil?.let { clock.now() < it } == true

    private fun scale() = settings.settings.value.pixelScale
    private fun petWidth() = SPRITE_SIZE * scale()
    /** Follows the size level, not the shrunken pixels, and the smallest pet is not made to crawl. */
    private fun speedScale() = settings.settings.value.scale.coerceAtLeast(2) / 3.0

    private fun homeX(): Double {
        val half = HOUSE_WIDTH * scale() / 2.0
        return when (settings.settings.value.homeCorner) {
            Corner.LEFT -> ground.left + half
            Corner.RIGHT -> ground.right - half
        }
    }

    private fun home() = Point(homeX(), ground.bottom)

    private fun foodDropSpot(): Point {
        val offset = petWidth() * 1.4
        val towardCenter = if (body.position.x < ground.centerX) offset else -offset
        return ground.clampFeet(Point(body.position.x + towardCenter, body.position.y), petWidth())
    }

    private fun besideFood(): Point {
        val spot = food ?: return body.position
        val side = if (body.position.x < spot.x) -1 else 1
        return Point(spot.x + side * petWidth() * 0.4, spot.y)
    }

    private fun appearance(): Pair<Animation, Effect?> {
        val current = reaction
        return when {
            dragging -> Animation.DRAGGED to Effect.SWEAT
            !body.grounded -> Animation.JUMP to plan.effect.takeIf { plan.id == BehaviorId.TANTRUM }
            current != null -> current.animation to current.effect
            phase == ConversationPhase.ATTENTIVE -> Animation.SIT to null
            phase == ConversationPhase.LISTENING -> Animation.LISTEN to Effect.WAVES
            phase == ConversationPhase.THINKING -> Animation.THINK to Effect.THINK
            phase == ConversationPhase.TALKING -> Animation.TALK to null
            !arrived -> (if (plan.movement is MovementGoal.RunTo) sprint else walk) to null
            else -> plan.animation to plan.effect
        }
    }

    private fun buildSnapshot(): PetSnapshot {
        val (animation, effect) = appearance()
        val configured = settings.settings.value
        return PetSnapshot(
            body = body,
            animation = animation,
            effect = effect,
            behavior = plan.id,
            mood = state.mood.current,
            needs = state.needs,
            species = configured.species,
            scale = configured.pixelScale,
            homeX = homeX(),
            groundY = ground.bottom,
            foodY = food?.y ?: ground.bottom,
            foodX = food?.x,
            quiet = isQuiet(),
            isMoving = isMoving(),
            toy = toyOnScreen(),
        )
    }

    private fun publish() {
        mutableSnapshot.value = buildSnapshot()
    }

    private companion object {
        val TICK = 1.seconds
        val TYPING_LINGER = 4.seconds
        val TRAVEL_LIMIT = 60.seconds
        const val TYPING_KEYS = 2
        const val CLIMB_CHANCE = 0.65
        const val DOCK_HOP = 48.0
        val AWAY_AFTER = 10.minutes
        val WALKING_CALL_GAP = 4.minutes
        const val WALKING_CALL_CHANCE = 0.02
        const val FULL_VOLUME = 1.0
        /** Calls made while strolling around are background noise: 80% quieter. */
        const val WALKING_CALL_VOLUME = 0.2
        const val FETCH_CALL_CHANCE = 0.7
        const val SHAKEN_CHANCE = 0.4
        const val SMITTEN_CHANCE = 0.3
        val TOY_PATIENCE = 20.seconds
        val SPIN_STEP = 160.milliseconds
        const val PLAY_BOOST = 2.2
        /** Where a carried toy sits, in sprite pixels from the feet. */
        const val MOUTH_AHEAD = 11.0
        const val MOUTH_UP = 8.0
        val TIMED_PLAYS = setOf(BehaviorId.CHASE_MOUSE, BehaviorId.ZOOMIES, BehaviorId.CHASE_TAIL)
        val PLAYS = TIMED_PLAYS + BehaviorId.FETCH
        val WALKING_BEHAVIORS = setOf(BehaviorId.WANDER, BehaviorId.FOLLOW_CURSOR)
        val MOOD_CALL_GAP = 1.minutes
        val PETTING_CALL_GAP = 20.seconds
        const val PETTING_CALL_CHANCE = 0.8
        val CALL_CHANCE = mapOf(
            BehaviorId.TANTRUM to 1.0,
            BehaviorId.ASK_FOR_FOOD to 1.0,
            BehaviorId.HAPPY_SUN to 0.7,
            BehaviorId.SAD_UNDER_RAIN to 0.6,
            BehaviorId.BORED to 0.4,
            BehaviorId.GRUMPY to 0.4,
            BehaviorId.FOLLOW_CURSOR to 0.3,
            BehaviorId.CHASE_MOUSE to 0.5,
            BehaviorId.ZOOMIES to 0.5,
            BehaviorId.EMOTE to 0.35,
        )
        const val MOOD_EVERY = 30L
        const val QUIET_EVERY = 3L
        /** The service keeps its readings for a while, so most checks cost nothing. */
        const val WEATHER_EVERY = 60L
        const val SAVE_EVERY = 60L
        val INTERRUPTIBLE =
            setOf(
                BehaviorId.WANDER, BehaviorId.IDLE, BehaviorId.SIT, BehaviorId.FOLLOW_CURSOR, BehaviorId.EMOTE,
            ) + TIMED_PLAYS
    }
}
