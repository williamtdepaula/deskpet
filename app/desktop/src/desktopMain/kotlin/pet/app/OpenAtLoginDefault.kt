package pet.app

import pet.domain.LoginItem
import pet.domain.SettingsRepository

/**
 * Makes opening at login the default, a single time, so turning it off is respected. Does nothing without an
 * installed app, and tries again on the next start if the system refuses.
 */
suspend fun applyOpenAtLoginDefault(settings: SettingsRepository, loginItem: LoginItem) {
    if (settings.settings.value.openAtLoginApplied || !loginItem.available) return
    // An entry that already exists may point at another copy of the app, so it is left as it is.
    if (!loginItem.isEnabled() && !loginItem.setEnabled(true)) return
    settings.update { it.copy(openAtLoginApplied = true) }
}
