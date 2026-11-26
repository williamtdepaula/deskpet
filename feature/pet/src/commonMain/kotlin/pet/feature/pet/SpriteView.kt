package pet.feature.pet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pet.domain.Animation
import pet.domain.Effect
import kotlin.time.Duration.Companion.milliseconds

/** Frame of [clip], advancing at the clip's own rate so a still pet costs almost no CPU. */
@Composable
private fun rememberFrame(clip: Clip, key: Any): Int {
    var frame by remember(key) { mutableStateOf(0) }
    LaunchedEffect(key) {
        var elapsed = 0L
        while (true) {
            delay(clip.frameMillis)
            elapsed += clip.frameMillis
            frame = clip.frameAt(elapsed.milliseconds)
            if (!clip.loop && frame == clip.frames - 1) break
        }
    }
    return frame
}

/**
 * Crisp pixels when drawn at full size or larger. Smaller than that, skipping pixels would drop whole eyes,
 * so neighbours are blended instead.
 */
private fun filterFor(pixel: Float) = if (pixel < 1f) FilterQuality.Medium else FilterQuality.None

private fun DrawScope.drawFrame(image: ImageBitmap, column: Int, row: Int, width: Int, height: Int, top: Float, pixel: Float) {
    drawImage(
        image = image,
        srcOffset = IntOffset(column * width, row * height),
        srcSize = IntSize(width, height),
        dstOffset = IntOffset(0, top.toInt()),
        dstSize = IntSize((width * pixel).toInt(), (height * pixel).toInt()),
        filterQuality = filterFor(pixel),
    )
}

@Composable
fun PetSprite(
    pet: PetSheet,
    effects: EffectSheet,
    animation: Animation,
    effect: Effect?,
    facingRight: Boolean,
    scale: Double,
    modifier: Modifier = Modifier,
) {
    val clip = pet.meta.clip(animation)
    val frame = rememberFrame(clip, pet to animation)
    val effectClip = effect?.let(effects.meta::clip)
    val effectFrame = effectClip?.let { rememberFrame(it, effect) } ?: 0
    val height = PetLayout.height(pet.meta, effect != null)

    Canvas(modifier.size((pet.meta.frameWidth * scale).dp, (height * scale).dp)) {
        val pixel = size.width / pet.meta.frameWidth
        val spriteTop = (height - pet.meta.frameHeight) * pixel
        // The sheets face right.
        scale(scaleX = if (facingRight) 1f else -1f, scaleY = 1f) {
            drawFrame(pet.image, frame, clip.row, pet.meta.frameWidth, pet.meta.frameHeight, spriteTop, pixel)
        }
        if (effectClip != null) {
            drawFrame(effects.image, effectFrame, effectClip.row, effects.meta.frameWidth, effects.meta.frameHeight, 0f, pixel)
        }
    }
}

@Composable
fun PixelImage(image: ImageBitmap, scale: Double, modifier: Modifier = Modifier) {
    Canvas(modifier.size((image.width * scale).dp, (image.height * scale).dp)) {
        drawImage(
            image = image,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = filterFor(size.width / image.width),
        )
    }
}
