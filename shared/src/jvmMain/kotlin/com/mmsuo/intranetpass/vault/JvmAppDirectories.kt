package com.mmsuo.intranetpass.vault

import java.nio.file.Path
import kotlin.io.path.Path

object JvmAppDirectories {
    const val DATA_DIR_ENV = "INTRANETPASS_DATA_DIR"
    const val APP_FOLDER_WINDOWS = "IntranetPasswordAutofill"
    const val APP_FOLDER_UNIX = "intranet-password-autofill"
    const val VAULT_FILE_NAME = "vault.ipvault"

    fun defaultDataDir(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home").orEmpty(),
    ): Path {
        env(DATA_DIR_ENV)?.takeIf { it.isNotBlank() }?.let { return Path(it) }

        val os = osName.lowercase()
        return when {
            os.contains("win") -> {
                val appData = env("APPDATA")?.takeIf { it.isNotBlank() } ?: userHome
                Path(appData, APP_FOLDER_WINDOWS)
            }
            os.contains("mac") -> Path(userHome, "Library", "Application Support", APP_FOLDER_WINDOWS)
            else -> {
                val xdg = env("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                if (xdg != null) Path(xdg, APP_FOLDER_UNIX) else Path(userHome, ".local", "share", APP_FOLDER_UNIX)
            }
        }
    }

    fun defaultVaultFile(): Path = defaultDataDir().resolve(VAULT_FILE_NAME)
}
