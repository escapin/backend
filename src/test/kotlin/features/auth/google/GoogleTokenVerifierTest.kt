package features.auth.google

import com.auth0.jwk.Jwk
import com.auth0.jwk.JwkException
import com.auth0.jwk.JwkProvider
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import kotlinx.coroutines.runBlocking
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Tests for Google ID token checks: signature, algorithm, audience, expiry, email and key errors */

class GoogleTokenVerifierTest {
    private val clientId = "client-123.apps.googleusercontent.com"
    private val keyId = "key-1"

    private val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val publicKey = keyPair.public as RSAPublicKey
    private val privateKey = keyPair.private as RSAPrivateKey

    private fun b64(value: BigInteger): String {
        val bytes = value.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private val jwk = Jwk.fromValues(
        mapOf(
            "kty" to "RSA", "kid" to keyId, "alg" to "RS256", "use" to "sig",
            "n" to b64(publicKey.modulus), "e" to b64(publicKey.publicExponent),
        ),
    )

    private val provider = JwkProvider { id -> if (id == keyId) jwk else throw JwkException("unknown key $id") }
    private val verifier = JwksGoogleTokenVerifier(clientId, provider)

    private fun token(
        audience: String = clientId,
        issuer: String = "https://accounts.google.com",
        expiresAt: Instant = Instant.now().plusSeconds(600),
        emailVerified: Boolean = true,
        email: String = "Tamara@Example.com",
        subject: String? = "google-sub-1",
        kid: String = keyId,
        algorithm: Algorithm = Algorithm.RSA256(publicKey, privateKey),
    ): String {
        val builder = JWT.create()
            .withKeyId(kid).withIssuer(issuer).withAudience(audience).withExpiresAt(expiresAt)
            .withClaim("email", email).withClaim("email_verified", emailVerified)
            .withClaim("given_name", "Tamara").withClaim("family_name", "A")
        if (subject != null) builder.withSubject(subject)
        return builder.sign(algorithm)
    }

    private fun verify(token: String) = runBlocking { verifier.verify(token) }

    @Test
    fun `valid token gives the identity with a lowercase email`() {
        val identity = verify(token())!!
        assertEquals("google-sub-1", identity.subject)
        assertEquals("tamara@example.com", identity.email)
        assertEquals("Tamara", identity.name)
        assertEquals("A", identity.surname)
    }

    @Test
    fun `both google issuer forms are accepted`() {
        assertEquals("google-sub-1", verify(token(issuer = "accounts.google.com"))!!.subject)
    }

    @Test
    fun `unverified email is dropped`() {
        assertNull(verify(token(emailVerified = false))!!.email)
    }

    @Test
    fun `wrong audience is refused`() {
        assertNull(verify(token(audience = "another-client")))
    }

    @Test
    fun `wrong issuer is refused`() {
        assertNull(verify(token(issuer = "https://evil.example.com")))
    }

    @Test
    fun `expired token is refused`() {
        assertNull(verify(token(expiresAt = Instant.now().minusSeconds(3600))))
    }

    @Test
    fun `token signed with another key is refused`() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val forged = token(algorithm = Algorithm.RSA256(other.public as RSAPublicKey, other.private as RSAPrivateKey))
        assertNull(verify(forged))
    }

    @Test
    fun `token with an unknown key id is refused`() {
        assertNull(verify(token(kid = "unknown")))
    }

    @Test
    fun `token signed with HS256 using the public key as secret is refused`() {
        val forged = token(algorithm = Algorithm.HMAC256(publicKey.encoded))
        assertNull(verify(forged))
    }

    @Test
    fun `token without subject is refused`() {
        assertNull(verify(token(subject = null)))
    }

    @Test
    fun `garbage is refused`() {
        assertNull(verify("not.a.jwt"))
        assertNull(verify(""))
    }

    @Test
    fun `google outage is reported as unavailable and not as an invalid token`() {
        val broken = JwksGoogleTokenVerifier(clientId) { throw RuntimeException("connection reset") }
        assertFailsWith<GoogleUnavailableException> { runBlocking { broken.verify(token()) } }
    }

    @Test
    fun `blank client id is refused at startup`() {
        assertFailsWith<IllegalArgumentException> { JwksGoogleTokenVerifier("  ", provider) }
    }
}
