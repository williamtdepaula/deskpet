package pet.app

import pet.domain.AiProvider
import pet.domain.ExecutableLocator
import pet.domain.SettingsRepository

/**
 * Turns Claude on when it is installed and nothing was picked yet. Without it nothing is decided, so installing
 * it later still counts on the next start.
 */
suspend fun applyAiDefault(settings: SettingsRepository, locator: ExecutableLocator) {
    if (settings.settings.value.aiProviderDecided) return
    if (locator.find("claude") == null) return
    settings.update {
        // The user may have picked while the computer was being searched.
        if (it.aiProviderDecided) it else it.copy(aiProvider = AiProvider.CLAUDE_CODE, aiProviderDecided = true)
    }
}
