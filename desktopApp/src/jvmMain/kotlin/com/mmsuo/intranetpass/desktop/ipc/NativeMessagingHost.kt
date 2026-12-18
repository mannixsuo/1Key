package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import com.mmsuo.intranetpass.ipc.NativeMessagingProxy

/**
 * Stdio Native Messaging bridge. Browsers briefly launch the **same desktop
 * app binary** in [--native-messaging] / origin mode; this process relays to
 * the already-running UI instance over loopback and exits when the browser
 * closes the pipe. It is not a separately started long-lived host app.
 */
object NativeMessagingHost {
    const val HOST_NAME = BridgeProtocol.HOST_NAME

    fun runStdio() {
        NativeMessagingProxy.run(System.`in`, System.out)
    }
}
