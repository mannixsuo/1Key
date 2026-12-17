package com.mmsuo.intranetpass.ui

import com.mmsuo.intranetpass.vault.VaultStore
import com.mmsuo.intranetpass.vault.defaultJvmVaultStore
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter

actual object DesktopFiles {
    actual fun pickOpen(title: String, extensions: List<String>): String? {
        return showDialog(title, FileDialog.LOAD, suggestedName = null, extensions)
    }

    actual fun pickSave(title: String, suggestedName: String, extensions: List<String>): String? {
        return showDialog(title, FileDialog.SAVE, suggestedName, extensions)
    }

    private fun showDialog(
        title: String,
        mode: Int,
        suggestedName: String?,
        extensions: List<String>,
    ): String? {
        val dialog = FileDialog(null as Frame?, title, mode)
        if (suggestedName != null) {
            dialog.file = suggestedName
        }
        if (extensions.isNotEmpty()) {
            dialog.filenameFilter = FilenameFilter { _, name ->
                extensions.any { ext -> name.endsWith(".$ext", ignoreCase = true) }
            }
        }
        dialog.isVisible = true
        val directory = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(directory, file).absolutePath
    }
}

actual fun defaultVaultStore(): VaultStore = defaultJvmVaultStore()
