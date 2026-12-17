package com.mmsuo.intranetpass.vault

data class VaultSnapshot(
    val credentials: List<Credential> = emptyList(),
    val whitelist: List<String> = emptyList(),
)
