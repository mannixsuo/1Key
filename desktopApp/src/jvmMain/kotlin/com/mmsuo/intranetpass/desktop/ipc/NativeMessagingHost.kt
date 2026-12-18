package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import com.mmsuo.intranetpass.ipc.NativeMessagingProxy

/**
 * Stdio Native Messaging 入口 / Stdio Native Messaging bridge.
 *
 * 浏览器短暂拉起**同一桌面二进制**（[--native-messaging] 或 Windows origin 模式）；
 * 本进程把帧转发到已在跑的 UI（回环 + pairing），管道关闭即退出。
 * **不是**单独常驻的宿主进程。
 *
 * Browsers briefly launch the same desktop binary; this process relays to the
 * already-running UI over loopback and exits when the browser closes the pipe.
 */
object NativeMessagingHost {
    const val HOST_NAME = BridgeProtocol.HOST_NAME

    fun runStdio() {
        NativeMessagingProxy.run(System.`in`, System.out)
    }
}
