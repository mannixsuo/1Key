package com.mmsuo.intranetpass.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AesGcmVaultCryptoTest {
    private val crypto = AesGcmVaultCrypto()
    private val params = KdfParams.test

    @Test
    fun argon2idIsDeterministicForSamePasswordAndSalt() {
        val salt = crypto.newSalt()
        val first = crypto.deriveKey("master-secret", salt, params, emptyMasterPassword = false).getOrThrow()
        val second = crypto.deriveKey("master-secret", salt, params, emptyMasterPassword = false).getOrThrow()
        assertContentEquals(first, second)
        assertTrue(first.size == KdfParams.KEY_LENGTH_BYTES)
    }

    @Test
    fun differentPasswordsProduceDifferentKeys() {
        val salt = crypto.newSalt()
        val first = crypto.deriveKey("alpha", salt, params, emptyMasterPassword = false).getOrThrow()
        val second = crypto.deriveKey("beta", salt, params, emptyMasterPassword = false).getOrThrow()
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun emptyMasterPasswordUsesDedicatedPath() {
        val salt = crypto.newSalt()
        val emptyPath = crypto.deriveKey("", salt, params, emptyMasterPassword = true).getOrThrow()
        val passwordPathEmptyString = crypto.deriveKey("", salt, params, emptyMasterPassword = false)
        assertTrue(passwordPathEmptyString.isFailure)

        val dedicatedAgain = crypto.deriveKey("", salt, params, emptyMasterPassword = true).getOrThrow()
        assertContentEquals(emptyPath, dedicatedAgain)

        val nonEmptyRejected = crypto.deriveKey("not-empty", salt, params, emptyMasterPassword = true)
        assertTrue(nonEmptyRejected.isFailure)
    }

    @Test
    fun aesGcmRoundTripAndRejectsTamper() {
        val salt = crypto.newSalt()
        val key = crypto.deriveKey("master-secret", salt, params, emptyMasterPassword = false).getOrThrow()
        val aad = "vault-header".toByteArray()
        val plaintext = "credential-bytes".toByteArray()
        val sealed = crypto.encrypt(plaintext, key, aad).getOrThrow()
        val opened = crypto.decrypt(sealed, key, aad).getOrThrow()
        assertContentEquals(plaintext, opened)

        val tamperedBytes = sealed.ciphertext.copyOf()
        tamperedBytes[0] = (tamperedBytes[0].toInt() xor 0x01).toByte()
        val tampered = sealed.copy(ciphertext = tamperedBytes)
        assertTrue(crypto.decrypt(tampered, key, aad).isFailure)

        val otherKey = crypto.deriveKey("other-secret", salt, params, emptyMasterPassword = false).getOrThrow()
        assertTrue(crypto.decrypt(sealed, otherKey, aad).isFailure)
        assertTrue(crypto.decrypt(sealed, key, "other-aad".toByteArray()).isFailure)
    }
}
