package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.vault.JvmAppDirectories
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Path

/**
 * Native Messaging stdio 转发器 / Stdio relay for browser-launched NM mode.
 *
 * 读长度前缀 JSON → 经 pairing 文件连到已运行 UI 的回环 HTTP → 写回 stdout。
 * 密钥不出本机；UI 未运行时返回 [BridgeProtocol.CODE_APP_UNAVAILABLE]（ping/getStatus 则标记 appRunning=false）。
 *
 * Forwards framed JSON to the UI over the pairing loopback. Secrets stay local.
 */
object NativeMessagingProxy {
    fun run(
        input: InputStream,
        output: OutputStream,
        dataDir: Path = JvmAppDirectories.defaultDataDir(),
        errorLog: (String) -> Unit = { message -> System.err.println(message) },
    ) {
        while (true) {
            // 管道 EOF / 截断：浏览器关连接，安静退出（勿再写半帧）。
            val payload = try {
                NativeMessagingFraming.readMessage(input)
            } catch (failure: Exception) {
                errorLog("Native Messaging read failed: ${failure.message}")
                return
            } ?: return

            val responseJson = try {
                relay(payload, dataDir)
            } catch (failure: Exception) {
                errorLog("Native Messaging relay failed: ${failure.message}")
                BridgeJson.encodeResponse(
                    unavailable(payload, "转发失败：${failure.message ?: "未知错误"}"),
                )
            }
            NativeMessagingFraming.writeMessage(output, responseJson)
        }
    }

    internal fun relay(requestJson: String, dataDir: Path): String {
        // pairing 文件由 UI 进程写入；缺失即「应用未跑 / 已退出」。
        val pairing = BridgePairingStore.read(dataDir)
            ?: return BridgeJson.encodeResponse(
                unavailable(requestJson, "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。"),
            )
        return try {
            LoopbackBridgeClient.rpc(pairing, requestJson)
        } catch (failure: Exception) {
            BridgeJson.encodeResponse(
                unavailable(
                    requestJson,
                    "无法连接桌面应用本地桥接：${failure.message ?: "未知错误"}。请确认应用仍在运行。",
                ),
            )
        }
    }

    /**
     * ping/getStatus：用 appRunning=false 的成功形响应，便于扩展区分「宿主在、应用没开」与协议错误。
     * 其他类型：CODE_APP_UNAVAILABLE。
     */
    private fun unavailable(requestJson: String, message: String): BridgeResponse {
        val requestId = runCatching { BridgeJson.decodeRequest(requestJson).requestId }.getOrDefault("unknown")
        val type = runCatching { BridgeJson.decodeRequest(requestJson).type }.getOrNull()
        if (type == BridgeProtocol.TYPE_PING || type == BridgeProtocol.TYPE_GET_STATUS) {
            return BridgeResponse(
                type = if (type == BridgeProtocol.TYPE_PING) BridgeProtocol.TYPE_PONG else BridgeProtocol.TYPE_STATUS,
                requestId = requestId,
                ok = true,
                unlocked = false,
                appRunning = false,
                message = message,
            )
        }
        return BridgeResponse(
            type = BridgeProtocol.TYPE_ERROR,
            requestId = requestId,
            ok = false,
            unlocked = false,
            appRunning = false,
            code = BridgeProtocol.CODE_APP_UNAVAILABLE,
            message = message,
        )
    }
}
