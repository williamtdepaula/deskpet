package pet.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pet.feature.chat.PetColors

class MenuEntry(val label: String, val onClick: () -> Unit)

const val MENU_WIDTH = 190
const val MENU_ITEM_HEIGHT = 32
const val MENU_PADDING = 6

@Composable
fun ContextMenu(entries: List<MenuEntry>) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxSize()
            .background(PetColors.Paper, shape)
            .border(2.dp, PetColors.Ink, shape)
            .padding(MENU_PADDING.dp),
    ) {
        entries.forEach { entry ->
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Text(
                entry.label,
                Modifier.fillMaxWidth()
                    .height(MENU_ITEM_HEIGHT.dp)
                    .background(if (hovered) PetColors.Soft else Color.Transparent, RoundedCornerShape(6.dp))
                    .hoverable(interaction)
                    .clickable(onClick = entry.onClick)
                    .wrapContentHeight()
                    .padding(horizontal = 10.dp),
                fontSize = 13.sp,
                color = PetColors.Ink,
            )
        }
    }
}
