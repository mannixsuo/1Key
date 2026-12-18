package com.mmsuo.intranetpass.desktop.ipc

/**
 * 浏览器如何把桌面二进制当作 Native Messaging 宿主拉起。
 *
 * Chromium / Firefox 清单的 `path` 不能带 argv：
 * - **Windows**：浏览器追加 extension origin（`chrome-extension://…` / `moz-extension://…`）；
 * - **Linux / macOS**：薄跳板自行加上 [--native-messaging]。
 *
 * How browsers invoke the desktop binary as a Native Messaging host.
 */
object NativeMessagingLaunch {
    const val FLAG = "--native-messaging"

    /**
     * 任一为显式 FLAG，或任一 argv 像浏览器附加的 extension origin，即进入 stdio 宿主模式
     * （跳过 Compose UI，避免写脏 stdout）。
     */
    fun isNativeMessagingMode(args: Array<String>): Boolean {
        if (args.any { it == FLAG || it.startsWith("$FLAG=") }) return true
        return args.any { isBrowserExtensionOrigin(it) }
    }

    /** 识别 Windows 浏览器附加的 origin（含 `--origin=` / `--parent-window=` 包装）。 */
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
