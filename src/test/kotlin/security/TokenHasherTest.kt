package security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Tests for random token generation and hashing */

class TokenHasherTest {
    private val hasher = TokenHasher()

    @Test
    fun `generate returns 256 bits in url safe base64`() {
        val token = hasher.generate()
        assertEquals(43, token.length)
        assertTrue(token.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun `generate never repeats`() {
        val tokens = List(1_000) { hasher.generate() }
        assertEquals(tokens.size, tokens.toSet().size)
    }

    @Test
    fun `hash is stable and different from the token`() {
        val token = hasher.generate()
        assertEquals(hasher.hash(token), hasher.hash(token))
        assertNotEquals(token, hasher.hash(token))
    }

    @Test
    fun `different tokens give different hashes`() {
        assertNotEquals(hasher.hash("a"), hasher.hash("b"))
    }

    @Test
    fun `hash rejects an empty token`() {
        assertFailsWith<IllegalArgumentException> { hasher.hash("") }
    }
}
