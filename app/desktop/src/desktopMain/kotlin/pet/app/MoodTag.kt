package pet.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pet.domain.Mood
import pet.feature.chat.PetColors

const val MOOD_TAG_WIDTH = 140
const val MOOD_TAG_HEIGHT = 32

/** Reports the pointer being over this element, without taking its clicks. Leaving is checked by the caller. */
fun Modifier.onPointerOver(over: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val type = awaitPointerEvent().type
            if (type == PointerEventType.Enter || type == PointerEventType.Move) over()
        }
    }
}

/** The pet's current emotion, shown while the pointer rests on it or on its house. */
@Composable
fun MoodTag(mood: Mood) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Text(
            mood.label.replaceFirstChar { it.uppercase() },
            Modifier.background(PetColors.Paper, shape)
                .border(2.dp, PetColors.Ink, shape)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            fontSize = 13.sp,
            color = PetColors.Ink,
        )
    }
}
