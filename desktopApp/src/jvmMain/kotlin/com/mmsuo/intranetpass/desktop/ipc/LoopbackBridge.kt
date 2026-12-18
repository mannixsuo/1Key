package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ipc.LoopbackBridgeServer
import com.mmsuo.intranetpass.vault.VaultSession

/**
 * 本机回环 IPC 门面 / Local loopback IPC facade.
 *
 * UI 启动时绑定 127.0.0.1 并写出 pairing 文件；NM 子进程读 token 后 POST 到同一会话上的
 * [com.mmsuo.intranetpass.ipc.BridgeRpcHandler]。扩展侧只走 Native Messaging，此路径是宿主内转发。
 *
 * Localhost HTTP plus a pairing token written by the desktop app; NM child relays here.
 */
object LoopbackBridge {
    fun start(session: VaultSession): LoopbackBridgeServer = LoopbackBridgeServer.start(session)

    fun unavailable(reason: String): BridgeStatus = BridgeStatus.unavailable(reason)
}
