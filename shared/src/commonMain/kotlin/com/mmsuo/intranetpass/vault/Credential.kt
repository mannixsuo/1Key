package com.mmsuo.intranetpass.vault

/**
 * Username/password login saved for one host.
 * Persistence and encryption are out of scope for this skeleton.
 */
data class Credential(
    val id: String,
    val title: String,
    val host: String,
    val username: String,
    val password: String,
)
