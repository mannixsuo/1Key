package com.mmsuo.intranetpass.crypto

/**
 * Vault encryption boundary.
 *
 * Production desktop implementation:
 * - Non-empty master password: Argon2id (RFC 9106) with a per-vault salt
 * - Empty master password: dedicated public KDF input, still salted, not Argon2id("")
 * - Payload: AES-256-GCM with a random 12-byte nonce and 128-bit tag
 */
interface VaultCrypto {
    fun newSalt(): ByteArray

    fun deriveKey(
        masterPassword: String,
        salt: ByteArray,
        params: KdfParams,
        emptyMasterPassword: Boolean,
    ): Result<ByteArray>

    fun encrypt(plaintext: ByteArray, key: ByteArray, aad: ByteArray): Result<SealedPayload>

    fun decrypt(payload: SealedPayload, key: ByteArray, aad: ByteArray): Result<ByteArray>
}

data class KdfParams(
    val algorithm: String = ARGON2ID,
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    val hashLengthBytes: Int = KEY_LENGTH_BYTES,
) {
    fun validate(): Result<Unit> {
        if (algorithm != ARGON2ID) {
            return Result.failure(IllegalArgumentException("Unsupported KDF: $algorithm"))
        }
        if (memoryKiB < 8 * parallelism) {
            return Result.failure(IllegalArgumentException("Argon2id memory is too small"))
        }
        if (memoryKiB > MAX_MEMORY_KIB) {
            return Result.failure(IllegalArgumentException("Argon2id memory exceeds limit"))
        }
        if (iterations !in 1..MAX_ITERATIONS) {
            return Result.failure(IllegalArgumentException("Argon2id iterations out of range"))
        }
        if (parallelism !in 1..MAX_PARALLELISM) {
            return Result.failure(IllegalArgumentException("Argon2id parallelism out of range"))
        }
        if (hashLengthBytes != KEY_LENGTH_BYTES) {
            return Result.failure(IllegalArgumentException("Vault key must be $KEY_LENGTH_BYTES bytes"))
        }
        return Result.success(Unit)
    }

    companion object {
        const val ARGON2ID = "argon2id"
        const val KEY_LENGTH_BYTES = 32
        const val SALT_LENGTH_BYTES = 16
        const val MAX_MEMORY_KIB = 1_048_576
        const val MAX_ITERATIONS = 10
        const val MAX_PARALLELISM = 8

        /** OWASP-aligned Argon2id defaults for a desktop unlock. */
        val production = KdfParams(
            memoryKiB = 19_456,
            iterations = 2,
            parallelism = 1,
        )

        /** Fast parameters for unit tests only. */
        val test = KdfParams(
            memoryKiB = 32,
            iterations = 1,
            parallelism = 1,
        )
    }
}

data class SealedPayload(
    val nonce: ByteArray,
    val ciphertext: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SealedPayload) return false
        return nonce.contentEquals(other.nonce) && ciphertext.contentEquals(other.ciphertext)
    }

    override fun hashCode(): Int = 31 * nonce.contentHashCode() + ciphertext.contentHashCode()
}

object EmptyMasterPasswordKdf {
    /**
     * Dedicated empty-master-password input. This is a public constant, not a secret.
     * Anyone who can read the vault file can derive the same key, which is why the
     * unlock UI requires an explicit risk confirmation.
     */
    const val DOMAIN = "intranetpass.empty-master-password.v1"
    const val PATH = "empty-master-v1"
}

object PasswordMasterKdf {
    const val PATH = "argon2id-password"
}
