package pet.feature.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pet.domain.Animation
import pet.domain.Effect
import pet.domain.MODEL_SHRINK
import pet.domain.SIZE_LEVELS
import pet.domain.Species
import pet.domain.SpeciesId
import kotlin.math.roundToInt

/** Previews every species, animation and effect, like preview.html. */
@Composable
fun DebugScreen(assets: SpriteAssets) {
    var species by remember { mutableStateOf(SpeciesId.DUCK) }
    var animation by remember { mutableStateOf(Animation.IDLE) }
    var effect by remember { mutableStateOf<Effect?>(null) }
    var scale by remember { mutableStateOf(3 * MODEL_SHRINK) }
    var facingRight by remember { mutableStateOf(true) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(240.dp).background(Color(0xFF9EC9E8)), Alignment.BottomCenter) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                PixelImage(assets.prop(species, PropKind.HOUSE), scale)
                PetSprite(assets.pet(species), assets.effects(), animation, effect, facingRight, scale)
                PixelImage(assets.prop(species, PropKind.FOOD), scale)
            }
        }
        Choices("Espécie", SpeciesId.entries, species, { Species.of(it).displayName }) { species = it }
        Choices("Animação", Animation.entries, animation, { it.name.lowercase() }) { animation = it }
        Choices("Efeito", listOf(null) + Effect.entries, effect, { it?.name?.lowercase() ?: "nenhum" }) { effect = it }
        Choices("Escala", SIZE_LEVELS.map { it * MODEL_SHRINK }, scale, { "${(it / MODEL_SHRINK).roundToInt()}x" }) {
            scale = it
        }
        Choices("Direção", listOf(true, false), facingRight, { if (it) "direita" else "esquerda" }) { facingRight = it }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(title, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}
