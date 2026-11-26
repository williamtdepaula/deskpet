package pet.feature.pet

import pet.domain.Animation
import pet.domain.Effect
import pet.domain.SpeciesId
import kotlin.test.Test
import kotlin.test.assertTrue

class AssetsTest {
    private val assets = ClasspathSpriteAssets()

    @Test
    fun everySpeciesHasEveryAnimationAndProp() {
        SpeciesId.entries.forEach { species ->
            val sheet = assets.pet(species)
            Animation.entries.forEach { animation ->
                val clip = sheet.meta.clip(animation)
                assertTrue((clip.row + 1) * sheet.meta.frameHeight <= sheet.image.height)
                assertTrue(clip.frames * sheet.meta.frameWidth <= sheet.image.width)
            }
            PropKind.entries.forEach { assets.prop(species, it) }
            assets.trayIcon(species)
        }
        Effect.entries.forEach { assets.effects().meta.clip(it) }
    }
}
