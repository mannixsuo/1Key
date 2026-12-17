package com.mmsuo.intranetpass.desktop

import com.mmsuo.intranetpass.desktop.ipc.NativeMessagingHost

/**
 * Entry point launched by Chrome, Edge, and Firefox.
 * stdout is reserved for Native Messaging frames; logs go to stderr.
 */
fun main() {
    NativeMessagingHost.runStdio()
}
