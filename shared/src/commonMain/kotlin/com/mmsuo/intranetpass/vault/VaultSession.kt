package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.whitelist.DomainWhitelist

/**
 * Unlocked vault session. Mutations persist through [VaultStore] so credentials
 * survive process restart after the next unlock.
 */
class VaultSession(
    private val store: VaultStore,
) {
    var isUnlocked: Boolean = false
        private set

    var usedEmptyMasterPassword: Boolean = false
        private set

    private var masterPassword: String? = null
    private val credentials = mutableListOf<Credential>()
    private val whitelist = DomainWhitelist()

    fun vaultExists(): Boolean = store.exists()

    fun vaultLocation(): String = store.locationDescription()

    fun vaultUsesEmptyMasterPassword(): Boolean? = store.usesEmptyMasterPassword()

    fun unlock(masterPassword: String): Result<Unit> {
        return runCatching {
            val snapshot = if (store.exists()) {
                store.open(masterPassword).getOrThrow()
            } else {
                val empty = masterPassword.isEmpty()
                store.save(VaultSnapshot(), masterPassword, empty).getOrThrow()
                VaultSnapshot()
            }
            load(snapshot)
            this.masterPassword = masterPassword
            isUnlocked = true
            usedEmptyMasterPassword = masterPassword.isEmpty()
        }
    }

    fun lock() {
        isUnlocked = false
        usedEmptyMasterPassword = false
        masterPassword = null
        credentials.clear()
        whitelist.replaceAll(emptyList())
    }

    fun listCredentials(): List<Credential> {
        requireUnlocked()
        return credentials.toList()
    }

    fun upsertCredential(credential: Credential): Result<Unit> {
        requireUnlocked()
        val previous = credentials.toList()
        val index = credentials.indexOfFirst { it.id == credential.id }
        if (index >= 0) {
            credentials[index] = credential
        } else {
            credentials.add(credential)
        }
        return persistOrRollback { restoreCredentials(previous) }
    }

    fun deleteCredential(id: String): Result<Unit> {
        requireUnlocked()
        val previous = credentials.toList()
        credentials.removeAll { it.id == id }
        return persistOrRollback { restoreCredentials(previous) }
    }

    fun whitelistHosts(): List<String> {
        requireUnlocked()
        return whitelist.hosts()
    }

    fun addWhitelistHost(rawHost: String): Result<String> {
        requireUnlocked()
        val previous = whitelist.hosts()
        val added = whitelist.add(rawHost)
        if (added.isFailure) return added
        return persistOrRollback { whitelist.replaceAll(previous) }.map { added.getOrThrow() }
    }

    fun removeWhitelistHost(host: String): Result<Unit> {
        requireUnlocked()
        val previous = whitelist.hosts()
        whitelist.remove(host)
        return persistOrRollback { whitelist.replaceAll(previous) }
    }

    fun isHostWhitelisted(host: String): Boolean {
        requireUnlocked()
        return whitelist.matches(host)
    }

    fun exportEncryptedBackup(destination: String): Result<Unit> {
        requireUnlocked()
        return store.exportEncryptedBackup(
            destination = destination,
            snapshot = snapshot(),
            masterPassword = requirePassword(),
            emptyMasterPassword = usedEmptyMasterPassword,
        )
    }

    fun importEncryptedBackup(source: String, backupPassword: String? = null): Result<Unit> {
        requireUnlocked()
        val password = backupPassword ?: requirePassword()
        return store.importEncryptedBackup(source, password).mapCatching { imported ->
            replaceAndPersist(imported).getOrThrow()
        }
    }

    fun exportPlainJson(destination: String): Result<Unit> {
        requireUnlocked()
        return store.exportPlainJson(destination, snapshot())
    }

    fun importPlainJson(source: String): Result<Unit> {
        requireUnlocked()
        return store.importPlainJson(source).mapCatching { imported ->
            replaceAndPersist(imported).getOrThrow()
        }
    }

    private fun replaceAndPersist(next: VaultSnapshot): Result<Unit> {
        val previous = snapshot()
        load(next)
        return persistOrRollback { load(previous) }
    }

    private fun persistOrRollback(rollback: () -> Unit): Result<Unit> {
        val result = persist()
        if (result.isFailure) {
            rollback()
        }
        return result
    }

    private fun persist(): Result<Unit> {
        return store.save(
            snapshot = snapshot(),
            masterPassword = requirePassword(),
            emptyMasterPassword = usedEmptyMasterPassword,
        )
    }

    private fun snapshot(): VaultSnapshot = VaultSnapshot(
        credentials = credentials.toList(),
        whitelist = whitelist.hosts(),
    )

    private fun load(snapshot: VaultSnapshot) {
        restoreCredentials(snapshot.credentials)
        whitelist.replaceAll(snapshot.whitelist)
    }

    private fun restoreCredentials(next: List<Credential>) {
        credentials.clear()
        credentials.addAll(next)
    }

    private fun requirePassword(): String {
        return masterPassword ?: error("Vault is locked")
    }

    private fun requireUnlocked() {
        check(isUnlocked) { "Vault is locked" }
    }
}
