package com.mmsuo.intranetpass.crypto

/**
 * Skeleton stand-in so the UI can unlock without writing secrets to disk.
 * This is not encryption and must not be used for a real vault.
 */
class SkeletonVaultCrypto : VaultCrypto {
    override fun deriveKey(masterPassword: String): Result<ByteArray> {
        // Empty master password is a supported unlock path; real KDF comes later.
        return Result.success(ByteArray(0))
    }

    override fun encrypt(plaintext: ByteArray, key: ByteArray): Result<ByteArray> {
        return Result.failure(UnsupportedOperationException("Vault encryption is not implemented yet"))
    }

    override fun decrypt(ciphertext: ByteArray, key: ByteArray): Result<ByteArray> {
        return Result.failure(UnsupportedOperationException("Vault decryption is not implemented yet"))
    }
}
