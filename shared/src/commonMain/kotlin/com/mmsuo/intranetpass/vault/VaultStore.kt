package com.mmsuo.intranetpass.vault

/**
 * On-disk vault persistence. Implementations encrypt at rest and never write
 * plaintext credentials unless the caller explicitly exports JSON.
 */
interface VaultStore {
    fun exists(): Boolean

    fun usesEmptyMasterPassword(): Boolean?

    fun locationDescription(): String

    fun open(masterPassword: String): Result<VaultSnapshot>

    fun save(
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
    ): Result<Unit>

    fun exportEncryptedBackup(
        destination: String,
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
    ): Result<Unit>

    fun importEncryptedBackup(source: String, backupPassword: String): Result<VaultSnapshot>

    fun exportPlainJson(destination: String, snapshot: VaultSnapshot): Result<Unit>

    fun importPlainJson(source: String): Result<VaultSnapshot>
}
