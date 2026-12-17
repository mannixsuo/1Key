package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.crypto.VaultCrypto
import com.mmsuo.intranetpass.whitelist.DomainWhitelist

/**
 * In-memory vault session for the desktop UI.
 * Encrypted on-disk storage will replace this after the crypto work lands.
 */
class VaultSession(
    private val crypto: VaultCrypto,
) {
    var isUnlocked: Boolean = false
        private set

    var usedEmptyMasterPassword: Boolean = false
        private set

    private val credentials = mutableListOf<Credential>()
    private val whitelist = DomainWhitelist()

    fun unlock(masterPassword: String): Result<Unit> {
        return crypto.deriveKey(masterPassword).map {
            isUnlocked = true
            usedEmptyMasterPassword = masterPassword.isEmpty()
        }
    }

    fun lock() {
        isUnlocked = false
        usedEmptyMasterPassword = false
        credentials.clear()
        whitelist.replaceAll(emptyList())
    }

    fun listCredentials(): List<Credential> {
        requireUnlocked()
        return credentials.toList()
    }

    fun upsertCredential(credential: Credential) {
        requireUnlocked()
        val index = credentials.indexOfFirst { it.id == credential.id }
        if (index >= 0) {
            credentials[index] = credential
        } else {
            credentials.add(credential)
        }
    }

    fun deleteCredential(id: String) {
        requireUnlocked()
        credentials.removeAll { it.id == id }
    }

    fun whitelistHosts(): List<String> {
        requireUnlocked()
        return whitelist.hosts()
    }

    fun addWhitelistHost(rawHost: String): Result<String> {
        requireUnlocked()
        return whitelist.add(rawHost)
    }

    fun removeWhitelistHost(host: String) {
        requireUnlocked()
        whitelist.remove(host)
    }

    fun isHostWhitelisted(host: String): Boolean {
        requireUnlocked()
        return whitelist.matches(host)
    }

    private fun requireUnlocked() {
        check(isUnlocked) { "Vault is locked" }
    }
}
