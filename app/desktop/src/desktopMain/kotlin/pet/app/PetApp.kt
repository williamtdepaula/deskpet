package pet.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.core.Koin
import pet.domain.AppActivator
import pet.domain.GlobalHotkeys
import pet.domain.InputSensor
import pet.domain.OverlayWindowStyler
import pet.domain.PetRuntime
import pet.domain.ScreenSensor
import pet.domain.Settings
import pet.domain.SettingsRepository
import pet.feature.chat.ChatActions
import pet.feature.chat.ChatPanel
import pet.feature.chat.ChatViewModel
import pet.feature.chat.PetTheme
import pet.feature.chat.PushToTalk
import pet.feature.chat.SpeechBubble
import pet.feature.pet.DebugScreen
import pet.feature.pet.PetViewModel
import pet.feature.pet.PixelImage
import pet.feature.pet.PropKind
import pet.feature.pet.SpriteAssets
import java.awt.Rectangle
import java.util.Optional
import kotlin.time.Duration.Companion.milliseconds
import pet.domain.PetSnapshot
import kotlinx.coroutines.delay

private const val PANEL_WIDTH = 340
private const val PANEL_HEIGHT = 380
private const val BUBBLE_WIDTH = 270

private class Dependencies(koin: Koin) {
    val app: AppViewModel = koin.get()
    val pet: PetViewModel = koin.get()
    val chat: ChatViewModel = koin.get()
    val settingsScreen: SettingsViewModel = koin.get()
    val runtime: PetRuntime = koin.get()
    val settings: SettingsRepository = koin.get()
    val assets: SpriteAssets = koin.get()
    val screen: ScreenSensor = koin.get()
    val input: InputSensor = koin.get()
    val hotkeys: GlobalHotkeys = koin.get()
    val styler: OverlayWindowStyler = koin.get()
    val activator: AppActivator = koin.get()
}

private fun visible(bounds: Rectangle?): Optional<Rectangle> = Optional.ofNullable(bounds)

@Composable
fun ApplicationScope.PetApp(koin: Koin) {
    val deps = remember { Dependencies(koin) }
    LaunchedEffect(Unit) { deps.runtime.start() }
    HotkeyListener(deps)
    PauseHotkeyListener(deps)
    PetOverlays(deps)
    MoodWindow(deps)
    ChatWindows(deps)
    MenuWindow(deps, quit = { deps.app.quit(::exitApplication) })
    MenuBar(deps, quit = { deps.app.quit(::exitApplication) })
    RegularWindows(deps)
}

@Composable
private fun HotkeyListener(deps: Dependencies) {
    LaunchedEffect(Unit) {
        val pushToTalk = PushToTalk(
            scope = this,
            onTap = deps.chat::dismissPanel,
            onHoldStart = deps.chat::startListening,
            onHoldEnd = deps.chat::stopListening,
        )
        // While a new combination is being recorded the current ones must reach the settings window.
        val pausedFlow = deps.app.state.map { it.paused }
        combine(deps.settings.settings, deps.settingsScreen.recording, pausedFlow) { settings, recording, paused ->
            settings.hotkey.takeIf { recording == null && settings.assistantEnabled && !paused }
        }.distinctUntilChanged().collectLatest { hotkey ->
            if (hotkey != null) deps.hotkeys.events(hotkey).collect(pushToTalk::handle)
        }
    }
}

/** The pause combination only belongs to the pet while it is talking; the rest of the time it types as usual. */
@Composable
private fun PauseHotkeyListener(deps: Dependencies) {
    LaunchedEffect(Unit) {
        combine(deps.chat.state, deps.settings.settings, deps.settingsScreen.recording) { chat, settings, recording ->
            settings.pauseHotkey.takeIf { chat.speaking && recording == null }
        }.distinctUntilChanged().collectLatest { hotkey ->
            if (hotkey != null) deps.hotkeys.pauseSpeech(hotkey).collect { deps.chat.togglePause() }
        }
    }
}

@Composable
private fun PetOverlays(deps: Dependencies) {
    // Window order, from back to front: house, food, pet, toy, bubble.
    val house = remember {
        combine(deps.runtime.snapshot, deps.app.state) { pet, app ->
            val bounds = propBounds(pet.homeX, pet.groundY, 48, 40, pet.scale)
            visible(bounds.takeUnless { app.paused })
        }
    }
    OverlayWindow("pet-house", 0, deps.styler, house) {
        val pet by deps.pet.state.collectAsState()
        // Clicking the house does the same as clicking the pet.
        Box(
            Modifier.onPointerOver { deps.app.hover(HoverTarget.HOUSE) }
                .clickable(interactionSource = null, indication = null, onClick = deps.chat::togglePanel),
        ) {
            PixelImage(deps.assets.prop(pet.species, PropKind.HOUSE), pet.scale)
        }
    }
    val food = remember {
        combine(deps.runtime.snapshot, deps.app.state) { pet, app ->
            val x = pet.foodX.takeUnless { app.paused }
            visible(x?.let { propBounds(it, pet.foodY, 16, 16, pet.scale) })
        }
    }
    OverlayWindow("pet-food", 1, deps.styler, food) {
        val pet by deps.pet.state.collectAsState()
        PixelImage(deps.assets.prop(pet.species, PropKind.FOOD), pet.scale)
    }
    val body = remember {
        combine(deps.runtime.snapshot, deps.app.state) { pet, app ->
            val bounds = petBounds(pet, deps.assets.pet(pet.species).meta)
            visible(bounds.takeUnless { app.paused })
        }
    }
    OverlayWindow("pet-body", 2, deps.styler, body) {
        Box(Modifier.onPointerOver { deps.app.hover(HoverTarget.PET) }) {
            PetContent(deps.pet, deps.assets, deps.input, onClick = deps.chat::togglePanel, onMenu = deps.app::openMenu)
        }
    }
    val toy = remember {
        combine(deps.runtime.snapshot, deps.app.state) { pet, app ->
            val at = pet.toy.takeUnless { app.paused }
            visible(at?.let { propBounds(it.x, it.y, 16, 16, pet.scale) })
        }
    }
    // In front of the pet, so it shows in its mouth.
    OverlayWindow("pet-toy", 3, deps.styler, toy) {
        ToyContent(deps.pet, deps.assets, deps.input)
    }
}

/** The window of whatever the pointer can rest on to read the mood. */
private fun hoverBounds(target: HoverTarget, pet: PetSnapshot, assets: SpriteAssets): Rectangle = when (target) {
    HoverTarget.PET -> petBounds(pet, assets.pet(pet.species).meta)
    HoverTarget.HOUSE -> propBounds(pet.homeX, pet.groundY, 48, 40, pet.scale)
}

@Composable
private fun MoodWindow(deps: Dependencies) {
    // The pet can walk out from under a still pointer without any exit event, so the position is checked.
    LaunchedEffect(Unit) {
        deps.app.state.map { it.hovered }.distinctUntilChanged().collectLatest { target ->
            while (target != null) {
                delay(150.milliseconds)
                val pointer = deps.input.cursorPosition()
                val area = hoverBounds(target, deps.runtime.snapshot.value, deps.assets)
                if (pointer == null || !area.contains(pointer.x, pointer.y)) deps.app.unhover(target)
            }
        }
    }
    val tag = remember {
        combine(deps.runtime.snapshot, deps.app.state, deps.chat.state) { pet, app, chat ->
            // A speech bubble takes the same spot and comes first.
            val target = app.hovered.takeUnless { app.paused || chat.bubble != null }
            visible(
                target?.let {
                    val anchor = hoverBounds(it, pet, deps.assets)
                    bubbleBounds(anchor, MOOD_TAG_WIDTH, MOOD_TAG_HEIGHT, deps.screen.visibleArea())
                },
            )
        }
    }
    val mood = remember { deps.runtime.snapshot.map { it.mood }.distinctUntilChanged() }
    OverlayWindow("pet-mood", 5, deps.styler, tag) {
        val current by mood.collectAsState(deps.runtime.snapshot.value.mood)
        PetTheme { MoodTag(current) }
    }
}

@Composable
private fun ChatWindows(deps: Dependencies) {
    val bubbleSize = remember { MutableStateFlow(IntSize(BUBBLE_WIDTH, 110)) }
    val bubble = remember {
        combine(deps.runtime.snapshot, deps.chat.state, bubbleSize) { pet, chat, size ->
            val anchor = petBounds(pet, deps.assets.pet(pet.species).meta)
            val shown = chat.bubble.takeUnless { pet.paused }
            visible(shown?.let { bubbleBounds(anchor, size.width, size.height, deps.screen.visibleArea()) })
        }
    }
    OverlayWindow("pet-bubble", 4, deps.styler, bubble) {
        val chat by deps.chat.state.collectAsState()
        val density = LocalDensity.current.density
        PetTheme {
            chat.bubble?.let { current ->
                Box(
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).onSizeChanged {
                        bubbleSize.value = IntSize((it.width / density).toInt() + 1, (it.height / density).toInt() + 1)
                    },
                ) {
                    SpeechBubble(
                        current,
                        onExpand = deps.chat::expand,
                        onDismiss = deps.chat::dismissBubble,
                        speaking = chat.speaking,
                        paused = chat.paused,
                        onTogglePause = deps.chat::togglePause,
                        pauseHotkey = chat.pauseHotkey,
                    )
                }
            }
        }
    }

    // The panel is placed when it opens and stays put while the user types.
    val panel = remember {
        deps.chat.state.map { it.panelOpen }.distinctUntilChanged().map { open ->
            val pet = deps.runtime.snapshot.value
            val anchor = petBounds(pet, deps.assets.pet(pet.species).meta)
            visible(
                if (open) panelBounds(anchor, PANEL_WIDTH, PANEL_HEIGHT, deps.screen.visibleArea()) else null,
            )
        }
    }
    FocusWindow("pet-chat", panel, onShown = deps.activator::activate, onHidden = deps.activator::deactivate) {
        val state by deps.chat.state.collectAsState()
        PetTheme {
            Box(
                Modifier.onPreviewKeyEvent {
                    val escape = it.key == Key.Escape && it.type == KeyEventType.KeyDown
                    if (escape) deps.chat.closePanel()
                    escape
                },
            ) {
                ChatPanel(
                    state,
                    ChatActions(
                        onToggleVoice = deps.chat::toggleVoice,
                        onToggleSessions = deps.chat::toggleSessions,
                        onNewSession = deps.chat::newSession,
                        onOpenSession = deps.chat::openSession,
                        onDeleteSession = deps.chat::deleteSession,
                        onInput = deps.chat::onInput,
                        onSubmit = deps.chat::submit,
                        onMicrophone = deps.chat::toggleMicrophone,
                        onConfirm = deps.chat::confirm,
                        onReject = deps.chat::reject,
                        onClose = deps.chat::closePanel,
                        onTogglePause = deps.chat::togglePause,
                    ),
                )
            }
        }
    }
}

@Composable
private fun MenuWindow(deps: Dependencies, quit: () -> Unit) {
    val talk = remember {
        MenuEntry("Conversar") {
            deps.app.closeMenu()
            deps.chat.openPanel()
        }
    }
    val others = remember {
        listOf(
            MenuEntry("Dar comida", deps.app::feed),
            MenuEntry("Jogar bolinha", deps.app::throwToy),
            MenuEntry("Brincar de pega-pega", deps.app::play),
            MenuEntry("Ir para a casinha", deps.app::goHome),
        )
    }
    val mute = remember { MenuEntry("Modo quieto (sem sons)", deps.app::startQuiet) }
    val unmute = remember { MenuEntry("Ligar os sons", deps.app::endQuiet) }
    val last = remember {
        listOf(MenuEntry("Configurações") { deps.app.showSettings(true) }, MenuEntry("Sair", quit))
    }
    fun entries(settings: Settings): List<MenuEntry> {
        val sound = if (deps.runtime.snapshot.value.quiet) unmute else mute
        val common = others + sound + last
        return if (settings.assistantEnabled) listOf(talk) + common else common
    }
    val bounds = remember {
        combine(deps.app.state.map { it.menuAt }, deps.settings.settings) { at, settings ->
            val height = entries(settings).size * MENU_ITEM_HEIGHT + MENU_PADDING * 2
            visible(at?.let { menuBounds(it, MENU_WIDTH, height, deps.screen.visibleArea()) })
        }
    }
    FocusWindow(
        "pet-menu",
        bounds,
        onShown = deps.activator::activate,
        onHidden = {},
        onFocusLost = deps.app::closeMenu,
    ) {
        PetTheme {
            Box(
                Modifier.onPreviewKeyEvent {
                    if (it.key == Key.Escape) deps.app.closeMenu()
                    false
                },
            ) {
                val settings by deps.settings.settings.collectAsState()
                // Read again on each opening, so the sound entry matches the current mode.
                val app by deps.app.state.collectAsState()
                ContextMenu(remember(settings, app.menuAt) { entries(settings) })
            }
        }
    }
}

@Composable
private fun ApplicationScope.MenuBar(deps: Dependencies, quit: () -> Unit) {
    val app by deps.app.state.collectAsState()
    val settings by deps.settings.settings.collectAsState()
    val icon = remember(settings.species) {
        BitmapPainter(deps.assets.trayIcon(settings.species), filterQuality = FilterQuality.None)
    }
    val quietFlow = remember { deps.runtime.snapshot.map { it.quiet }.distinctUntilChanged() }
    val quiet by quietFlow.collectAsState(deps.runtime.snapshot.value.quiet)
    Tray(icon = icon, tooltip = settings.petName) {
        // While paused nothing else works, so coming back is all that is offered.
        if (app.paused) {
            CheckboxItem("Pausar/ocultar", checked = true, onCheckedChange = deps.app::setPaused)
        } else {
            if (settings.assistantEnabled) Item("Conversar", onClick = deps.chat::openPanel)
            Item("Dar comida", onClick = deps.app::feed)
            Item("Jogar bolinha", onClick = deps.app::throwToy)
            Item("Brincar de pega-pega", onClick = deps.app::play)
            Item("Chamar pet", onClick = deps.app::call)
            Item("Mandar para a casinha", onClick = deps.app::goHome)
            Separator()
            CheckboxItem("Modo quieto (sem sons)", checked = quiet) { on ->
                if (on) deps.app.startQuiet() else deps.app.endQuiet()
            }
            CheckboxItem("Pausar/ocultar", checked = false, onCheckedChange = deps.app::setPaused)
            Separator()
            Item("Configurações…") { deps.app.showSettings(true) }
            Item("Tela de debug") { deps.app.showDebug(true) }
        }
        Item("Sair", onClick = quit)
    }
}

@Composable
private fun RegularWindows(deps: Dependencies) {
    val app by deps.app.state.collectAsState()
    if (app.settingsOpen) {
        Window(
            onCloseRequest = { deps.app.showSettings(false) },
            title = "Configurações",
            state = rememberWindowState(width = 520.dp, height = 720.dp, position = WindowPosition(Alignment.Center)),
        ) {
            LaunchedEffect(Unit) {
                deps.activator.activate()
                deps.settingsScreen.loadVoices()
            }
            val voices by deps.settingsScreen.voices.collectAsState()
            val settings by deps.settingsScreen.state.collectAsState()
            val permission by deps.settingsScreen.typingPermission.collectAsState()
            val weather by deps.settingsScreen.weatherCheck.collectAsState()
            val recording by deps.settingsScreen.recording.collectAsState()
            val hotkeyProblem by deps.settingsScreen.hotkeyProblem.collectAsState()
            val openAtLogin by deps.settingsScreen.openAtLogin.collectAsState()
            // Closing the window in the middle of a recording gives the shortcuts back.
            DisposableEffect(Unit) { onDispose(deps.settingsScreen::cancelRecording) }
            PetTheme {
                androidx.compose.material3.Surface {
                    SettingsScreen(
                        settings,
                        permission,
                        voices,
                        deps.settingsScreen::previewVoice,
                        weather,
                        deps.settingsScreen::checkWeather,
                        HotkeyRecorder(
                            recording,
                            hotkeyProblem,
                            deps.settingsScreen::record,
                            deps.settingsScreen::capture,
                            deps.settingsScreen::cancelRecording,
                        ),
                        openAtLogin,
                        deps.settingsScreen::setOpenAtLogin,
                        deps.settingsScreen::change,
                    )
                }
            }
        }
    }
    if (app.debugOpen) {
        Window(
            onCloseRequest = { deps.app.showDebug(false) },
            title = "Tela de debug",
            state = rememberWindowState(width = 760.dp, height = 760.dp),
        ) {
            LaunchedEffect(Unit) { deps.activator.activate() }
            PetTheme { androidx.compose.material3.Surface { DebugScreen(deps.assets) } }
        }
    }
}
