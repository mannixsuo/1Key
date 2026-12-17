package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ipc.LoopbackBridgeServer
import com.mmsuo.intranetpass.vault.VaultSession

/**
 * Fallback local IPC: localhost HTTP plus a pairing token written by the desktop app.
 */
object LoopbackBridge {
    fun start(session: VaultSession): LoopbackBridgeServer = LoopbackBridgeServer.start(session)

    fun unavailable(reason: String): BridgeStatus = BridgeStatus.unavailable(reason)
}
