package com.mmsuo.intranetpass.desktop.ipc

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeMessagingLaunchTest {
    @Test
    fun flagEnablesNativeMessagingMode() {
        assertTrue(NativeMessagingLaunch.isNativeMessagingMode(arrayOf("--native-messaging")))
        assertTrue(NativeMessagingLaunch.isNativeMessagingMode(arrayOf("--native-messaging", "extra")))
        assertFalse(NativeMessagingLaunch.isNativeMessagingMode(arrayOf("--register-native-host")))
        assertFalse(NativeMessagingLaunch.isNativeMessagingMode(emptyArray()))
    }

    @Test
    fun windowsBrowserOriginEnablesNativeMessagingMode() {
        assertTrue(
            NativeMessagingLaunch.isNativeMessagingMode(
                arrayOf("chrome-extension://gnknchkoacddibpoppnalfhlbnlbhaon/"),
            ),
        )
        assertTrue(
            NativeMessagingLaunch.isNativeMessagingMode(
                arrayOf("moz-extension://aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee/"),
            ),
        )
        assertTrue(
            NativeMessagingLaunch.isNativeMessagingMode(
                arrayOf("--origin=chrome-extension://abc/"),
            ),
        )
        assertFalse(NativeMessagingLaunch.isNativeMessagingMode(arrayOf("https://example.com/")))
    }
}
