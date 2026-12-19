package com.mmsuo.onekey.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import com.mmsuo.intranetpass.ipc.NativeMessagingProxy

/**
 * Stdio Native Messaging 入口 / Stdio Native Messaging bridge.
 *
 * 浏览器短暂拉起独立宿主 `1Key-BrowserSupport`（[com.mmsuo.onekey.desktop.OneKeyBrowserSupport]）；
 * 本进程把帧转发到已在跑的 UI（回环 + pairing），管道关闭即退出。
 *
 * Browsers briefly launch the separate 1Key-BrowserSupport host; this process relays
 * to the already-running UI over loopback and exits when the browser closes the pipe.
 */
object NativeMessagingHost {
    const val HOST_NAME = BridgeProtocol.HOST_NAME

    fun runStdio() {
        NativeMessagingProxy.run(System.`in`, System.out)
    }
}
