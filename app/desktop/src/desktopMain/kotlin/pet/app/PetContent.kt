package pet.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import pet.domain.InputSensor
import pet.domain.Point
import pet.feature.pet.PetSprite
import pet.feature.pet.PetViewModel
import pet.feature.pet.SpriteAssets
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

private fun millis() = System.nanoTime() / 1_000_000

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PetContent(
    viewModel: PetViewModel,
    assets: SpriteAssets,
    input: InputSensor,
    onClick: () -> Unit,
    onMenu: (Point) -> Unit,
) {
    val pet by viewModel.state.collectAsState()
    var pressed by remember { mutableStateOf(false) }

    // Frames are only requested while the pet moves; otherwise the sprite ticks at its own rate.
    LaunchedEffect(pet.isMoving) {
        if (!pet.isMoving) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                viewModel.onFrame((now - previous).nanoseconds)
                previous = now
            }
        }
    }
    LaunchedEffect(pressed) {
        while (pressed) {
            delay(200.milliseconds)
            viewModel.onHold(millis())
        }
    }

    Box(
        Modifier.pointerInput(viewModel) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    // Screen coordinates, since the window itself moves while dragging.
                    val pointer = input.cursorPosition() ?: continue
                    when (event.type) {
                        PointerEventType.Press ->
                            if (event.buttons.isSecondaryPressed || event.keyboardModifiers.isCtrlPressed) {
                                onMenu(pointer)
                            } else {
                                pressed = true
                                viewModel.onPress(pointer, millis())
                            }
                        PointerEventType.Move ->
                            if (pressed) viewModel.onDrag(pointer) else viewModel.onHover(pointer.x, millis())
                        PointerEventType.Release -> if (pressed) {
                            pressed = false
                            if (viewModel.onRelease()) onClick()
                        }
                        PointerEventType.Exit -> viewModel.onExit()
                    }
                }
            }
        },
    ) {
        PetSprite(
            assets.pet(pet.species),
            assets.effects(),
            pet.animation,
            pet.effect,
            pet.body.facingRight,
            pet.scale,
        )
    }
}
