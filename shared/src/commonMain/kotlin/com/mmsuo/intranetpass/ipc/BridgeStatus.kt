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
