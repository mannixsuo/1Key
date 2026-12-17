package com.mmsuo.intranetpass.ipc

import com.mmsuo.intranetpass.vault.Credential
import com.mmsuo.intranetpass.vault.VaultSession
import com.mmsuo.intranetpass.vault.VaultSnapshot
import com.mmsuo.intranetpass.vault.VaultStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BridgeRpcHandlerTest {
    @Test
    fun pingReportsLockedAndUnlocked() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)

        session.lock()
        val locked = handler.handle(BridgeRequest(BridgeProtocol.TYPE_PING, "r1"))
        assertEquals(BridgeProtocol.TYPE_PONG, locked.type)
        assertEquals(false, locked.unlocked)
        assertEquals(true, locked.appRunning)

        session.unlock("pw").getOrThrow()
        val unlocked = handler.handle(BridgeRequest(BridgeProtocol.TYPE_GET_STATUS, "r2"))
        assertEquals(BridgeProtocol.TYPE_STATUS, unlocked.type)
        assertEquals(true, unlocked.unlocked)
        assertEquals(1, unlocked.whitelistCount)
    }

    @Test
    fun whitelistCheckUsesExactHostAndHidesListWhenLocked() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)

        val allowed = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_CHECK_WHITELIST, "w1", host = "https://Portal.Intranet.Local:8443"),
        )
        assertEquals(true, allowed.allowed)
        assertEquals("portal.intranet.local", allowed.normalizedHost)

        val subdomain = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_CHECK_WHITELIST, "w2", host = "app.portal.intranet.local"),
        )
        assertEquals(false, subdomain.allowed)

        session.lock()
        val locked = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_CHECK_WHITELIST, "w3", host = "portal.intranet.local"),
        )
        assertEquals(false, locked.unlocked)
        assertEquals(false, locked.allowed)
    }

    @Test
    fun lookupRequiresUnlockAndWhitelist() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)

        val match = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c1", host = "portal.intranet.local"),
        )
        assertEquals(BridgeProtocol.TYPE_CREDENTIALS, match.type)
        assertEquals(true, match.allowed)
        assertEquals("alice", match.credentials?.single()?.username)
        assertEquals("s3cret-value", match.credentials?.single()?.password)

        val blocked = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c2", host = "other.intranet.local"),
        )
        assertEquals(true, blocked.ok)
        assertEquals(false, blocked.allowed)
        assertTrue(blocked.credentials.isNullOrEmpty())
        assertFalse(BridgeJson.encodeResponse(blocked).contains("s3cret-value"))

        val subdomain = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c3", host = "app.portal.intranet.local"),
        )
        assertEquals(false, subdomain.allowed)
        assertTrue(subdomain.credentials.isNullOrEmpty())

        session.lock()
        val locked = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c4", host = "portal.intranet.local"),
        )
        assertEquals(BridgeProtocol.TYPE_ERROR, locked.type)
        assertEquals(BridgeProtocol.CODE_LOCKED, locked.code)
        assertNull(locked.credentials)
        assertFalse(BridgeJson.encodeResponse(locked).contains("s3cret-value"))
    }

    @Test
    fun lookupDoesNotReturnCredentialsSavedOffWhitelist() {
        val session = unlockedSession()
        session.upsertCredential(
            Credential(
                id = "cred-2",
                title = "旁路",
                host = "secret.intranet.local",
                username = "bob",
                password = "off-list-secret",
            ),
        ).getOrThrow()
        val handler = BridgeRpcHandler(session)
        val response = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c5", host = "secret.intranet.local"),
        )
        assertEquals(false, response.allowed)
        assertTrue(response.credentials.isNullOrEmpty())
        assertFalse(BridgeJson.encodeResponse(response).contains("off-list-secret"))
    }

    private fun unlockedSession(): VaultSession {
        val session = VaultSession(MemoryVaultStore())
        session.unlock("pw").getOrThrow()
        session.addWhitelistHost("portal.intranet.local").getOrThrow()
        session.upsertCredential(
            Credential(
                id = "cred-1",
                title = "门户",
                host = "portal.intranet.local",
                username = "alice",
                password = "s3cret-value",
            ),
        ).getOrThrow()
        return session
    }
}

private class MemoryVaultStore : VaultStore {
    private var snapshot: VaultSnapshot? = null
    private var password: String? = null

    override fun exists(): Boolean = snapshot != null

    override fun usesEmptyMasterPassword(): Boolean? = password?.isEmpty()

    override fun locationDescription(): String = "memory"

    override fun open(masterPassword: String): Result<VaultSnapshot> {
        val current = snapshot ?: return Result.failure(IllegalStateException("missing"))
        if (password != masterPassword) return Result.failure(IllegalStateException("bad password"))
        return Result.success(current)
    }

    override fun save(
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
    ): Result<Unit> {
        this.snapshot = snapshot
        this.password = masterPassword
        return Result.success(Unit)
    }

    override fun exportEncryptedBackup(
        destination: String,
        snapshot: VaultSnapshot,
        masterPassword: String,
        emptyMasterPassword: Boolean,
    ): Result<Unit> = Result.success(Unit)

    override fun importEncryptedBackup(source: String, backupPassword: String): Result<VaultSnapshot> =
        Result.failure(UnsupportedOperationException())

    override fun exportPlainJson(destination: String, snapshot: VaultSnapshot): Result<Unit> = Result.success(Unit)

    override fun importPlainJson(source: String): Result<VaultSnapshot> =
        Result.failure(UnsupportedOperationException())
}
