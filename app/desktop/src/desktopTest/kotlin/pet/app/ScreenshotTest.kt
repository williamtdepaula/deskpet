package pet.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import org.jetbrains.skia.EncodedImageFormat
import pet.domain.ChatMessage
import pet.domain.ChatSession
import pet.domain.Timestamp
import pet.domain.AiProvider
import pet.domain.Animation
import pet.domain.Effect
import pet.domain.MODEL_SHRINK
import pet.domain.PermissionStatus
import pet.domain.Settings
import pet.domain.SpeciesId
import pet.feature.chat.Bubble
import pet.feature.chat.ChatActions
import pet.feature.chat.ChatPanel
import pet.feature.chat.ChatUiState
import pet.feature.chat.PetTheme
import pet.feature.chat.SpeechBubble
import pet.feature.pet.ClasspathSpriteAssets
import pet.feature.pet.DebugScreen
import pet.feature.pet.PetSprite
import java.io.File
import kotlin.test.Test

/** Renders every screen off screen into build/screenshots, to check them without opening the app. */
class ScreenshotTest {
    private val assets = ClasspathSpriteAssets()

    private fun render(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        ImageComposeScene(width, height, Density(1f)) { PetTheme { content() } }.use { scene ->
            val png = requireNotNull(scene.render().encodeToData(EncodedImageFormat.PNG))
            File("build/screenshots").apply { mkdirs() }.resolve("$name.png").writeBytes(png.bytes)
        }
    }

    @Test
    fun screens() {
        render("sprites", 700, 360) {
            Column(Modifier.fillMaxSize().background(Color(0xFF6C8CA8)).padding(8.dp)) {
                SpeciesId.entries.forEach { species ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf(
                            Animation.IDLE to null, Animation.WALK to null, Animation.SAD to Effect.RAIN,
                            Animation.SLEEP to Effect.ZZZ, Animation.TANTRUM to Effect.ANGER,
                        ).forEachIndexed { index, (animation, effect) ->
                            PetSprite(assets.pet(species), assets.effects(), animation, effect, index != 1, 3 * MODEL_SHRINK)
                        }
                    }
                }
            }
        }
        render("chat", 340, 380) {
            val state = ChatUiState(
                petName = "Bolota",
                panelOpen = true,
                messages = listOf(ChatMessage(true, "abra o Safari"), ChatMessage(false, "Abrindo Safari!")),
            )
            ChatPanel(state, ChatActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}))
        }
        render("conversations", 340, 380) {
            val state = ChatUiState(
                petName = "Bolota",
                panelOpen = true,
                showingSessions = true,
                sessionId = 2,
                sessions = listOf("Receita de bolo de cenoura com cobertura de chocolate", "abra o Safari")
                    .mapIndexed { index, title -> ChatSession(2L - index, title, Timestamp(0)) },
            )
            ChatPanel(state, ChatActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}))
        }
        render("bubble", 280, 120) {
            Box { SpeechBubble(Bubble("Oi! Estou com um pouco de fome, mas posso ajudar sim…", true), {}, {}, speaking = true) }
        }
        render("settings", 520, 720) { Surface { SettingsScreen(Settings(), PermissionStatus.GRANTED, listOf("Luciana", "Eddy (Portuguese (Brazil))")) {} } }
        render("settings-ai", 520, 1400) {
            Surface {
                SettingsScreen(
                    Settings(aiProvider = AiProvider.CLAUDE_CODE), PermissionStatus.GRANTED, listOf("Luciana"),
                ) {}
            }
        }
        render("debug", 760, 760) { Surface { DebugScreen(assets) } }
    }
}
