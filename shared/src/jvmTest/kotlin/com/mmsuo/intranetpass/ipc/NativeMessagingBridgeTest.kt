package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.crypto.KdfParams
import com.mmsuo.intranetpass.vault.Credential
import com.mmsuo.intranetpass.vault.JvmVaultStore
import com.mmsuo.intranetpass.vault.VaultSession
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeMessagingBridgeTest {
    @Test
    fun framingRoundTripUsesLittleEndianLength() {
        val json = """{"type":"ping","requestId":"r1"}"""
        val output = ByteArrayOutputStream()
        NativeMessagingFraming.writeMessage(output, json)
        val bytes = output.toByteArray()
        assertEquals(json.toByteArray(Charsets.UTF_8).size, bytes[0].toInt() and 0xff)
        assertEquals(0, bytes[1].toInt())
        val decoded = NativeMessagingFraming.readMessage(ByteArrayInputStream(bytes))
        assertEquals(json, decoded)
        assertNull(NativeMessagingFraming.readMessage(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun loopbackRequiresTokenAndMatchesCredentialHost() {
        val dataDir = Files.createTempDirectory("intranet-pass-bridge")
        val session = unlockedSession(dataDir.resolve("vault.ipvault"))
        val server = LoopbackBridgeServer.start(session, dataDir)
        try {
            val pairing = BridgePairingStore.read(dataDir)
            assertEquals(server.pairing.token, pairing?.token)

            val unauthorized = post(server.pairing, token = "wrong", body = pingJson("u1"))
            assertEquals(401, unauthorized.statusCode())

            val ping = rpc(server.pairing, pingJson("p1"))
            assertEquals(BridgeProtocol.TYPE_PONG, ping.type)
            assertEquals(true, ping.unlocked)
            assertEquals(server.pairing.port, ping.loopbackPort)
            assertEquals(server.pairing.token, ping.loopbackToken)
            assertEquals(server.pairing.host, ping.loopbackHost)
            assertEquals(server.pairing.rpcPath, ping.loopbackRpcPath)

            val matched = rpc(
                server.pairing,
                BridgeJson.encodeRequest(
                    BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "l1", host = "portal.intranet.local"),
                ),
            )
            assertEquals(true, matched.allowed)
            assertEquals("s3cret-value", matched.credentials?.single()?.password)

            val noMatch = rpc(
                server.pairing,
                BridgeJson.encodeRequest(
                    BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "l2", host = "evil.example"),
                ),
            )
            assertEquals(true, noMatch.allowed)
            assertTrue(noMatch.credentials.isNullOrEmpty())
            assertFalse(BridgeJson.encodeResponse(noMatch).contains("s3cret-value"))

            session.lock()
            val locked = rpc(
                server.pairing,
                BridgeJson.encodeRequest(
                    BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "l3", host = "portal.intranet.local"),
                ),
            )
            assertEquals(BridgeProtocol.CODE_LOCKED, locked.code)
            assertFalse(BridgeJson.encodeResponse(locked).contains("s3cret-value"))
        } finally {
            server.stop()
            session.lock()
        }
        assertNull(BridgePairingStore.read(dataDir))
    }

    @Test
    fun nativeMessagingProxyRelaysThroughLoopback() {
        val dataDir = Files.createTempDirectory("intranet-pass-nmh")
        val session = unlockedSession(dataDir.resolve("vault.ipvault"))
        val server = LoopbackBridgeServer.start(session, dataDir)
        try {
            val request = BridgeJson.encodeRequest(
                BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "n1", host = "portal.intranet.local"),
            )
            val stdin = ByteArrayOutputStream()
            NativeMessagingFraming.writeMessage(stdin, request)
            val stdout = ByteArrayOutputStream()
            NativeMessagingProxy.run(
                input = ByteArrayInputStream(stdin.toByteArray()),
                output = stdout,
                dataDir = dataDir,
                errorLog = {},
            )
            val responseJson = NativeMessagingFraming.readMessage(ByteArrayInputStream(stdout.toByteArray()))
            val response = BridgeJson.decodeResponse(responseJson!!)
            assertEquals(true, response.allowed)
            assertEquals("alice", response.credentials?.single()?.username)
        } finally {
            server.stop()
        }
    }

    @Test
    fun warmLoopbackRpcStaysSubSecondAfterHandshake() {
        val dataDir = Files.createTempDirectory("intranet-pass-warm")
        val session = unlockedSession(dataDir.resolve("vault.ipvault"))
        val server = LoopbackBridgeServer.start(session, dataDir)
        try {
            val handshake = rpc(server.pairing, pingJson("warm-0"))
            assertEquals(server.pairing.token, handshake.loopbackToken)

            val started = System.nanoTime()
            repeat(8) { index ->
                val lookup = rpc(
                    server.pairing,
                    BridgeJson.encodeRequest(
                        BridgeRequest(
                            BridgeProtocol.TYPE_LOOKUP_CREDENTIALS,
                            "warm-$index",
                            host = "portal.intranet.local",
                        ),
                    ),
                )
                assertEquals("alice", lookup.credentials?.single()?.username)
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            // Cold JVM NM host is ~seconds; warm loopback must stay well under 1s for 8 RPCs.
            assertTrue(elapsedMs < 1_000, "warm loopback 8 RPCs took ${elapsedMs}ms")
        } finally {
            server.stop()
        }
    }

    @Test
    fun nativeMessagingProxyKeepsServingMultipleFramedMessages() {
        val dataDir = Files.createTempDirectory("intranet-pass-nmh-multi")
        val session = unlockedSession(dataDir.resolve("vault.ipvault"))
        val server = LoopbackBridgeServer.start(session, dataDir)
        try {
            val stdin = ByteArrayOutputStream()
            NativeMessagingFraming.writeMessage(stdin, pingJson("m1"))
            NativeMessagingFraming.writeMessage(
                stdin,
                BridgeJson.encodeRequest(
                    BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "m2", host = "portal.intranet.local"),
                ),
            )
            val stdout = ByteArrayOutputStream()
            NativeMessagingProxy.run(
                input = ByteArrayInputStream(stdin.toByteArray()),
                output = stdout,
                dataDir = dataDir,
                errorLog = {},
            )
            val stream = ByteArrayInputStream(stdout.toByteArray())
            val first = BridgeJson.decodeResponse(NativeMessagingFraming.readMessage(stream)!!)
            val second = BridgeJson.decodeResponse(NativeMessagingFraming.readMessage(stream)!!)
            assertEquals(BridgeProtocol.TYPE_PONG, first.type)
            assertEquals(server.pairing.port, first.loopbackPort)
            assertEquals(server.pairing.token, first.loopbackToken)
            assertEquals(true, second.allowed)
            assertEquals("alice", second.credentials?.single()?.username)
            assertNull(second.loopbackToken)
        } finally {
            server.stop()
        }
    }

    @Test
    fun nativeMessagingReportsAppUnavailableWithoutLoopback() {
        val dataDir = Files.createTempDirectory("intranet-pass-nmh-down")
        val stdout = ByteArrayOutputStream()
        val stdin = ByteArrayOutputStream()
        NativeMessagingFraming.writeMessage(stdin, pingJson("down-1"))
        NativeMessagingProxy.run(
            input = ByteArrayInputStream(stdin.toByteArray()),
            output = stdout,
            dataDir = dataDir,
            errorLog = {},
        )
        val response = BridgeJson.decodeResponse(
            NativeMessagingFraming.readMessage(ByteArrayInputStream(stdout.toByteArray()))!!,
        )
        assertEquals(false, response.appRunning)
        assertEquals(false, response.unlocked)
        assertTrue(response.message?.contains("桌面应用未运行") == true)
    }

    private fun unlockedSession(vaultFile: java.nio.file.Path): VaultSession {
        val session = VaultSession(JvmVaultStore(vaultFile, createKdfParams = KdfParams.test))
        session.unlock("pw").getOrThrow()
        session.upsertCredential(
            Credential(
                id = "cred-1",
                title = "门户",
                host = "portal.intranet.local",
                username = "alice",
                password = "s3cret-value",
            ),
        ).getOrThrow()
        return session
    }

    private fun pingJson(requestId: String): String =
        BridgeJson.encodeRequest(BridgeRequest(BridgeProtocol.TYPE_PING, requestId))

    private fun rpc(pairing: BridgePairing, body: String): BridgeResponse {
        val response = post(pairing, pairing.token, body)
        assertEquals(200, response.statusCode())
        return BridgeJson.decodeResponse(response.body())
    }

    private fun post(pairing: BridgePairing, token: String, body: String): HttpResponse<String> {
        val client = HttpClient.newHttpClient()
        val request = HttpRequest.newBuilder(
            URI.create("http://${pairing.host}:${pairing.port}${pairing.rpcPath}"),
        )
            .header("Content-Type", "application/json")
            .header(BridgeProtocol.TOKEN_HEADER, token)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }
}
