package security

import kotlinx.coroutines.runBlocking
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for the in memory revocation store used as a reference behavior */

class SessionRevocationStoreTest {
    private val store = InMemorySessionRevocationStore()

    @Test
    fun `revoked session is refused and others are not`() = runBlocking {
        store.revoke(1, Duration.ofMinutes(15))
        assertTrue(store.isRevoked(1))
        assertFalse(store.isRevoked(2))
    }

    @Test
    fun `revocation disappears after its lifetime`() = runBlocking {
        store.revoke(1, Duration.ofSeconds(-1))
        assertFalse(store.isRevoked(1))
    }

    @Test
    fun `revoking twice is harmless`() = runBlocking {
        store.revoke(1, Duration.ofMinutes(1))
        store.revoke(1, Duration.ofMinutes(1))
        assertTrue(store.isRevoked(1))
    }
}
