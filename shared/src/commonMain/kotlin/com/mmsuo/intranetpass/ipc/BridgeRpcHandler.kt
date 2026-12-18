package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.vault.Credential
import com.mmsuo.intranetpass.vault.VaultSession
import com.mmsuo.intranetpass.whitelist.HostMatcher
import kotlin.random.Random

/**
 * 扩展 RPC → 已解锁保险库会话 / Maps extension requests onto the unlocked vault session.
 *
 * - 读凭据：仅在解锁且页面 host 规范化后与存储站点**精确匹配**时返回密码；
 * - 增删改：必须解锁；锁定时返回 [BridgeProtocol.CODE_LOCKED]，响应中不含密钥。
 *
 * Credential payloads only when unlocked + exact normalized host match. Mutations require unlock.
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
                BridgeProtocol.TYPE_LOOKUP_CREDENTIALS -> lookupCredentials(request)
                BridgeProtocol.TYPE_ADD_CREDENTIAL -> addCredential(request)
                BridgeProtocol.TYPE_UPDATE_CREDENTIAL -> updateCredential(request)
                BridgeProtocol.TYPE_DELETE_CREDENTIAL -> deleteCredential(request)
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
        )
    }

    private fun lookupCredentials(request: BridgeRequest): BridgeResponse {
        val rawHost = request.host
        if (rawHost.isNullOrBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_HOST, "host is required")
        }
        lockedOrNull(request.requestId)?.let { return it }
        val lookup = session.lookupCredentialsForHost(rawHost).getOrElse { failure ->
            return error(
                requestId = request.requestId,
                code = BridgeProtocol.CODE_LOCKED,
                message = failure.message ?: "Vault is locked",
                unlocked = false,
            )
        }
        // allowed=false：host 无法规范化（非法站点），与「合法但无匹配凭据」区分开。
        // allowed=false means invalid host; empty credentials with allowed=true means no match.
        val credentials = if (lookup.allowed) {
            lookup.credentials.map { it.toBridge() }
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

    private fun addCredential(request: BridgeRequest): BridgeResponse {
        lockedOrNull(request.requestId)?.let { return it }
        val normalizedHost = requireNormalizedHost(request) ?: return invalidHost(request.requestId)
        val username = request.username?.trim().orEmpty()
        val password = request.password.orEmpty()
        if (username.isBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_REQUEST, "username is required")
        }
        if (password.isEmpty()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_REQUEST, "password is required")
        }
        val title = request.title?.trim().orEmpty().ifBlank { normalizedHost }
        val credential = Credential(
            id = "cred-${Random.nextLong().toString(16)}",
            title = title,
            host = normalizedHost,
            username = username,
            password = password,
        )
        session.upsertCredential(credential).getOrElse { failure ->
            return error(
                request.requestId,
                BridgeProtocol.CODE_INTERNAL,
                failure.message ?: "Failed to save credential",
            )
        }
        return savedResponse(request.requestId, credential)
    }

    private fun updateCredential(request: BridgeRequest): BridgeResponse {
        lockedOrNull(request.requestId)?.let { return it }
        val id = request.id?.trim().orEmpty()
        if (id.isBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_REQUEST, "id is required")
        }
        val existing = session.listCredentials().firstOrNull { it.id == id }
            ?: return error(request.requestId, BridgeProtocol.CODE_NOT_FOUND, "Credential not found")
        val normalizedHost = requireNormalizedHost(request) ?: return invalidHost(request.requestId)
        val username = request.username?.trim().orEmpty()
        val password = request.password.orEmpty()
        if (username.isBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_REQUEST, "username is required")
        }
        if (password.isEmpty()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_REQUEST, "password is required")
        }
        val title = request.title?.trim().orEmpty().ifBlank { existing.title.ifBlank { normalizedHost } }
        val credential = existing.copy(
            title = title,
            host = normalizedHost,
            username = username,
            password = password,
        )
        session.upsertCredential(credential).getOrElse { failure ->
            return error(
                request.requestId,
                BridgeProtocol.CODE_INTERNAL,
                failure.message ?: "Failed to update credential",
            )
        }
        return savedResponse(request.requestId, credential)
    }

    private fun deleteCredential(request: BridgeRequest): BridgeResponse {
        lockedOrNull(request.requestId)?.let { return it }
        val id = request.id?.trim().orEmpty()
        if (id.isBlank()) {
            return error(request.requestId, BridgeProtocol.CODE_INVALID_REQUEST, "id is required")
        }
        val existed = session.listCredentials().any { it.id == id }
        if (!existed) {
            return error(request.requestId, BridgeProtocol.CODE_NOT_FOUND, "Credential not found")
        }
        session.deleteCredential(id).getOrElse { failure ->
            return error(
                request.requestId,
                BridgeProtocol.CODE_INTERNAL,
                failure.message ?: "Failed to delete credential",
            )
        }
        return BridgeResponse(
            type = BridgeProtocol.TYPE_CREDENTIAL_DELETED,
            requestId = request.requestId,
            unlocked = true,
            appRunning = true,
        )
    }

    private fun requireNormalizedHost(request: BridgeRequest): String? {
        val rawHost = request.host
        if (rawHost.isNullOrBlank()) return null
        return HostMatcher.normalize(rawHost)
    }

    private fun invalidHost(requestId: String): BridgeResponse =
        error(requestId, BridgeProtocol.CODE_INVALID_HOST, "host is required and must be a valid site")

    private fun lockedOrNull(requestId: String): BridgeResponse? {
        if (session.isUnlocked) return null
        return error(
            requestId = requestId,
            code = BridgeProtocol.CODE_LOCKED,
            message = "Vault is locked",
            unlocked = false,
        )
    }

    private fun savedResponse(requestId: String, credential: Credential): BridgeResponse {
        val bridge = credential.toBridge()
        return BridgeResponse(
            type = BridgeProtocol.TYPE_CREDENTIAL_SAVED,
            requestId = requestId,
            unlocked = true,
            appRunning = true,
            host = credential.host,
            normalizedHost = credential.host,
            credential = bridge,
            credentials = listOf(bridge),
        )
    }

    private fun Credential.toBridge(): BridgeCredential = BridgeCredential(
        id = id,
        title = title,
        host = host,
        username = username,
        password = password,
    )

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
