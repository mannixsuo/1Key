package com.mmsuo.intranetpass.desktop.ipc

/**
 * Desktop process entry that will later speak Chrome/Edge/Firefox Native Messaging
 * over stdin/stdout. The installer registers this host with the browsers.
 */
object NativeMessagingHost {
    const val HOST_NAME = "com.mmsuo.intranetpass"

    fun isStarted(): Boolean = false
}
