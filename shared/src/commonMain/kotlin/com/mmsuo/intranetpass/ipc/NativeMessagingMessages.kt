package com.mmsuo.intranetpass.ipc

/**
 * Compatibility aliases for the original skeleton message names.
 * The live contract is [BridgeRequest] / [BridgeResponse].
 */
sealed interface NativeMessagingRequest {
    data class Ping(val requestId: String) : NativeMessagingRequest

    data class LookupCredentials(
        val requestId: String,
        val host: String,
    ) : NativeMessagingRequest
}

sealed interface NativeMessagingResponse {
    data class Pong(
        val requestId: String,
        val unlocked: Boolean,
    ) : NativeMessagingResponse

    data class CredentialMatch(
        val requestId: String,
        val host: String,
        val allowed: Boolean,
        val usernames: List<String>,
    ) : NativeMessagingResponse

    data class Error(
        val requestId: String,
        val code: String,
        val message: String,
    ) : NativeMessagingResponse
}
