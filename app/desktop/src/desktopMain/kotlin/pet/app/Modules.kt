package pet.app

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.swing.Swing
import org.koin.core.module.Module
import org.koin.dsl.module
import pet.assistant.BrainChain
import pet.assistant.DefaultConversationUseCase
import pet.assistant.NoOpWakeWordDetector
import pet.assistant.QuickCommandBrain
import pet.brain.ClaudeCodeBrain
import pet.core.DefaultMoodEngine
import pet.core.DefaultNeedsSimulator
import pet.core.DefaultPetRuntime
import pet.core.PlaneLocomotion
import pet.core.UtilityBehaviorSelector
import pet.data.SqlChatRepository
import pet.data.SqlMemoryRepository
import pet.data.SqlPetStateRepository
import pet.data.SqlRequestLogRepository
import pet.data.SqlSettingsRepository
import pet.data.openDatabase
import pet.domain.ActionExecutor
import pet.domain.ChatRepository
import pet.domain.AppActivator
import pet.domain.BehaviorSelector
import pet.domain.BrainRouter
import pet.domain.Clock
import pet.domain.ConversationUseCase
import pet.domain.ExecutableLocator
import pet.domain.GlobalHotkeys
import pet.domain.InputSensor
import pet.domain.Locomotion
import pet.domain.LoginItem
import pet.domain.MemoryRepository
import pet.domain.MoodEngine
import pet.domain.NeedsSimulator
import pet.domain.Notifier
import pet.domain.OverlayWindowStyler
import pet.domain.PetRuntime
import pet.domain.PetStateRepository
import pet.domain.PetSounds
import pet.domain.ProcessRunner
import pet.domain.RandomSource
import pet.domain.RequestLogRepository
import pet.domain.ScreenSensor
import pet.domain.SettingsRepository
import pet.domain.SpeechToText
import pet.domain.TextToSpeech
import pet.domain.WakeWordDetector
import pet.domain.WeatherService
import pet.domain.WindowSensor
import pet.feature.chat.ChatViewModel
import pet.feature.pet.ClasspathSpriteAssets
import pet.feature.pet.PetViewModel
import pet.feature.pet.SpriteAssets
import pet.platform.macos.AfplaySounds
import pet.platform.macos.JvmProcessRunner
import pet.platform.macos.MacActionExecutor
import pet.platform.macos.MacAppActivator
import pet.platform.macos.MacExecutableLocator
import pet.platform.macos.MacHotkeys
import pet.platform.macos.MacInputSensor
import pet.platform.macos.MacLoginItem
import pet.platform.macos.MacNotifier
import pet.platform.macos.MacOverlayWindowStyler
import pet.platform.macos.MacScreenSensor
import pet.platform.macos.MacSpeechToText
import pet.platform.macos.MacWindowSensor
import pet.platform.macos.SayTextToSpeech
import pet.platform.windows.WindowsActionExecutor
import pet.platform.windows.WindowsAppActivator
import pet.platform.windows.WindowsExecutableLocator
import pet.platform.windows.WindowsHotkeys
import pet.platform.windows.WindowsInputSensor
import pet.platform.windows.WindowsLoginItem
import pet.platform.windows.WindowsNotifier
import pet.platform.windows.WindowsOverlayWindowStyler
import pet.platform.windows.WindowsScreenSensor
import pet.platform.windows.WindowsSounds
import pet.platform.windows.WindowsSpeechToText
import pet.platform.windows.WindowsTextToSpeech
import pet.platform.windows.WindowsWindowSensor
import pet.weather.OpenMeteoWeather
import pet.weather.httpFetch

/** The only place that knows which implementation stands behind each interface. */
fun appModules(directories: AppDirectories): List<Module> = listOf(
    coreModule(directories),
    dataModule(directories),
    if (isWindows) windowsModule(directories) else macModule(directories),
    assistantModule(directories),
    uiModule(),
)

private fun coreModule(directories: AppDirectories) = module {
    single { directories }
    single<Clock> { SystemClock() }
    single<RandomSource> { KotlinRandom() }
    single {
        CoroutineScope(
            SupervisorJob() + Dispatchers.Swing +
                CoroutineExceptionHandler { _, error -> error.printStackTrace() },
        )
    }
    single<NeedsSimulator> { DefaultNeedsSimulator() }
    single<MoodEngine> { DefaultMoodEngine(get(), get()) }
    single<BehaviorSelector> { UtilityBehaviorSelector(get()) }
    single<Locomotion> { PlaneLocomotion() }
    single<PetRuntime> {
        DefaultPetRuntime(
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
        )
    }
}

private fun dataModule(directories: AppDirectories) = module {
    // SQLite writes are serialized on a single thread.
    val database = Dispatchers.IO.limitedParallelism(1)
    single { openDatabase(directories.database.absolutePath) }
    single<PetStateRepository> { SqlPetStateRepository(get(), database) }
    single<MemoryRepository> { SqlMemoryRepository(get(), get(), database) }
    single<ChatRepository> { SqlChatRepository(get(), get(), database) }
    single<RequestLogRepository> { SqlRequestLogRepository(get(), database) }
    single<SettingsRepository> { SqlSettingsRepository(get(), database) }
}

private fun macModule(directories: AppDirectories) = module {
    single<ProcessRunner> { JvmProcessRunner() }
    single<ExecutableLocator> { MacExecutableLocator(get(), directories.home.absolutePath) }
    single<ScreenSensor> { MacScreenSensor() }
    single<InputSensor> { MacInputSensor() }
    single<WindowSensor> { MacWindowSensor() }
    single<Notifier> { MacNotifier(get()) }
    single<ActionExecutor> { MacActionExecutor(get(), directories.home) }
    single<SpeechToText> { MacSpeechToText(directories::speechHelper) }
    single<TextToSpeech> { SayTextToSpeech(get(), directories::recording) }
    single<PetSounds> { AfplaySounds(get(), directories::recording) }
    single<GlobalHotkeys> { MacHotkeys() }
    single<OverlayWindowStyler> { MacOverlayWindowStyler() }
    single<AppActivator> { MacAppActivator() }
    // jpackage sets this property only when running from the .app bundle.
    single<LoginItem> { MacLoginItem(directories.home, System.getProperty("jpackage.app-path")) }
}

private fun windowsModule(directories: AppDirectories) = module {
    single<ProcessRunner> { JvmProcessRunner() }
    single<ExecutableLocator> { WindowsExecutableLocator(get(), directories.home.absolutePath) }
    single<ScreenSensor> { WindowsScreenSensor() }
    single<InputSensor> { WindowsInputSensor() }
    single<WindowSensor> { WindowsWindowSensor() }
    single<Notifier> { WindowsNotifier(get()) }
    single<ActionExecutor> { WindowsActionExecutor(directories.home) }
    single<SpeechToText> { WindowsSpeechToText() }
    single<TextToSpeech> { WindowsTextToSpeech(get(), directories::recording) }
    single<PetSounds> { WindowsSounds(directories::recording) }
    single<GlobalHotkeys> { WindowsHotkeys() }
    single<OverlayWindowStyler> { WindowsOverlayWindowStyler() }
    single<AppActivator> { WindowsAppActivator() }
    // jpackage sets this property only when running from the installed app.
    single<LoginItem> { WindowsLoginItem(System.getProperty("jpackage.app-path")) }
}

private fun assistantModule(directories: AppDirectories) = module {
    single<BrainRouter> {
        BrainChain(
            listOf(
                QuickCommandBrain(get(), get(), get(), get()),
                ClaudeCodeBrain(get(), get(), get(), directories.claudeWorkspace.absolutePath, get(), get()),
            ),
        )
    }
    single<ConversationUseCase> { DefaultConversationUseCase(get(), get(), get(), get(), get(), get(), get()) }
    single<WeatherService> { OpenMeteoWeather(get(), get(), ::httpFetch) }
    single<WakeWordDetector> { NoOpWakeWordDetector() }
}

private fun uiModule() = module {
    single<SpriteAssets> { ClasspathSpriteAssets() }
    single { PetViewModel(get()) }
    single { ChatViewModel(get(), get(), get(), get(), get(), get(), get()) }
    single { SettingsViewModel(get(), get(), get(), get(), get(), get()) }
    single { AppViewModel(get(), get()) }
}
