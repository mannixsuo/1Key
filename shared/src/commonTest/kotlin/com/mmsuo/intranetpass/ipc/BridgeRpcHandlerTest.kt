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
    }

    @Test
    fun lookupRequiresUnlockAndExactHostMatch() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)

        val match = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c1", host = "portal.intranet.local"),
        )
        assertEquals(BridgeProtocol.TYPE_CREDENTIALS, match.type)
        assertEquals(true, match.allowed)
        assertEquals("alice", match.credentials?.single()?.username)
        assertEquals("s3cret-value", match.credentials?.single()?.password)

        val noMatch = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c2", host = "other.intranet.local"),
        )
        assertEquals(true, noMatch.ok)
        assertEquals(true, noMatch.allowed)
        assertTrue(noMatch.credentials.isNullOrEmpty())
        assertFalse(BridgeJson.encodeResponse(noMatch).contains("s3cret-value"))

        val subdomain = handler.handle(
            BridgeRequest(BridgeProtocol.TYPE_LOOKUP_CREDENTIALS, "c3", host = "app.portal.intranet.local"),
        )
        assertEquals(true, subdomain.allowed)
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
    fun lookupReturnsCredentialsForAnyStoredHost() {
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
        assertEquals(true, response.allowed)
        assertEquals("bob", response.credentials?.single()?.username)
        assertEquals("off-list-secret", response.credentials?.single()?.password)
    }

    @Test
    fun checkWhitelistIsRejected() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)
        val response = handler.handle(
            BridgeRequest("checkWhitelist", "w1", host = "portal.intranet.local"),
        )
        assertEquals(BridgeProtocol.TYPE_ERROR, response.type)
        assertEquals(BridgeProtocol.CODE_INVALID_REQUEST, response.code)
    }

    @Test
    fun addUpdateDeleteRequireUnlockAndNormalizeHost() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)

        session.lock()
        val lockedAdd = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_ADD_CREDENTIAL,
                requestId = "a0",
                host = "https://New.Intranet.Local:8443/login",
                title = "新站",
                username = "carol",
                password = "new-secret",
            ),
        )
        assertEquals(BridgeProtocol.TYPE_ERROR, lockedAdd.type)
        assertEquals(BridgeProtocol.CODE_LOCKED, lockedAdd.code)
        assertNull(lockedAdd.credential)
        assertNull(lockedAdd.credentials)
        assertFalse(BridgeJson.encodeResponse(lockedAdd).contains("new-secret"))

        session.unlock("pw").getOrThrow()
        val added = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_ADD_CREDENTIAL,
                requestId = "a1",
                host = "https://New.Intranet.Local:8443/login",
                title = "新站",
                username = "carol",
                password = "new-secret",
            ),
        )
        assertEquals(BridgeProtocol.TYPE_CREDENTIAL_SAVED, added.type)
        assertEquals("new.intranet.local:8443", added.normalizedHost)
        assertEquals("carol", added.credential?.username)
        assertEquals("new-secret", added.credential?.password)
        val newId = added.credential!!.id

        val updated = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_UPDATE_CREDENTIAL,
                requestId = "u1",
                id = newId,
                host = "new.intranet.local",
                title = "新站改",
                username = "carol2",
                password = "updated-secret",
            ),
        )
        assertEquals(BridgeProtocol.TYPE_CREDENTIAL_SAVED, updated.type)
        assertEquals("carol2", updated.credential?.username)
        assertEquals("updated-secret", updated.credential?.password)
        assertEquals("新站改", updated.credential?.title)

        val deleted = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_DELETE_CREDENTIAL,
                requestId = "d1",
                id = newId,
            ),
        )
        assertEquals(BridgeProtocol.TYPE_CREDENTIAL_DELETED, deleted.type)
        assertTrue(deleted.ok)
        assertNull(deleted.credential)

        val missing = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_DELETE_CREDENTIAL,
                requestId = "d2",
                id = newId,
            ),
        )
        assertEquals(BridgeProtocol.CODE_NOT_FOUND, missing.code)

        session.lock()
        val lockedDelete = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_DELETE_CREDENTIAL,
                requestId = "d3",
                id = "cred-1",
            ),
        )
        assertEquals(BridgeProtocol.CODE_LOCKED, lockedDelete.code)
        assertFalse(BridgeJson.encodeResponse(lockedDelete).contains("s3cret-value"))
    }

    @Test
    fun addRejectsInvalidHost() {
        val session = unlockedSession()
        val handler = BridgeRpcHandler(session)
        val response = handler.handle(
            BridgeRequest(
                type = BridgeProtocol.TYPE_ADD_CREDENTIAL,
                requestId = "bad",
                host = "*.intranet.local",
                username = "x",
                password = "y",
            ),
        )
        assertEquals(BridgeProtocol.CODE_INVALID_HOST, response.code)
    }

    private fun unlockedSession(): VaultSession {
        val session = VaultSession(MemoryVaultStore())
        session.unlock("pw").getOrThrow()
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
