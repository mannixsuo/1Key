package com.mmsuo.intranetpass.ipc

import kotlin.test.Test
import kotlin.test.assertEquals

class BridgeStatusCabinOneLinerTest {
    @Test
    fun readyWhenNativeMessagingRegistered() {
        val status = BridgeStatus(
            nativeMessagingReady = true,
            loopbackReady = true,
            detail = "回环桥接 127.0.0.1:1234 · 已注册",
        )
        assertEquals("桥接就绪", status.cabinOneLiner())
    }

    @Test
    fun failsWithDetailWhenLoopbackDown() {
        val status = BridgeStatus.unavailable("回环桥接未能启动：端口占用")
        assertEquals("回环桥接未能启动：端口占用", status.cabinOneLiner())
    }

    @Test
    fun failsWhenHostNotRegistered() {
        val status = BridgeStatus(
            nativeMessagingReady = false,
            loopbackReady = true,
            detail = "回环可用 · 尚未注册",
        )
        assertEquals("桥接未就绪：Native Messaging 未注册", status.cabinOneLiner())
    }
}
