package pet.core

import pet.domain.Point
import pet.domain.Rect

/**
 * Where to stand to watch someone type without ever covering the window's text: beside the window, or else
 * below or above it. [pet] is where the pet is now. Null when there is no such place.
 */
fun watchSpot(window: Rect, area: Rect, pet: Point, petSize: Double): Point? {
    val half = petSize / 2
    val level = area.clampFeet(pet, petSize).y
    val along = area.clampFeet(Point(window.right - half, level), petSize).x
    return when {
        window.left - area.left >= petSize -> Point(window.left - half, level)
        area.right - window.right >= petSize -> Point(window.right + half, level)
        area.bottom - window.bottom >= petSize -> Point(along, area.bottom)
        window.top - area.top >= petSize -> Point(along, window.top)
        else -> null
    }
}

fun coversWindow(pet: Point, window: Rect, petSize: Double): Boolean =
    pet.y > window.top && pet.y - petSize < window.bottom &&
        pet.x + petSize / 2 > window.left && pet.x - petSize / 2 < window.right
