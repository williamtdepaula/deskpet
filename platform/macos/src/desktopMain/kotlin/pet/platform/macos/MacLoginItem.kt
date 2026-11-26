package pet.platform.macos

import pet.domain.LoginItem
import java.io.File
import java.io.IOException

private const val BUNDLE_ID = "com.twinaxisdigital.deskPet"
private const val LABEL = "$BUNDLE_ID.login"

/**
 * A LaunchAgent that launchd reads at the next login; turning it off deletes the file.
 * [executable] is the binary inside the running `.app`, or null outside a bundle.
 */
class MacLoginItem(home: File, executable: String?) : LoginItem {
    private val agent = File(home, "Library/LaunchAgents/$LABEL.plist")
    private val app: File? = executable?.let(::File)
        ?.parentFile?.parentFile?.parentFile
        ?.takeIf { it.name.endsWith(".app") }

    override val available: Boolean = app != null

    override fun isEnabled(): Boolean = agent.isFile

    override fun setEnabled(enabled: Boolean): Boolean = try {
        if (!enabled) {
            !agent.exists() || agent.delete()
        } else if (app == null) {
            false
        } else {
            agent.parentFile.mkdirs()
            agent.writeText(plist(app.absolutePath))
            true
        }
    } catch (error: IOException) {
        error.printStackTrace()
        false
    }

    private fun plist(path: String) = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>$LABEL</string>
    <key>ProgramArguments</key>
    <array>
        <string>/usr/bin/open</string>
        <string>${escape(path)}</string>
    </array>
    <key>RunAtLoad</key>
    <true/>
    <key>AssociatedBundleIdentifiers</key>
    <string>$BUNDLE_ID</string>
</dict>
</plist>
"""

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
