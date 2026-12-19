package com.mmsuo.onekey.desktop

import com.mmsuo.onekey.desktop.ipc.NativeMessagingHost

/**
 * 浏览器拉起的 Native Messaging 宿主入口 / Browser-launched Native Messaging host.
 *
 * 安装包中的 `1Key-BrowserSupport` 启动器以本类为 main。
 * stdout 专供 Native Messaging 帧；日志走 stderr。保险库仍由桌面 UI 进程持有。
 */
object OneKeyBrowserSupport {
    @JvmStatic
    fun main(args: Array<String>) {
        NativeMessagingHost.runStdio()
    }
}
