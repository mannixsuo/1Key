package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.vault.JvmAppDirectories
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Path

/**
 * Stdio relay used when the desktop binary is browser-launched in Native
 * Messaging mode. Forwards framed JSON to the already-running UI over the
 * pairing loopback, then exits. Secrets never leave the local machine.
 */
object NativeMessagingProxy {
    fun run(
        input: InputStream,
        output: OutputStream,
        dataDir: Path = JvmAppDirectories.defaultDataDir(),
        errorLog: (String) -> Unit = { message -> System.err.println(message) },
    ) {
        while (true) {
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
