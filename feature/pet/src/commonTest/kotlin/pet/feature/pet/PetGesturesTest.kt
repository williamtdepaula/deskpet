package pet.feature.pet

import kotlinx.coroutines.flow.MutableStateFlow
import pet.domain.Animation
import pet.domain.BehaviorId
import pet.domain.Body
import pet.domain.Mood
import pet.domain.Needs
import pet.domain.PetInput
import pet.domain.PetRuntime
import pet.domain.PetSnapshot
import pet.domain.Point
import pet.domain.SpeciesId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private class FakePet : PetRuntime {
    val inputs = mutableListOf<PetInput>()
    override val snapshot = MutableStateFlow(
        PetSnapshot(
            Body(Point(0.0, 0.0)), Animation.IDLE, null, BehaviorId.IDLE, Mood.HAPPY, Needs.INITIAL,
            SpeciesId.DOG, 3.0, 0.0, 0.0,
        ),
    )
    override fun send(input: PetInput) {
        inputs += input
    }
    override fun advance(dt: Duration) = Unit
    override fun start() = Unit
    override suspend fun stop() = Unit
}

class PetViewModelTest {
    private val pet = FakePet()
    private val viewModel = PetViewModel(pet)

    @Test
    fun quickPressAndReleaseIsAClick() {
        viewModel.onPress(Point(10.0, 10.0), 0)
        assertTrue(viewModel.onRelease())
        assertEquals<List<PetInput>>(listOf(PetInput.Poke), pet.inputs)
    }

    @Test
    fun movingWhilePressedDrags() {
        viewModel.onPress(Point(10.0, 10.0), 0)
        viewModel.onDrag(Point(12.0, 10.0))
        viewModel.onDrag(Point(60.0, 10.0))
        viewModel.onDrag(Point(80.0, 20.0))
        viewModel.onRelease()
        assertEquals(
            listOf(PetInput.DragStart(Point(60.0, 64.0)), PetInput.DragMove(Point(80.0, 74.0)), PetInput.DragEnd),
            pet.inputs,
        )
    }

    @Test
    fun holdingStillIsACaressNotAClick() {
        viewModel.onPress(Point(10.0, 10.0), 0)
        viewModel.onHold(700)
        assertEquals(false, viewModel.onRelease())
        assertEquals<List<PetInput>>(listOf(PetInput.Stroke), pet.inputs)
    }

    @Test
    fun movingBackAndForthIsACaress() {
        listOf(0.0, 30.0, 0.0, 30.0, 0.0, 30.0).forEachIndexed { i, x -> viewModel.onHover(x, i * 100L) }
        assertEquals<List<PetInput>>(listOf(PetInput.Stroke), pet.inputs)
    }

    @Test
    fun passingOverOnceDoesNothing() {
        val gestures = PetGestureRecognizer()
        listOf(0.0, 20.0, 40.0, 60.0).forEach { assertNull(gestures.hover(it, 0)) }
    }
}

class ClipTest {
    @Test
    fun loopingClipsWrapAround() =
        assertEquals(1, Clip(0, 4, 4, true).frameAt(1.25.seconds))

    @Test
    fun oneShotClipsHoldTheLastFrame() =
        assertEquals(3, Clip(0, 4, 8, false).frameAt(5.seconds))
}
