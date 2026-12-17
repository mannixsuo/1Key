package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.vault.VaultSession
import com.mmsuo.intranetpass.whitelist.HostMatcher

/**
 * Maps extension requests onto the unlocked vault session.
 * Credential payloads are returned only when the vault is unlocked and the
 * normalized host is an exact whitelist match.
 */
class BridgeRpcHandler(
    private val session: VaultSession,
) {
    fun handle(request: BridgeRequest): BridgeResponse {
        val requestId = request.requestId.ifBlank { "missing-request-id" }
        if (request.requestId.isBlank()) {
            return error(requestId, BridgeProtocol.CODE_INVALID_REQUEST, "requestId is required")
        }
        return try {
            when (request.type) {
                BridgeProtocol.TYPE_PING, BridgeProtocol.TYPE_GET_STATUS -> status(request)
                BridgeProtocol.TYPE_CHECK_WHITELIST -> checkWhitelist(request)
                BridgeProtocol.TYPE_LOOKUP_CREDENTIALS -> lookupCredentials(request)
                else -> error(requestId, BridgeProtocol.CODE_INVALID_REQUEST, "Unknown request type: ${request.type}")
            }
        } catch (failure: Exception) {
            error(requestId, BridgeProtocol.CODE_INTERNAL, failure.message ?: "Bridge handler failed")
        }
    }

    fun handleJson(text: String): BridgeResponse {
        val request = runCatching { BridgeJson.decodeRequest(text) }.getOrElse {
            return error("unparsed", BridgeProtocol.CODE_INVALID_REQUEST, "Request JSON is invalid")
        }
        return handle(request)
    }

    private fun status(request: BridgeRequest): BridgeResponse {
        val unlocked = session.isUnlocked
        val type = if (request.type == BridgeProtocol.TYPE_PING) {
            BridgeProtocol.TYPE_PONG
        } else {
            BridgeProtocol.TYPE_STATUS
        }
        return BridgeResponse(
            type = type,
            requestId = request.requestId,
            unlocked = unlocked,
            appRunning = true,
            whitelistCount = if (unlocked) session.whitelistHosts().size else 0,
        )
    }

    private fun checkWhitelist(request: BridgeRequest): BridgeResponse {
        val rawHost = request.host
        if (rawHost.isNullOrBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_HOST, "host is required")
        }
        val normalized = HostMatcher.normalize(rawHost)
        if (!session.isUnlocked) {
            return BridgeResponse(
                type = BridgeProtocol.TYPE_WHITELIST_CHECK,
                requestId = request.requestId,
                unlocked = false,
                appRunning = true,
                allowed = false,
                host = rawHost,
                normalizedHost = normalized,
            )
        }
        val allowed = normalized != null && session.isHostWhitelisted(normalized)
        return BridgeResponse(
            type = BridgeProtocol.TYPE_WHITELIST_CHECK,
            requestId = request.requestId,
            unlocked = true,
            appRunning = true,
            allowed = allowed,
            host = rawHost,
            normalizedHost = normalized,
        )
    }

    private fun lookupCredentials(request: BridgeRequest): BridgeResponse {
        val rawHost = request.host
        if (rawHost.isNullOrBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_HOST, "host is required")
        }
        if (!session.isUnlocked) {
            return error(
                requestId = request.requestId,
                code = BridgeProtocol.CODE_LOCKED,
                message = "Vault is locked",
                unlocked = false,
            )
        }
        val lookup = session.lookupCredentialsForHost(rawHost).getOrElse { failure ->
            return error(
                requestId = request.requestId,
                code = BridgeProtocol.CODE_LOCKED,
                message = failure.message ?: "Vault is locked",
                unlocked = false,
            )
        }
        val credentials = if (lookup.allowed) {
            lookup.credentials.map {
                BridgeCredential(
                    id = it.id,
                    title = it.title,
                    host = it.host,
                    username = it.username,
                    password = it.password,
                )
            }
        } else {
            emptyList()
        }
        return BridgeResponse(
            type = BridgeProtocol.TYPE_CREDENTIALS,
            requestId = request.requestId,
            unlocked = true,
            appRunning = true,
            allowed = lookup.allowed,
            host = rawHost,
            normalizedHost = lookup.host.takeIf { lookup.allowed || HostMatcher.normalize(rawHost) != null },
            credentials = credentials,
        )
    }

    private fun error(
        requestId: String,
        code: String,
        message: String,
        unlocked: Boolean? = session.isUnlocked,
    ): BridgeResponse = BridgeResponse(
        type = BridgeProtocol.TYPE_ERROR,
        requestId = requestId,
        ok = false,
        unlocked = unlocked,
        appRunning = true,
        code = code,
        message = message,
    )
}
