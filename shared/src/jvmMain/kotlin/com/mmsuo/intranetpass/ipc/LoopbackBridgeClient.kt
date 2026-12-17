package com.mmsuo.intranetpass.ipc

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

object LoopbackBridgeClient {
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .build()

    fun rpc(pairing: BridgePairing, requestJson: String): String {
        require(pairing.host == BridgeProtocol.LOOPBACK_HOST || pairing.host == "localhost") {
            "Loopback pairing host must be localhost"
        }
        val uri = URI.create("http://${pairing.host}:${pairing.port}${pairing.rpcPath}")
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json; charset=utf-8")
            .header(BridgeProtocol.TOKEN_HEADER, pairing.token)
            .POST(HttpRequest.BodyPublishers.ofString(requestJson, Charsets.UTF_8))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        if (response.statusCode() == 401) {
            return BridgeJson.encodeResponse(
                BridgeResponse(
                    type = BridgeProtocol.TYPE_ERROR,
                    requestId = requestIdOrUnknown(requestJson),
                    ok = false,
                    appRunning = true,
                    code = BridgeProtocol.CODE_UNAUTHORIZED,
                    message = "Pairing token rejected",
                ),
            )
        }
        if (response.statusCode() !in 200..299) {
            return BridgeJson.encodeResponse(
                BridgeResponse(
                    type = BridgeProtocol.TYPE_ERROR,
                    requestId = requestIdOrUnknown(requestJson),
                    ok = false,
                    appRunning = true,
                    code = BridgeProtocol.CODE_INTERNAL,
                    message = "Loopback bridge HTTP ${response.statusCode()}",
                ),
            )
        }
        return response.body()
    }

    private fun requestIdOrUnknown(requestJson: String): String {
        return runCatching { BridgeJson.decodeRequest(requestJson).requestId }.getOrDefault("unknown")
    }
}
