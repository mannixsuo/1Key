package com.mmsuo.intranetpass.desktop

import com.mmsuo.intranetpass.vault.JvmAppDirectories
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/**
 * Lightweight UI flags stored under the app data directory.
 * Used for one-time first-run checklist dismiss and first hide-to-tray notice.
 */
object UiPrefs {
    private const val FILE_NAME = "ui-prefs.properties"
    private const val KEY_CHECKLIST_DISMISSED = "firstRunChecklistDismissed"
    private const val KEY_TRAY_HIDE_SHOWN = "firstTrayHideToastShown"

    fun isFirstRunChecklistDismissed(
        dataDir: Path = JvmAppDirectories.defaultDataDir(),
    ): Boolean = read(dataDir).getProperty(KEY_CHECKLIST_DISMISSED) == "true"

    fun dismissFirstRunChecklist(
        dataDir: Path = JvmAppDirectories.defaultDataDir(),
    ) {
        update(dataDir) { it.setProperty(KEY_CHECKLIST_DISMISSED, "true") }
    }

    /**
     * Returns true the first time hide-to-tray happens; subsequent calls return false.
     */
    fun consumeFirstTrayHideToast(
        dataDir: Path = JvmAppDirectories.defaultDataDir(),
    ): Boolean {
        val props = read(dataDir)
        if (props.getProperty(KEY_TRAY_HIDE_SHOWN) == "true") return false
        update(dataDir) { it.setProperty(KEY_TRAY_HIDE_SHOWN, "true") }
        return true
    }

    private fun prefsFile(dataDir: Path): Path = dataDir.resolve(FILE_NAME)

    private fun read(dataDir: Path): Properties {
        val props = Properties()
        val file = prefsFile(dataDir)
        if (Files.isRegularFile(file)) {
            Files.newInputStream(file).use { props.load(it) }
        }
        return props
    }

    private fun update(dataDir: Path, mutate: (Properties) -> Unit) {
        Files.createDirectories(dataDir)
        val props = read(dataDir)
        mutate(props)
        Files.newOutputStream(prefsFile(dataDir)).use { props.store(it, "intranetpass ui prefs") }
    }
}
