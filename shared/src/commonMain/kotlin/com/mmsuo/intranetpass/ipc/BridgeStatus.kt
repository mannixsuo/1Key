package com.mmsuo.intranetpass.ipc

/**
 * Local bridge the desktop owns for browser extensions.
 * Native Messaging is preferred; loopback HTTP with a pairing token is the fallback.
 */
data class BridgeStatus(
    val nativeMessagingReady: Boolean,
    val loopbackReady: Boolean,
    val detail: String,
    val loopbackPort: Int? = null,
    val pairingFile: String? = null,
) {
    /**
     * One Chinese line for the status cabin: ready, or a short failure reason.
     * Prefer Native Messaging registration; fall back to loopback / [detail].
     */
    fun cabinOneLiner(): String = when {
        nativeMessagingReady -> "桥接就绪"
        !loopbackReady -> detail.trim().ifBlank { "桥接未就绪" }
        else -> "桥接未就绪：Native Messaging 未注册"
    }

    companion object {
        fun skeleton(): BridgeStatus = BridgeStatus(
            nativeMessagingReady = false,
            loopbackReady = false,
            detail = "Native Messaging 宿主尚未启动",
        )

        fun unavailable(reason: String): BridgeStatus = BridgeStatus(
            nativeMessagingReady = false,
            loopbackReady = false,
            detail = reason,
        )
    }
}
