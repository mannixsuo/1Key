package com.mmsuo.intranetpass.ipc

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Chrome / Edge / Firefox Native Messaging 帧格式：
 * 4 字节小端长度 + UTF-8 JSON。超过 [BridgeProtocol.MAX_MESSAGE_BYTES] 拒绝，防止恶意撑爆。
 *
 * 32-bit little-endian length followed by a UTF-8 JSON payload.
 */
object NativeMessagingFraming {
    fun readMessage(input: InputStream): String? {
        val header = input.readNBytes(4)
        if (header.isEmpty()) return null
        if (header.size < 4) throw EOFException("Truncated Native Messaging length prefix")
        val length = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int
        if (length < 0 || length > BridgeProtocol.MAX_MESSAGE_BYTES) {
            throw IllegalArgumentException("Native Messaging payload length out of range: $length")
        }
        val payload = input.readNBytes(length)
        if (payload.size < length) throw EOFException("Truncated Native Messaging payload")
        return payload.toString(Charsets.UTF_8)
    }

    fun writeMessage(output: OutputStream, json: String) {
        val payload = json.toByteArray(Charsets.UTF_8)
        require(payload.size <= BridgeProtocol.MAX_MESSAGE_BYTES) { "Native Messaging payload too large" }
        val header = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array()
        output.write(header)
        output.write(payload)
        output.flush()
    }
}
