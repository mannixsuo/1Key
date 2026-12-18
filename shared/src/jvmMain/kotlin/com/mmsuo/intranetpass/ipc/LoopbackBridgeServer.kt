package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.vault.JvmAppDirectories
import com.mmsuo.intranetpass.vault.VaultSession
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.Executors

/**
 * 本机回环 HTTP 桥 / Localhost HTTP bridge for the NM child process.
 *
 * 仅绑定 127.0.0.1；每次 RPC 必须带 pairing token（头或 Bearer）。
 * Bound to loopback only; every RPC requires the pairing token.
 */
class LoopbackBridgeServer private constructor(
    private val server: HttpServer,
    private val dataDir: Path,
    val pairing: BridgePairing,
    val pairingFile: Path,
) {
    fun status(): BridgeStatus = BridgeStatus(
        nativeMessagingReady = true,
        loopbackReady = true,
        loopbackPort = pairing.port,
        pairingFile = pairingFile.toAbsolutePath().toString(),
        detail = "回环桥接 ${pairing.host}:${pairing.port} · Native Messaging 宿主 ${BridgeProtocol.HOST_NAME}",
    )

    fun stop() {
        server.stop(0)
        BridgePairingStore.delete(dataDir)
    }

    companion object {
        fun start(
            session: VaultSession,
            dataDir: Path = JvmAppDirectories.defaultDataDir(),
        ): LoopbackBridgeServer {
            val handler = BridgeRpcHandler(session)
            val token = BridgePairingStore.newToken()
            val server = HttpServer.create(
                InetSocketAddress(InetAddress.getByName(BridgeProtocol.LOOPBACK_HOST), 0),
                0,
            )
            val port = server.address.port
            val pairing = BridgePairing(port = port, token = token)
            val pairingFile = BridgePairingStore.write(dataDir, pairing)

            server.createContext(BridgeProtocol.RPC_PATH) { exchange ->
                handleRpc(exchange, handler, pairing)
            }
            server.executor = Executors.newCachedThreadPool { runnable ->
                Thread(runnable, "intranetpass-loopback").apply { isDaemon = true }
            }
            server.start()
            return LoopbackBridgeServer(server, dataDir, pairing, pairingFile)
        }

        private fun handleRpc(
            exchange: HttpExchange,
            handler: BridgeRpcHandler,
            pairing: BridgePairing,
        ) {
            try {
                addCors(exchange)
                if (exchange.requestMethod.equals("OPTIONS", ignoreCase = true)) {
                    exchange.sendResponseHeaders(204, -1)
                    return
                }
                if (!exchange.requestMethod.equals("POST", ignoreCase = true)) {
                    writeJson(exchange, 405, errorJson("method", "POST required"))
                    return
                }
                // 双保险：绑定已是 loopback，仍拒绝非回环对端。
                if (!isLoopback(exchange)) {
                    writeJson(exchange, 403, errorJson("forbidden", "Loopback only"))
                    return
                }
                // 常量时间比较 pairing token，避免侧信道；缺失/错误一律 401。
                val presented = presentedToken(exchange)
                if (presented == null || !tokensEqual(presented, pairing.token)) {
                    writeJson(
                        exchange,
                        401,
                        BridgeJson.encodeResponse(
                            BridgeResponse(
                                type = BridgeProtocol.TYPE_ERROR,
                                requestId = "unauthorized",
                                ok = false,
                                appRunning = true,
                                code = BridgeProtocol.CODE_UNAUTHORIZED,
                                message = "Pairing token required",
                            ),
                        ),
                    )
                    return
                }
                val body = readBody(exchange) ?: run {
                    writeJson(exchange, 413, errorJson("too-large", "Request too large"))
                    return
                }
                val response = enrichWithLoopbackHint(handler.handleJson(body), pairing)
                writeJson(exchange, 200, BridgeJson.encodeResponse(response))
            } catch (failure: Exception) {
                runCatching {
                    writeJson(
                        exchange,
                        500,
                        BridgeJson.encodeResponse(
                            BridgeResponse(
                                type = BridgeProtocol.TYPE_ERROR,
                                requestId = "internal",
                                ok = false,
                                code = BridgeProtocol.CODE_INTERNAL,
                                message = failure.message ?: "Loopback bridge failed",
                            ),
                        ),
                    )
                }
            } finally {
                exchange.close()
            }
        }

        /**
         * Attach loopback pairing to ping/status so the extension can switch to
         * direct HTTP after the first (cold) Native Messaging hop.
         */
        internal fun enrichWithLoopbackHint(
            response: BridgeResponse,
            pairing: BridgePairing,
        ): BridgeResponse {
            if (response.type != BridgeProtocol.TYPE_PONG && response.type != BridgeProtocol.TYPE_STATUS) {
                return response
            }
            if (response.appRunning == false) return response
            return response.copy(
                loopbackHost = pairing.host,
                loopbackPort = pairing.port,
                loopbackToken = pairing.token,
                loopbackRpcPath = pairing.rpcPath,
            )
        }

        private fun presentedToken(exchange: HttpExchange): String? {
            val header = exchange.requestHeaders.getFirst(BridgeProtocol.TOKEN_HEADER)
            if (!header.isNullOrBlank()) return header.trim()
            val authorization = exchange.requestHeaders.getFirst("Authorization") ?: return null
            val prefix = "Bearer "
            return if (authorization.startsWith(prefix, ignoreCase = true)) {
                authorization.substring(prefix.length).trim()
            } else {
                null
            }
        }

        private fun isLoopback(exchange: HttpExchange): Boolean {
            val address = exchange.remoteAddress?.address ?: return false
            return address.isLoopbackAddress
        }

        private fun readBody(exchange: HttpExchange): String? {
            val declared = exchange.requestHeaders.getFirst("Content-Length")?.toIntOrNull()
            if (declared != null && declared > BridgeProtocol.MAX_MESSAGE_BYTES) return null
            val bytes = exchange.requestBody.readNBytes(BridgeProtocol.MAX_MESSAGE_BYTES + 1)
            if (bytes.size > BridgeProtocol.MAX_MESSAGE_BYTES) return null
            return bytes.toString(Charsets.UTF_8)
        }

        private fun addCors(exchange: HttpExchange) {
            exchange.responseHeaders.set("Access-Control-Allow-Origin", "*")
            exchange.responseHeaders.set("Access-Control-Allow-Headers", "Authorization, Content-Type, ${BridgeProtocol.TOKEN_HEADER}")
            exchange.responseHeaders.set("Access-Control-Allow-Methods", "POST, OPTIONS")
        }

        private fun writeJson(exchange: HttpExchange, status: Int, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        private fun errorJson(requestId: String, message: String): String = BridgeJson.encodeResponse(
            BridgeResponse(
                type = BridgeProtocol.TYPE_ERROR,
                requestId = requestId,
                ok = false,
                code = BridgeProtocol.CODE_INVALID_REQUEST,
                message = message,
            ),
        )
    }
}
