package security

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Tests for Argon2id password hashing */

class PasswordHasherTest {
    private val hasher = PasswordHasher()

    @Test
    fun `correct password is accepted and wrong one is refused`() = runBlocking {
        val hash = hasher.hash("correct horse battery staple")
        assertTrue(hasher.verify("correct horse battery staple", hash))
        assertFalse(hasher.verify("correct horse battery stapl", hash))
        assertFalse(hasher.verify("", hash))
    }

    @Test
    fun `hash uses argon2id and never contains the password`() = runBlocking {
        val hash = hasher.hash("my-secret-password")
        assertTrue(hash.startsWith("\$argon2id\$"))
        assertFalse(hash.contains("my-secret-password"))
    }

    @Test
    fun `same password gives different hashes because of the salt`() = runBlocking {
        assertNotEquals(hasher.hash("same"), hasher.hash("same"))
    }

    @Test
    fun `equivalent unicode forms are the same password`() = runBlocking {
        // The ligature U+FB01 becomes "fi" with NFKC normalization.
        val hash = hasher.hash("pass\ufb01x-123")
        assertTrue(hasher.verify("passfix-123", hash))
    }
}
