package security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Generates random opaque tokens and hashes them for storage */

class TokenHasher {
    private val secureRandom = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(TOKEN_SIZE_BYTES)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    // SHA-256 is enough because tokens are long and random
    // Same token always gives the same hash, so it can be found in the database
    fun hash(token: String): String {
        require(token.isNotEmpty()) { "token can't be empty" }
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private companion object {
        const val TOKEN_SIZE_BYTES = 32
    }
}
