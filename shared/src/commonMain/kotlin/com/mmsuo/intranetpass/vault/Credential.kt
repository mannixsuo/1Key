package com.mmsuo.intranetpass.vault

/**
 * Username/password login saved for one host.
 */
data class Credential(
    val id: String,
    val title: String,
    val host: String,
    val username: String,
    val password: String,
)
