package com.mmsuo.intranetpass.vault

/**
 * Result of a host-matched credential lookup.
 * [allowed] is true when [host] normalized successfully; [credentials] may still be empty.
 */
data class HostCredentialLookup(
    val host: String,
    val allowed: Boolean,
    val credentials: List<Credential>,
)
