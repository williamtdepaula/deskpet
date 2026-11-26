package pet.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import pet.domain.InputSensor
import pet.feature.pet.PetViewModel
import pet.feature.pet.PixelImage
import pet.feature.pet.PropKind
import pet.feature.pet.SpriteAssets

/** The toy, which can be grabbed and flung. */
@Composable
fun ToyContent(viewModel: PetViewModel, assets: SpriteAssets, input: InputSensor) {
    val pet by viewModel.state.collectAsState()
    Box(
        Modifier.pointerInput(viewModel) {
            awaitPointerEventScope {
                var held = false
                while (true) {
                    val event = awaitPointerEvent()
                    // Screen coordinates, since the window itself moves with the toy.
                    val pointer = input.cursorPosition() ?: continue
                    val millis = System.nanoTime() / 1_000_000
                    when (event.type) {
                        PointerEventType.Press -> {
                            held = true
                            viewModel.onToyPress(pointer, millis)
                        }
                        PointerEventType.Move -> if (held) viewModel.onToyDrag(pointer, millis)
                        PointerEventType.Release -> if (held) {
                            held = false
                            viewModel.onToyRelease(pointer, millis)
                        }
                    }
                }
            }
        },
    ) {
        PixelImage(assets.prop(pet.species, PropKind.TOY), pet.scale)
    }
}
