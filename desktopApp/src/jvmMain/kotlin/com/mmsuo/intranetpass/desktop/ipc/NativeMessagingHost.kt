package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import com.mmsuo.intranetpass.ipc.NativeMessagingProxy

/**
 * Desktop Native Messaging host. Browsers launch [NativeMessagingMain] as a
 * separate stdio process; that process relays to the running desktop loopback.
 */
object NativeMessagingHost {
    const val HOST_NAME = BridgeProtocol.HOST_NAME

    fun runStdio() {
        NativeMessagingProxy.run(System.`in`, System.out)
    }
}
