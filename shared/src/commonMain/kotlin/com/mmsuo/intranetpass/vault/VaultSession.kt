package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.whitelist.HostMatcher

/**
 * Unlocked vault session. Mutations persist through [VaultStore] so credentials
 * survive process restart after the next unlock.
 *
 * Public methods are synchronized so the desktop UI and the local IPC bridge
 * can share one session safely.
 */
class VaultSession(
    private val store: VaultStore,
) {
    private val lock = Any()

    var isUnlocked: Boolean = false
        private set

    var usedEmptyMasterPassword: Boolean = false
        private set

    private var masterPassword: String? = null
    private val credentials = mutableListOf<Credential>()

    fun vaultExists(): Boolean = synchronized(lock) { store.exists() }

    fun vaultLocation(): String = store.locationDescription()

    fun vaultUsesEmptyMasterPassword(): Boolean? = synchronized(lock) { store.usesEmptyMasterPassword() }

    fun unlock(masterPassword: String): Result<Unit> = synchronized(lock) {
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

    fun lock() = synchronized(lock) {
        isUnlocked = false
        usedEmptyMasterPassword = false
        masterPassword = null
        credentials.clear()
    }

    fun listCredentials(): List<Credential> = synchronized(lock) {
        requireUnlocked()
        credentials.toList()
    }

    fun upsertCredential(credential: Credential): Result<Unit> = synchronized(lock) {
        requireUnlocked()
        val previous = credentials.toList()
        val index = credentials.indexOfFirst { it.id == credential.id }
        if (index >= 0) {
            credentials[index] = credential
        } else {
            credentials.add(credential)
        }
        persistOrRollback { restoreCredentials(previous) }
    }

    fun deleteCredential(id: String): Result<Unit> = synchronized(lock) {
        requireUnlocked()
        val previous = credentials.toList()
        credentials.removeAll { it.id == id }
        persistOrRollback { restoreCredentials(previous) }
    }

    /**
     * Fill-gate lookup for the extension bridge.
     * Locked vaults fail. Matching is exact after [HostMatcher.normalize]
     * against each credential's stored site/host. Invalid hosts return no credentials.
     */
    fun lookupCredentialsForHost(rawHost: String): Result<HostCredentialLookup> = synchronized(lock) {
        if (!isUnlocked) {
            return Result.failure(IllegalStateException("Vault is locked"))
        }
        val host = HostMatcher.normalize(rawHost)
            ?: return Result.success(
                HostCredentialLookup(host = rawHost, allowed = false, credentials = emptyList()),
            )
        val matches = credentials.filter { HostMatcher.normalize(it.host) == host }
        Result.success(HostCredentialLookup(host = host, allowed = true, credentials = matches))
    }

    fun exportEncryptedBackup(destination: String): Result<Unit> = synchronized(lock) {
        requireUnlocked()
        store.exportEncryptedBackup(
            destination = destination,
            snapshot = snapshot(),
            masterPassword = requirePassword(),
            emptyMasterPassword = usedEmptyMasterPassword,
        )
    }

    fun importEncryptedBackup(source: String, backupPassword: String? = null): Result<Unit> = synchronized(lock) {
        requireUnlocked()
        val password = backupPassword ?: requirePassword()
        store.importEncryptedBackup(source, password).mapCatching { imported ->
            replaceAndPersist(imported).getOrThrow()
        }
    }

    fun exportPlainJson(destination: String): Result<Unit> = synchronized(lock) {
        requireUnlocked()
        store.exportPlainJson(destination, snapshot())
    }

    fun importPlainJson(source: String): Result<Unit> = synchronized(lock) {
        requireUnlocked()
        store.importPlainJson(source).mapCatching { imported ->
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
    )

    private fun load(snapshot: VaultSnapshot) {
        restoreCredentials(snapshot.credentials)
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
