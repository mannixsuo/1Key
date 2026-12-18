package com.mmsuo.intranetpass.ipc

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * UI 进程写出的 pairing：NM 子进程据此连接回环 RPC（端口 + 一次性会话 token）。
 * Written by the UI process so the NM child can reach the loopback RPC.
 */
@Serializable
data class BridgePairing(
    val protocolVersion: Int = BridgeProtocol.VERSION,
    val host: String = BridgeProtocol.LOOPBACK_HOST,
    val port: Int,
    val token: String,
    val rpcPath: String = BridgeProtocol.RPC_PATH,
)

/** pairing 文件读写；POSIX 下尽量收紧为仅所有者可读写。 */
object BridgePairingStore {
    private val json = BridgeJson.format
    private val random = SecureRandom()

    fun pairingFile(dataDir: Path): Path = dataDir.resolve(BridgeProtocol.PAIRING_FILE_NAME)

    fun newToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return bytes.joinToString("") { byte -> "%02x".format(byte) }
    }

    fun write(dataDir: Path, pairing: BridgePairing): Path {
        Files.createDirectories(dataDir)
        val file = pairingFile(dataDir)
        file.writeText(json.encodeToString(pairing))
        restrictPermissions(file)
        return file
    }

    fun read(dataDir: Path): BridgePairing? {
        val file = pairingFile(dataDir)
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<BridgePairing>(file.readText()) }.getOrNull()
    }

    fun delete(dataDir: Path) {
        runCatching { Files.deleteIfExists(pairingFile(dataDir)) }
    }

    private fun restrictPermissions(file: Path) {
        runCatching {
            Files.setPosixFilePermissions(
                file,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        }
    }
}

/** 常量时间比较，降低 pairing token 比较的时序侧信道风险。 */
internal fun tokensEqual(left: String, right: String): Boolean {
    val a = left.toByteArray(Charsets.UTF_8)
    val b = right.toByteArray(Charsets.UTF_8)
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) {
        diff = diff or (a[i].toInt() xor b[i].toInt())
    }
    return diff == 0
}
