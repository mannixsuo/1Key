package com.mmsuo.intranetpass.desktop.ipc

/**
 * Fallback local IPC: localhost HTTP plus a one-time pairing token written by the desktop app.
 */
object LoopbackBridge {
    const val DEFAULT_PORT = 0

    fun isStarted(): Boolean = false
}
