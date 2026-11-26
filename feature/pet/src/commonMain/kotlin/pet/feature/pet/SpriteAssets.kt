package pet.feature.pet

import androidx.compose.ui.graphics.ImageBitmap
import pet.domain.SpeciesId

enum class PropKind { HOUSE, FOOD, TOY }

class PetSheet(val image: ImageBitmap, val meta: SpriteMeta)
class EffectSheet(val image: ImageBitmap, val meta: EffectMeta)

/** Implementations load each image once and cache it. */
interface SpriteAssets {
    fun pet(species: SpeciesId): PetSheet
    fun effects(): EffectSheet
    fun prop(species: SpeciesId, kind: PropKind): ImageBitmap
    fun trayIcon(species: SpeciesId): ImageBitmap
}
