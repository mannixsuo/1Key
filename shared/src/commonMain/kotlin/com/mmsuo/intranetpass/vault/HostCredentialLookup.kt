package com.mmsuo.intranetpass.vault

/**
 * Result of a whitelist-gated credential lookup for one host.
 * [credentials] is empty when [allowed] is false.
 */
data class HostCredentialLookup(
    val host: String,
    val allowed: Boolean,
    val credentials: List<Credential>,
)
