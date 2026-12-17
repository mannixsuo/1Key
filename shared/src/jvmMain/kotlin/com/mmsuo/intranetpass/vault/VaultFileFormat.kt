package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.crypto.EmptyMasterPasswordKdf
import com.mmsuo.intranetpass.crypto.KdfParams
import com.mmsuo.intranetpass.crypto.PasswordMasterKdf
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal val VaultJson = Json {
    prettyPrint = true
    encodeDefaults = true
    ignoreUnknownKeys = true
}

@Serializable
internal data class VaultEnvelope(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val emptyMasterPassword: Boolean,
    val kdfPath: String,
    val kdf: VaultKdfRecord,
    val cipher: String = CIPHER,
    val nonce: String,
    val ciphertext: String,
) {
    companion object {
        const val FORMAT = "intranetpass.vault"
        const val VERSION = 1
        const val CIPHER = "AES-256-GCM"
        const val BACKUP_FORMAT = "intranetpass.backup"
    }
}

@Serializable
internal data class VaultKdfRecord(
    val algorithm: String,
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    val hashLengthBytes: Int,
    val salt: String,
)

@Serializable
internal data class VaultPayload(
    val version: Int = 1,
    val credentials: List<CredentialRecord> = emptyList(),
    val whitelist: List<String> = emptyList(),
)

@Serializable
internal data class CredentialRecord(
    val id: String,
    val title: String,
    val host: String,
    val username: String,
    val password: String,
)

@Serializable
internal data class PlaintextExport(
    val format: String = PLAINTEXT_FORMAT,
    val version: Int = 1,
    val plaintext: Boolean = true,
    val warning: String = PLAINTEXT_WARNING,
    val credentials: List<CredentialRecord> = emptyList(),
    val whitelist: List<String> = emptyList(),
) {
    companion object {
        const val PLAINTEXT_FORMAT = "intranetpass.plaintext"
        const val PLAINTEXT_WARNING = "此文件包含明文密码，仅在已解锁后导出。请勿通过网络或共享目录传播。"
    }
}

internal fun VaultSnapshot.toPayload(): VaultPayload = VaultPayload(
    credentials = credentials.map {
        CredentialRecord(it.id, it.title, it.host, it.username, it.password)
    },
    whitelist = whitelist,
)

internal fun VaultPayload.toSnapshot(): VaultSnapshot = VaultSnapshot(
    credentials = credentials.map {
        Credential(it.id, it.title, it.host, it.username, it.password)
    },
    whitelist = whitelist,
)

internal fun VaultSnapshot.toPlaintextExport(): PlaintextExport = PlaintextExport(
    credentials = toPayload().credentials,
    whitelist = whitelist,
)

@OptIn(ExperimentalEncodingApi::class)
internal fun encodeBase64(bytes: ByteArray): String = Base64.Default.encode(bytes)

@OptIn(ExperimentalEncodingApi::class)
internal fun decodeBase64(value: String): ByteArray = Base64.Default.decode(value)

internal fun kdfPathFor(emptyMasterPassword: Boolean): String {
    return if (emptyMasterPassword) EmptyMasterPasswordKdf.PATH else PasswordMasterKdf.PATH
}

internal fun aadFor(
    emptyMasterPassword: Boolean,
    kdfPath: String,
    params: KdfParams,
    salt: ByteArray,
): ByteArray {
    val canonical = buildString {
        append(VaultEnvelope.FORMAT)
        append('|')
        append(VaultEnvelope.VERSION)
        append('|')
        append(emptyMasterPassword)
        append('|')
        append(kdfPath)
        append('|')
        append(params.algorithm)
        append('|')
        append(params.memoryKiB)
        append('|')
        append(params.iterations)
        append('|')
        append(params.parallelism)
        append('|')
        append(params.hashLengthBytes)
        append('|')
        append(encodeBase64(salt))
        append('|')
        append(VaultEnvelope.CIPHER)
    }
    return canonical.toByteArray(Charsets.UTF_8)
}

internal fun encodeEnvelope(envelope: VaultEnvelope): String = VaultJson.encodeToString(envelope)

internal fun decodeEnvelope(text: String): VaultEnvelope {
    val envelope = VaultJson.decodeFromString<VaultEnvelope>(text)
    require(envelope.format == VaultEnvelope.FORMAT || envelope.format == VaultEnvelope.BACKUP_FORMAT) {
        "不是本应用的加密保险库或备份文件"
    }
    require(envelope.version == VaultEnvelope.VERSION) { "不支持的保险库版本: ${envelope.version}" }
    require(envelope.cipher == VaultEnvelope.CIPHER) { "不支持的加密算法: ${envelope.cipher}" }
    val expectedPath = kdfPathFor(envelope.emptyMasterPassword)
    require(envelope.kdfPath == expectedPath) { "主密码派生路径与标记不一致" }
    envelope.kdf.toParams().validate().getOrThrow()
    return envelope
}

internal fun VaultKdfRecord.toParams(): KdfParams = KdfParams(
    algorithm = algorithm,
    memoryKiB = memoryKiB,
    iterations = iterations,
    parallelism = parallelism,
    hashLengthBytes = hashLengthBytes,
)

internal fun KdfParams.toRecord(salt: ByteArray): VaultKdfRecord = VaultKdfRecord(
    algorithm = algorithm,
    memoryKiB = memoryKiB,
    iterations = iterations,
    parallelism = parallelism,
    hashLengthBytes = hashLengthBytes,
    salt = encodeBase64(salt),
)
