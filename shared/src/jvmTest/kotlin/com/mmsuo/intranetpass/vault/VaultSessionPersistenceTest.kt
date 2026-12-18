package com.mmsuo.intranetpass.vault

import com.mmsuo.intranetpass.crypto.KdfParams
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultSessionPersistenceTest {
    @Test
    fun credentialsSurviveLockAndRestart() {
        val vaultFile = tempVaultFile()
        val first = session(vaultFile)
        first.unlock("correct horse").getOrThrow()
        first.upsertCredential(sampleCredential()).getOrThrow()
        first.lock()
        assertFalse(first.isUnlocked)
        assertTrue(runCatching { first.listCredentials() }.isFailure)

        val restarted = session(vaultFile)
        restarted.unlock("correct horse").getOrThrow()
        assertEquals(listOf(sampleCredential()), restarted.listCredentials())
    }

    @Test
    fun wrongPasswordDoesNotUnlock() {
        val vaultFile = tempVaultFile()
        val session = session(vaultFile)
        session.unlock("correct horse").getOrThrow()
        session.upsertCredential(sampleCredential()).getOrThrow()
        session.lock()

        val restarted = session(vaultFile)
        assertTrue(restarted.unlock("wrong horse").isFailure)
        assertFalse(restarted.isUnlocked)
    }

    @Test
    fun emptyMasterPasswordRoundTripUsesDedicatedPath() {
        val vaultFile = tempVaultFile()
        val session = session(vaultFile)
        session.unlock("").getOrThrow()
        assertTrue(session.usedEmptyMasterPassword)
        session.upsertCredential(sampleCredential()).getOrThrow()
        session.lock()

        val header = vaultFile.readText()
        assertTrue(header.contains("\"emptyMasterPassword\": true"))
        assertTrue(header.contains("\"kdfPath\": \"empty-master-v1\""))
        assertFalse(header.contains(sampleCredential().password))

        val restarted = session(vaultFile)
        assertTrue(restarted.unlock("not-empty").isFailure)
        restarted.unlock("").getOrThrow()
        assertEquals(sampleCredential().username, restarted.listCredentials().single().username)
    }

    @Test
    fun encryptedBackupRoundTripsAfterUnlock() {
        val sourceFile = tempVaultFile()
        val source = session(sourceFile)
        source.unlock("backup-pass").getOrThrow()
        source.upsertCredential(sampleCredential()).getOrThrow()

        val backup = Files.createTempFile("intranet-pass", ".ipbak")
        source.exportEncryptedBackup(backup.toString()).getOrThrow()
        val backupText = backup.readText()
        assertTrue(backupText.contains("intranetpass.backup"))
        assertFalse(backupText.contains(sampleCredential().password))

        val destFile = tempVaultFile()
        val dest = session(destFile)
        dest.unlock("other-pass").getOrThrow()
        assertTrue(dest.importEncryptedBackup(backup.toString()).isFailure)
        dest.importEncryptedBackup(backup.toString(), backupPassword = "backup-pass").getOrThrow()
        dest.lock()

        val restored = session(destFile)
        restored.unlock("other-pass").getOrThrow()
        assertEquals(sampleCredential(), restored.listCredentials().single())
    }

    @Test
    fun plaintextJsonRoundTripsAfterUnlock() {
        val sourceFile = tempVaultFile()
        val source = session(sourceFile)
        source.unlock("json-pass").getOrThrow()
        source.upsertCredential(sampleCredential()).getOrThrow()

        val json = Files.createTempFile("intranet-pass-plaintext", ".json")
        source.exportPlainJson(json.toString()).getOrThrow()
        val jsonText = json.readText()
        assertTrue(jsonText.contains("\"plaintext\": true"))
        assertTrue(jsonText.contains("明文"))
        assertTrue(jsonText.contains(sampleCredential().password))

        val destFile = tempVaultFile()
        val dest = session(destFile)
        dest.unlock("json-pass").getOrThrow()
        dest.importPlainJson(json.toString()).getOrThrow()
        dest.lock()

        val restored = session(destFile)
        restored.unlock("json-pass").getOrThrow()
        assertEquals(sampleCredential(), restored.listCredentials().single())
        assertFalse(destFile.readText().contains(sampleCredential().password))
    }

    @Test
    fun legacyWhitelistFieldIsIgnoredOnOpen() {
        val vaultFile = tempVaultFile()
        val first = session(vaultFile)
        first.unlock("legacy-pass").getOrThrow()
        first.upsertCredential(sampleCredential()).getOrThrow()
        first.lock()

        val restarted = session(vaultFile)
        restarted.unlock("legacy-pass").getOrThrow()
        assertEquals(listOf(sampleCredential()), restarted.listCredentials())
        val lookup = restarted.lookupCredentialsForHost("portal.intranet.local").getOrThrow()
        assertTrue(lookup.allowed)
        assertEquals("alice", lookup.credentials.single().username)
    }

    @Test
    fun linuxDefaultVaultPathUsesXdgOrHomeShare() {
        val xdg = JvmAppDirectories.defaultDataDir(
            osName = "Linux",
            env = { name -> if (name == "XDG_DATA_HOME") "/tmp/xdg-data" else null },
            userHome = "/home/tester",
        )
        assertEquals("/tmp/xdg-data/intranet-password-autofill", xdg.toString())

        val home = JvmAppDirectories.defaultDataDir(
            osName = "Linux",
            env = { null },
            userHome = "/home/tester",
        )
        assertEquals("/home/tester/.local/share/intranet-password-autofill", home.toString())
    }

    private fun session(vaultFile: java.nio.file.Path): VaultSession {
        return VaultSession(JvmVaultStore(vaultFile, createKdfParams = KdfParams.test))
    }

    private fun tempVaultFile(): java.nio.file.Path {
        return Files.createTempDirectory("intranet-pass-vault").resolve(JvmAppDirectories.VAULT_FILE_NAME)
    }

    private fun sampleCredential(): Credential = Credential(
        id = "cred-1",
        title = "门户",
        host = "portal.intranet.local",
        username = "alice",
        password = "s3cret-value",
    )
}
