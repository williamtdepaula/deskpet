package pet.app

import pet.domain.PetSnapshot
import pet.domain.Point
import pet.domain.Rect
import pet.feature.pet.PetLayout
import pet.feature.pet.SpriteMeta
import java.awt.Rectangle
import kotlin.math.roundToInt

fun petBounds(pet: PetSnapshot, sprite: SpriteMeta): Rectangle {
    val width = sprite.frameWidth * pet.scale
    val hasEffect = pet.effect != null
    return Rectangle(
        (pet.body.position.x - width / 2.0).roundToInt(),
        (pet.body.position.y - pet.body.height - PetLayout.feetOffset(sprite, hasEffect) * pet.scale).roundToInt(),
        width.roundToInt(),
        (PetLayout.height(sprite, hasEffect) * pet.scale).roundToInt(),
    )
}

/** A prop standing on the ground, centred on [centerX]. Sizes are in sprite pixels. */
fun propBounds(centerX: Double, groundY: Double, width: Int, height: Int, scale: Double) = Rectangle(
    (centerX - width * scale / 2.0).roundToInt(),
    (groundY - height * scale).roundToInt(),
    (width * scale).roundToInt(),
    (height * scale).roundToInt(),
)

/** Centred on [anchor], above it or below when there is no room above, kept inside the screen. */
fun bubbleBounds(anchor: Rectangle, width: Int, height: Int, screen: Rect): Rectangle {
    val above = anchor.y - height - 4
    val y = if (above >= screen.top) above else anchor.y + anchor.height + 4
    return inside(Rectangle(anchor.x + anchor.width / 2 - width / 2, y, width, height), screen)
}

/** Beside the pet, on whichever side faces the middle of the screen. */
fun panelBounds(anchor: Rectangle, width: Int, height: Int, screen: Rect): Rectangle {
    val onLeft = anchor.centerX > screen.centerX
    val x = if (onLeft) anchor.x - width - 8 else anchor.x + anchor.width + 8
    return inside(Rectangle(x, anchor.y + anchor.height - height, width, height), screen)
}

/** A menu opening upwards or downwards from the pointer so it stays visible. */
fun menuBounds(at: Point, width: Int, height: Int, screen: Rect): Rectangle {
    val y = if (at.y + height > screen.bottom) at.y - height else at.y
    return inside(Rectangle(at.x.roundToInt(), y.roundToInt(), width, height), screen)
}

private fun inside(bounds: Rectangle, screen: Rect): Rectangle {
    val maxX = (screen.right - bounds.width).coerceAtLeast(screen.left)
    val maxY = (screen.bottom - bounds.height).coerceAtLeast(screen.top)
    bounds.x = bounds.x.toDouble().coerceIn(screen.left, maxX).roundToInt()
    bounds.y = bounds.y.toDouble().coerceIn(screen.top, maxY).roundToInt()
    return bounds
}
