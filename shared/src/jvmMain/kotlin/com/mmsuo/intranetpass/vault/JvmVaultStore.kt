package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.crypto.AesGcmVaultCrypto
import com.mmsuo.intranetpass.crypto.KdfParams
import com.mmsuo.intranetpass.crypto.SealedPayload
import com.mmsuo.intranetpass.crypto.VaultCrypto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * 本地加密保险库存取 / Local encrypted vault file store.
 *
 * 打开时用信封上的 emptyMasterPassword 与输入是否为空交叉校验，避免「有密码库用空串」误开；
 * 派生密钥用后清零。落盘经临时文件 + ATOMIC_MOVE，降低写一半损坏风险。
 */
class JvmVaultStore(
    private val vaultFile: Path,
    private val crypto: VaultCrypto = AesGcmVaultCrypto(),
    private val createKdfParams: KdfParams = KdfParams.production,
) : VaultStore {
    private var cachedEmptyMasterPassword: Boolean? = null
    private var cachedKdfParams: KdfParams? = null
    private var cachedSalt: ByteArray? = null

    override fun exists(): Boolean = vaultFile.exists()

    override fun usesEmptyMasterPassword(): Boolean? {
        cachedEmptyMasterPassword?.let { return it }
        if (!exists()) return null
        return runCatching { readEnvelope(vaultFile).emptyMasterPassword }.getOrNull()
    }

    override fun locationDescription(): String = vaultFile.toAbsolutePath().toString()

    override fun open(masterPassword: String): Result<VaultSnapshot> {
        return runCatching {
            if (!exists()) {
                throw VaultUnlockException("还没有保险库文件")
            }
            val envelope = readEnvelope(vaultFile)
            val snapshot = decryptEnvelope(envelope, masterPassword)
            remember(envelope)
            snapshot
        }.recoverCatching { error ->
            throw wrapUnlockFailure(error)
        }
    }

    override fun save(
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
    ): Result<Unit> {
        return runCatching {
            val envelope = sealSnapshot(
                snapshot = snapshot,
                masterPassword = masterPassword,
                emptyMasterPassword = emptyMasterPassword,
                format = VaultEnvelope.FORMAT,
                reuseCachedKdf = exists() || cachedSalt != null,
            )
            writeAtomically(vaultFile, encodeEnvelope(envelope))
            remember(envelope)
        }
    }

    override fun exportEncryptedBackup(
        destination: String,
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
    ): Result<Unit> {
        return runCatching {
            val envelope = sealSnapshot(
                snapshot = snapshot,
                masterPassword = masterPassword,
                emptyMasterPassword = emptyMasterPassword,
                format = VaultEnvelope.BACKUP_FORMAT,
                reuseCachedKdf = cachedSalt != null,
            ).copy(format = VaultEnvelope.BACKUP_FORMAT)
            writeAtomically(Path.of(destination), encodeEnvelope(envelope))
        }
    }

    override fun importEncryptedBackup(source: String, backupPassword: String): Result<VaultSnapshot> {
        return runCatching {
            val envelope = readEnvelope(Path.of(source))
            decryptEnvelope(envelope, backupPassword)
        }.recoverCatching { error ->
            throw wrapUnlockFailure(error)
        }
    }

    override fun exportPlainJson(destination: String, snapshot: VaultSnapshot): Result<Unit> {
        return runCatching {
            writeAtomically(Path.of(destination), VaultJson.encodeToString(snapshot.toPlaintextExport()))
        }
    }

    override fun importPlainJson(source: String): Result<VaultSnapshot> {
        return runCatching {
            val text = Path.of(source).readText()
            val json = Json { ignoreUnknownKeys = true }
            val plaintext = runCatching { json.decodeFromString<PlaintextExport>(text) }.getOrNull()
            if (plaintext != null && (plaintext.format == PlaintextExport.PLAINTEXT_FORMAT || plaintext.plaintext)) {
                return@runCatching VaultSnapshot(
                    credentials = plaintext.credentials.map {
                        Credential(it.id, it.title, it.host, it.username, it.password)
                    },
                )
            }
            json.decodeFromString<VaultPayload>(text).toSnapshot()
        }
    }

    private fun sealSnapshot(
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
        format: String,
        reuseCachedKdf: Boolean,
    ): VaultEnvelope {
        val empty = emptyMasterPassword || masterPassword.isEmpty()
        require(empty == masterPassword.isEmpty()) { "空主密码标记与输入不一致" }

        val params: KdfParams
        val salt: ByteArray
        if (reuseCachedKdf && cachedSalt != null && cachedKdfParams != null) {
            require(cachedEmptyMasterPassword == empty) { "不能在未更换保险库的情况下切换空主密码路径" }
            params = cachedKdfParams!!
            salt = cachedSalt!!
        } else {
            params = createKdfParams
            salt = crypto.newSalt()
        }
        params.validate().getOrThrow()

        val key = crypto.deriveKey(masterPassword, salt, params, empty).getOrThrow()
        try {
            val aad = aadFor(empty, kdfPathFor(empty), params, salt)
            val plaintext = VaultJson.encodeToString(snapshot.toPayload()).toByteArray(Charsets.UTF_8)
            val sealed = crypto.encrypt(plaintext, key, aad).getOrThrow()
            plaintext.fill(0)
            return VaultEnvelope(
                format = format,
                emptyMasterPassword = empty,
                kdfPath = kdfPathFor(empty),
                kdf = params.toRecord(salt),
                nonce = encodeBase64(sealed.nonce),
                ciphertext = encodeBase64(sealed.ciphertext),
            )
        } finally {
            key.fill(0)
        }
    }

    private fun decryptEnvelope(envelope: VaultEnvelope, masterPassword: String): VaultSnapshot {
        // 空/非空路径的 KDF 与 AAD 不同；先对齐标记，避免走错派生再报含糊的解密失败。
        if (envelope.emptyMasterPassword != masterPassword.isEmpty()) {
            throw VaultUnlockException("无法解锁：主密码不正确或保险库已损坏")
        }
        val params = envelope.kdf.toParams()
        val salt = decodeBase64(envelope.kdf.salt)
        val key = crypto.deriveKey(
            masterPassword = masterPassword,
            salt = salt,
            params = params,
            emptyMasterPassword = envelope.emptyMasterPassword,
        ).getOrThrow()
        try {
            val aad = aadFor(envelope.emptyMasterPassword, envelope.kdfPath, params, salt)
            val sealed = SealedPayload(
                nonce = decodeBase64(envelope.nonce),
                ciphertext = decodeBase64(envelope.ciphertext),
            )
            val plaintext = crypto.decrypt(sealed, key, aad).getOrThrow()
            try {
                return VaultJson.decodeFromString<VaultPayload>(plaintext.toString(Charsets.UTF_8)).toSnapshot()
            } finally {
                plaintext.fill(0)
            }
        } finally {
            key.fill(0)
        }
    }

    private fun readEnvelope(path: Path): VaultEnvelope = decodeEnvelope(path.readText())

    private fun remember(envelope: VaultEnvelope) {
        cachedEmptyMasterPassword = envelope.emptyMasterPassword
        cachedKdfParams = envelope.kdf.toParams()
        cachedSalt = decodeBase64(envelope.kdf.salt)
    }

    private fun wrapUnlockFailure(error: Throwable): VaultUnlockException {
        if (error is VaultUnlockException) return error
        return VaultUnlockException("无法解锁：主密码不正确或保险库已损坏", error)
    }
}

internal fun writeAtomically(path: Path, content: String) {
    val parent = path.toAbsolutePath().parent
    if (parent != null) {
        Files.createDirectories(parent)
    }
    val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
    tmp.writeText(content)
    try {
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: Exception) {
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
    }
}

fun defaultJvmVaultStore(): JvmVaultStore = JvmVaultStore(JvmAppDirectories.defaultVaultFile())
