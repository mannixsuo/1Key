package com.mmsuo.onekey.desktop

import com.mmsuo.onekey.desktop.ipc.NativeMessagingHost

/**
 * Legacy Gradle entry (`runNativeMessagingHost`). Prefer the desktop [main]
 * with [--native-messaging] so browsers and packaging share one binary.
 */
fun main() {
    NativeMessagingHost.runStdio()
}
