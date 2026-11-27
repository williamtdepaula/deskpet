package pet.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pet.domain.AiProvider
import pet.domain.Corner
import pet.domain.Hotkey
import pet.domain.InputSensor
import pet.domain.LoginItem
import pet.domain.PermissionStatus
import pet.domain.SIZE_LEVELS
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.domain.Species
import pet.domain.SpeciesId
import pet.domain.SpokenPart
import pet.domain.TextToSpeech
import pet.domain.WeatherService
import kotlin.math.roundToInt

class SettingsViewModel(
    private val repository: SettingsRepository,
    input: InputSensor,
    private val textToSpeech: TextToSpeech,
    private val weather: WeatherService,
    private val loginItem: LoginItem,
    private val scope: CoroutineScope,
) : ViewModel() {
    private val mutableOpenAtLogin = MutableStateFlow(readOpenAtLogin())
    /** Null when this copy of the app cannot be opened at login. */
    val openAtLogin: StateFlow<Boolean?> = mutableOpenAtLogin.asStateFlow()

    /** The system, not the settings database, is what knows this, so it is read back after each change. */
    fun setOpenAtLogin(enabled: Boolean) {
        loginItem.setEnabled(enabled)
        mutableOpenAtLogin.value = readOpenAtLogin()
    }

    private fun readOpenAtLogin() = if (loginItem.available) loginItem.isEnabled() else null

    private val mutableWeather = MutableStateFlow<String?>(null)
    /** The answer to the last "Ver clima", so the user can tell the right city was found. */
    val weatherCheck: StateFlow<String?> = mutableWeather.asStateFlow()

    fun checkWeather() {
        mutableWeather.value = "Consultando…"
        scope.launch { mutableWeather.value = weather.report().message() }
    }

    private val mutableRecording = MutableStateFlow<HotkeySlot?>(null)
    /** The shortcut waiting for a new combination, during which no shortcut is registered. */
    val recording: StateFlow<HotkeySlot?> = mutableRecording.asStateFlow()

    private val mutableProblem = MutableStateFlow<String?>(null)
    /** Why the last combination pressed was refused. */
    val hotkeyProblem: StateFlow<String?> = mutableProblem.asStateFlow()

    fun record(slot: HotkeySlot) {
        mutableProblem.value = null
        mutableRecording.value = slot
    }

    fun cancelRecording() {
        mutableProblem.value = null
        mutableRecording.value = null
    }

    /** Keeps recording while the combination cannot be used. */
    fun capture(hotkey: Hotkey) {
        val slot = recording.value ?: return
        val other = HotkeySlot.entries.first { it != slot }
        val problem = hotkey.problem()
            ?: "Essa combinação já é de \"${other.title}\".".takeIf { other.read(state.value) == hotkey }
        mutableProblem.value = problem
        if (problem != null) return
        change { slot.write(it, hotkey) }
        mutableRecording.value = null
    }

    private val mutableVoices = MutableStateFlow(emptyList<String>())
    val voices: StateFlow<List<String>> = mutableVoices.asStateFlow()

    val state: StateFlow<Settings> = repository.settings
    val typingPermission: StateFlow<PermissionStatus> = input.typingPermission

    fun change(transform: (Settings) -> Settings) {
        scope.launch { repository.update(transform) }
    }

    fun loadVoices() {
        scope.launch { mutableVoices.value = textToSpeech.voices() }
    }

    /** Says a sample sentence, even with spoken answers turned off, so voices can be compared. */
    fun previewVoice(voice: String) {
        scope.launch { textToSpeech.speak(listOf(SpokenPart.Words("Oi! Eu sou ${state.value.petName}. Gostou da minha voz?")), voice) }
    }
}

@Composable
fun SettingsScreen(
    settings: Settings,
    typingPermission: PermissionStatus,
    voices: List<String> = emptyList(),
    onPreviewVoice: (String) -> Unit = {},
    weatherCheck: String? = null,
    onCheckWeather: () -> Unit = {},
    recorder: HotkeyRecorder = HotkeyRecorder(),
    openAtLogin: Boolean? = null,
    onOpenAtLogin: (Boolean) -> Unit = {},
    onChange: ((Settings) -> Settings) -> Unit,
) {
    // The field keeps its own text so the cursor never jumps while the value is being saved.
    var name by remember { mutableStateOf(settings.petName) }
    var city by remember { mutableStateOf(settings.city) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Options("Espécie", SpeciesId.entries, settings.species, { Species.of(it).displayName }) { choice ->
            onChange { it.copy(species = choice) }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { text ->
                name = text.take(24)
                if (name.isNotBlank()) onChange { it.copy(petName = name.trim()) }
            },
            label = { Text("Nome do pet") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        HorizontalDivider()
        Assistant(settings, voices, onPreviewVoice, recorder, onChange)
        HorizontalDivider()
        OutlinedTextField(
            value = city,
            onValueChange = { text ->
                city = text.take(60)
                onChange { it.copy(city = city.trim()) }
            },
            label = { Text("Cidade (para o clima)") },
            placeholder = { Text("Cidade, Estado") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = onCheckWeather, enabled = settings.city.isNotBlank()) { Text("Ver clima") }
        weatherCheck?.let { Text(it) }
        Text(
            "Com a cidade preenchida, o clima mexe no humor do pet. A cidade é consultada no open-meteo.com; " +
                "deixe em branco para desligar.",
            fontSize = 12.sp,
        )
        Toggle("Sons do bicho durante o dia", settings.animalSounds) { on -> onChange { it.copy(animalSounds = on) } }
        Options("Tamanho", SIZE_LEVELS.toList(), settings.scale, { "${it}x" }) { choice -> onChange { it.copy(scale = choice) } }
        Options("Canto da casinha", Corner.entries, settings.homeCorner, { if (it == Corner.LEFT) "Esquerdo" else "Direito" }) {
                choice ->
            onChange { it.copy(homeCorner = choice) }
        }
        Toggle("Modo quieto automático, sem sons (tela cheia, Não Perturbe, compartilhamento)", settings.autoQuiet) { on ->
            onChange { it.copy(autoQuiet = on) }
        }
        if (openAtLogin != null) Toggle(if (isWindows) "Abrir ao iniciar o Windows" else "Abrir ao iniciar o Mac", openAtLogin, onOpenAtLogin)
        Column {
            val percent = (settings.specialEventsFrequency * 100).roundToInt()
            Text("Eventos especiais (emoções, brincadeiras, birra): $percent%", fontWeight = FontWeight.Bold)
            Slider(
                value = settings.specialEventsFrequency.toFloat(),
                onValueChange = { value -> onChange { it.copy(specialEventsFrequency = value.toDouble()) } },
            )
        }
        if (isWindows) {
            Text("No Windows o pet ainda não percebe digitação.", fontSize = 12.sp)
        } else if (typingPermission == PermissionStatus.DENIED) {
            Text("Sem permissão para perceber digitação: o pet não vai te assistir digitar.", fontSize = 12.sp)
        } else {
            Text("Digitação: o pet só conta quantas teclas foram pressionadas, nunca quais.", fontSize = 12.sp)
        }
    }
}

/** Everything that only makes sense with an AI stays hidden until one is picked. */
@Composable
private fun Assistant(
    settings: Settings,
    voices: List<String>,
    onPreviewVoice: (String) -> Unit,
    recorder: HotkeyRecorder,
    onChange: ((Settings) -> Settings) -> Unit,
) {
    Options("Inteligência artificial", AiProvider.entries, settings.aiProvider, ::providerLabel) { choice ->
        // A shortcut left waiting for keys would keep waiting after its field is gone.
        if (choice == AiProvider.NONE) recorder.onCancel()
        onChange { it.copy(aiProvider = choice, aiProviderDecided = true) }
    }
    if (!settings.assistantEnabled) {
        Text("Sem IA, ele é só um pet: não tem conversa, voz nem comandos.", fontSize = 12.sp)
        return
    }
    Text(
        "Usa o Claude instalado neste computador (comando claude -p) com a sua conta. " +
            "Instale-o e faça login rodando claude no terminal. Cada pergunta conta no limite do seu plano.",
        fontSize = 12.sp,
    )
    Options("Modelo do Claude", listOf("haiku", "sonnet", "opus", ""), settings.claudeModel, { it.ifEmpty { "padrão" } }) {
            choice ->
        onChange { it.copy(claudeModel = choice) }
    }
    Toggle("Não guardar histórico", settings.forgetHistory) { on -> onChange { it.copy(forgetHistory = on) } }
    Text(
        "Ligado, o Claude recebe só a mensagem atual, sem as anteriores, e gasta menos tokens. " +
            "As conversas continuam salvas no app.",
        fontSize = 12.sp,
    )
    Toggle("Falar as respostas em voz alta", settings.voiceEnabled) { on -> onChange { it.copy(voiceEnabled = on) } }
    Options("Voz (clique para ouvir)", listOf("") + voices, settings.voiceName, ::voiceLabel) { choice ->
        onChange { it.copy(voiceName = choice) }
        onPreviewVoice(choice)
    }
    Text(
        if (isWindows) {
            "Para falar em português, instale uma voz em Configurações → Hora e idioma → Fala → " +
                "Adicionar vozes → Português (Brasil). Depois reabra esta janela."
        } else {
            "Para vozes mais naturais, baixe uma versão Premium ou Aprimorada em Ajustes do Sistema → " +
                "Acessibilidade → Conteúdo Falado → Voz do Sistema → Gerenciar Vozes → Português (Brasil). " +
                "Depois reabra esta janela."
        },
        fontSize = 12.sp,
    )
    Hotkeys(settings, recorder, onChange)
    Text(
        if (isWindows) {
            "No Windows o pet ainda não ouve voz. No atalho, ⌥ é a tecla Alt."
        } else {
            "Para falar com ele, o macOS pede acesso ao Microfone e ao Reconhecimento de Fala."
        },
        fontSize = 12.sp,
    )
}

private fun providerLabel(provider: AiProvider) = when (provider) {
    AiProvider.NONE -> "Nenhuma (só o pet)"
    AiProvider.CLAUDE_CODE -> "Claude"
}

private fun voiceLabel(voice: String) =
    if (voice.isEmpty()) "Automática" else voice.replace(" (Portuguese (Brazil))", "")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Options(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(title, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}

@Composable
private fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onChange)
    }
}
