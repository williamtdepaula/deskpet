package pet.feature.chat

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object PetColors {
    val Paper = Color(0xFFFFF9EF)
    val Ink = Color(0xFF281A12)
    val Accent = Color(0xFFB85C1E)
    val Soft = Color(0xFFF1E4D0)
}

@Composable
fun PetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = PetColors.Accent,
            onPrimary = Color.White,
            secondaryContainer = PetColors.Soft,
            onSecondaryContainer = PetColors.Ink,
            background = PetColors.Paper,
            surface = PetColors.Paper,
            onSurface = PetColors.Ink,
            onBackground = PetColors.Ink,
        ),
        content = content,
    )
}
