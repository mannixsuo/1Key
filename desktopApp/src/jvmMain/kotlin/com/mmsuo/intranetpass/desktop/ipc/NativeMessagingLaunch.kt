package com.mmsuo.intranetpass.desktop.ipc

/**
 * How browsers invoke the desktop binary as a Native Messaging host.
 *
 * Chromium / Firefox manifests cannot pass argv via `path`. On Windows they
 * append the extension origin (`chrome-extension://…` / `moz-extension://…`).
 * On Linux / macOS a thin trampoline adds [--native-messaging].
 */
object NativeMessagingLaunch {
    const val FLAG = "--native-messaging"

    fun isNativeMessagingMode(args: Array<String>): Boolean {
        if (args.any { it == FLAG || it.startsWith("$FLAG=") }) return true
        return args.any { isBrowserExtensionOrigin(it) }
    }

    fun isBrowserExtensionOrigin(arg: String): Boolean {
        val value = arg.trim().removePrefix("--").let { raw ->
            val eq = raw.indexOf('=')
            if (eq >= 0 && (raw.startsWith("origin") || raw.startsWith("parent-window"))) {
                raw.substring(eq + 1)
            } else {
                raw
            }
        }
        return value.startsWith("chrome-extension://", ignoreCase = true) ||
            value.startsWith("moz-extension://", ignoreCase = true)
    }
}
