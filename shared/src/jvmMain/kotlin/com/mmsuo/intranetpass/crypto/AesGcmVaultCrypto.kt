package com.mmsuo.intranetpass.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class AesGcmVaultCrypto(
    private val random: SecureRandom = SecureRandom(),
) : VaultCrypto {
    override fun newSalt(): ByteArray = ByteArray(KdfParams.SALT_LENGTH_BYTES).also(random::nextBytes)

    override fun deriveKey(
        masterPassword: String,
        salt: ByteArray,
        params: KdfParams,
        emptyMasterPassword: Boolean,
    ): Result<ByteArray> {
        return runCatching {
            params.validate().getOrThrow()
            require(salt.size == KdfParams.SALT_LENGTH_BYTES) { "Salt must be ${KdfParams.SALT_LENGTH_BYTES} bytes" }
            if (emptyMasterPassword) {
                require(masterPassword.isEmpty()) { "Empty master password path requires an empty password" }
            } else {
                require(masterPassword.isNotEmpty()) { "Password KDF path requires a non-empty master password" }
            }

            val input = if (emptyMasterPassword) {
                EmptyMasterPasswordKdf.DOMAIN.toCharArray()
            } else {
                masterPassword.toCharArray()
            }
            try {
                argon2id(input, salt, params)
            } finally {
                input.fill('\u0000')
            }
        }
    }

    override fun encrypt(plaintext: ByteArray, key: ByteArray, aad: ByteArray): Result<SealedPayload> {
        return runCatching {
            require(key.size == KdfParams.KEY_LENGTH_BYTES) { "AES-256 key must be ${KdfParams.KEY_LENGTH_BYTES} bytes" }
            val nonce = ByteArray(NONCE_LENGTH_BYTES).also(random::nextBytes)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LENGTH_BITS, nonce))
            cipher.updateAAD(aad)
            SealedPayload(nonce = nonce, ciphertext = cipher.doFinal(plaintext))
        }
    }

    override fun decrypt(payload: SealedPayload, key: ByteArray, aad: ByteArray): Result<ByteArray> {
        return runCatching {
            require(key.size == KdfParams.KEY_LENGTH_BYTES) { "AES-256 key must be ${KdfParams.KEY_LENGTH_BYTES} bytes" }
            require(payload.nonce.size == NONCE_LENGTH_BYTES) { "AES-GCM nonce must be $NONCE_LENGTH_BYTES bytes" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LENGTH_BITS, payload.nonce))
            cipher.updateAAD(aad)
            cipher.doFinal(payload.ciphertext)
        }
    }

    private fun argon2id(password: CharArray, salt: ByteArray, params: KdfParams): ByteArray {
        val argon2 = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt)
            .withMemoryAsKB(params.memoryKiB)
            .withIterations(params.iterations)
            .withParallelism(params.parallelism)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(argon2)
        val out = ByteArray(params.hashLengthBytes)
        generator.generateBytes(password, out)
        return out
    }

    companion object {
        const val NONCE_LENGTH_BYTES = 12
        const val TAG_LENGTH_BITS = 128
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
