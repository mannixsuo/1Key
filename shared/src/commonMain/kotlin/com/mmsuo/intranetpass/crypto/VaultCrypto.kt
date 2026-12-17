package com.mmsuo.intranetpass.crypto

/**
 * Vault encryption boundary.
 * AES-GCM + Argon2id (including the empty master-password path) is a later milestone.
 */
interface VaultCrypto {
    fun deriveKey(masterPassword: String): Result<ByteArray>

    fun encrypt(plaintext: ByteArray, key: ByteArray): Result<ByteArray>

    fun decrypt(ciphertext: ByteArray, key: ByteArray): Result<ByteArray>
}
