package pet.feature.pet

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import pet.domain.Species
import pet.domain.SpeciesId

class ClasspathSpriteAssets : SpriteAssets {
    private val images = mutableMapOf<String, ImageBitmap>()
    private val pets = mutableMapOf<SpeciesId, PetSheet>()
    private val effectSheet by lazy {
        EffectSheet(image("effects/effects.png"), spriteJson.decodeFromString<EffectMeta>(text("effects/effects.json")))
    }

    override fun pet(species: SpeciesId): PetSheet = pets.getOrPut(species) {
        val name = Species.of(species).assetName
        PetSheet(image("sprites/$name.png"), spriteJson.decodeFromString<SpriteMeta>(text("sprites/$name.json")))
    }

    override fun effects(): EffectSheet = effectSheet

    override fun prop(species: SpeciesId, kind: PropKind): ImageBitmap =
        image("props/${Species.of(species).assetName}_${kind.name.lowercase()}.png")

    override fun trayIcon(species: SpeciesId): ImageBitmap =
        image("icons/${Species.of(species).assetName}_tray@2x.png")

    private fun image(path: String): ImageBitmap =
        images.getOrPut(path) { Image.makeFromEncoded(bytes(path)).toComposeImageBitmap() }

    private fun text(path: String) = bytes(path).decodeToString()

    private fun bytes(path: String): ByteArray =
        requireNotNull(javaClass.classLoader.getResourceAsStream(path)) { "Asset não encontrado: $path" }
            .use { it.readBytes() }
}
