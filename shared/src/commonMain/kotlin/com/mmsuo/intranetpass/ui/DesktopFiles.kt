package com.mmsuo.intranetpass.ui

expect object DesktopFiles {
    fun pickOpen(title: String, extensions: List<String>): String?

    fun pickSave(title: String, suggestedName: String, extensions: List<String>): String?
}

expect fun defaultVaultStore(): com.mmsuo.intranetpass.vault.VaultStore
