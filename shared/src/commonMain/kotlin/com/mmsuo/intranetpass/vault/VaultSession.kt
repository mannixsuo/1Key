package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.whitelist.HostMatcher

/**
 * 解锁后的保险库会话 / Unlocked vault session.
 *
 * 变更经 [VaultStore] 落盘，下次解锁仍可见。公开方法均 synchronized，供桌面 UI 与
 * 本机 IPC 桥安全共享同一会话。
 *
 * Mutations persist through [VaultStore]. Synchronized for UI + IPC bridge sharing.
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

    /**
     * 解锁或首次创建。已有文件则 [VaultStore.open]；否则用给定主密码写出空快照。
     * 空主密码合法但弱保护 —— UI 层会二次确认。主密码仅留在内存，lock 时清零。
     *
     * Unlock existing vault or create an empty one. Empty master password is allowed
     * (UI confirms). Password stays in memory until [lock].
     */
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

    /** 清除内存中的主密码与凭据；磁盘密文文件保留。 */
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
     * 扩展填充门禁查询 / Fill-gate lookup for the extension bridge.
     *
     * 锁定失败；[HostMatcher.normalize] 后与存储站点**精确**匹配。无法规范化的 host
     * 返回 allowed=false 且无凭据（与「合法 host 但无匹配」区分）。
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
