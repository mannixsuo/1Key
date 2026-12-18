package com.mmsuo.intranetpass.ipc

import kotlinx.serialization.Serializable

/**
 * Native Messaging 与回环桥共用的 JSON 契约 / Shared JSON contract for both transports.
 * 传输层只包同一套 request/response；扩展与桌面靠 [HOST_NAME] 与 type/code 常量对齐。
 */
object BridgeProtocol {
    const val VERSION = 1
    const val HOST_NAME = "com.mmsuo.intranetpass"
    const val LOOPBACK_HOST = "127.0.0.1"
    const val RPC_PATH = "/v1/rpc"
    const val PAIRING_FILE_NAME = "bridge.json"
    const val TOKEN_HEADER = "X-IntranetPass-Token"
    const val MAX_MESSAGE_BYTES = 1_048_576

    const val TYPE_PING = "ping"
    const val TYPE_GET_STATUS = "getStatus"
    const val TYPE_LOOKUP_CREDENTIALS = "lookupCredentials"
    const val TYPE_ADD_CREDENTIAL = "addCredential"
    const val TYPE_UPDATE_CREDENTIAL = "updateCredential"
    const val TYPE_DELETE_CREDENTIAL = "deleteCredential"

    const val TYPE_PONG = "pong"
    const val TYPE_STATUS = "status"
    const val TYPE_CREDENTIALS = "credentials"
    const val TYPE_CREDENTIAL_SAVED = "credentialSaved"
    const val TYPE_CREDENTIAL_DELETED = "credentialDeleted"
    const val TYPE_ERROR = "error"

    const val CODE_INVALID_REQUEST = "INVALID_REQUEST"
    const val CODE_INVALID_HOST = "INVALID_HOST"
    const val CODE_LOCKED = "LOCKED"
    const val CODE_NOT_FOUND = "NOT_FOUND"
    const val CODE_APP_UNAVAILABLE = "APP_UNAVAILABLE"
    const val CODE_UNAUTHORIZED = "UNAUTHORIZED"
    const val CODE_INTERNAL = "INTERNAL"
}

@Serializable
data class BridgeRequest(
    val type: String,
    val requestId: String,
    val host: String? = null,
    val id: String? = null,
    val title: String? = null,
    val username: String? = null,
    val password: String? = null,
)

@Serializable
data class BridgeCredential(
    val id: String,
    val title: String,
    val host: String,
    val username: String,
    val password: String,
)

@Serializable
data class BridgeResponse(
    val type: String,
    val requestId: String,
    val protocolVersion: Int = BridgeProtocol.VERSION,
    val ok: Boolean = true,
    val unlocked: Boolean? = null,
    val appRunning: Boolean? = null,
    val allowed: Boolean? = null,
    val host: String? = null,
    val normalizedHost: String? = null,
    val credentials: List<BridgeCredential>? = null,
    val credential: BridgeCredential? = null,
    val code: String? = null,
    val message: String? = null,
    /**
     * Warm-path hint for browser extensions: after one Native Messaging handshake,
     * call loopback HTTP directly and avoid relaunching the JVM host each fill.
     * Only present on successful ping/status when the UI loopback is up.
     */
    val loopbackHost: String? = null,
    val loopbackPort: Int? = null,
    val loopbackToken: String? = null,
    val loopbackRpcPath: String? = null,
)
