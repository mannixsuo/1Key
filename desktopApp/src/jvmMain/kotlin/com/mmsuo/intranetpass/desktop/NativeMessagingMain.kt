package com.mmsuo.intranetpass.desktop

import com.mmsuo.intranetpass.desktop.ipc.NativeMessagingHost

/**
 * Legacy Gradle entry (`runNativeMessagingHost`). Prefer the desktop [main]
 * with [--native-messaging] so browsers and packaging share one binary.
 */
fun main() {
    NativeMessagingHost.runStdio()
}
