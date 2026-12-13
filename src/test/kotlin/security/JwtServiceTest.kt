/** Tests for access tokens: content, expiry and rejection of forged tokens. */
package security

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JwtServiceTest {
    private val secret = "x".repeat(64)
    private val service = JwtService(secret, issuer = "escapin", audience = "app")

    @Test
    fun `token carries user id and session id`() {
        val decoded = service.verifier.verify(service.generateAccessToken(userId = 42, sessionId = 7))
        assertEquals("42", decoded.subject)
        assertEquals(7L, decoded.getClaim(JwtService.SESSION_CLAIM).asLong())
    }

    @Test
    fun `secret shorter than 32 bytes is refused`() {
        assertFailsWith<IllegalArgumentException> { JwtService("short", "escapin", "app") }
    }

    @Test
    fun `expired token is refused`() {
        val expired = JwtService(secret, "escapin", "app", accessTokenLifetime = Duration.ofSeconds(-60))
        val token = expired.generateAccessToken(1, 1)
        assertFailsWith<JWTVerificationException> { service.verifier.verify(token) }
    }

    @Test
    fun `token for another audience is refused`() {
        val other = JwtService(secret, "escapin", "other-app")
        assertFailsWith<JWTVerificationException> { service.verifier.verify(other.generateAccessToken(1, 1)) }
    }

    @Test
    fun `token from another issuer is refused`() {
        val other = JwtService(secret, "someone-else", "app")
        assertFailsWith<JWTVerificationException> { service.verifier.verify(other.generateAccessToken(1, 1)) }
    }

    @Test
    fun `token signed with another secret is refused`() {
        val other = JwtService("y".repeat(64), "escapin", "app")
        assertFailsWith<JWTVerificationException> { service.verifier.verify(other.generateAccessToken(1, 1)) }
    }

    @Test
    fun `unsigned token with alg none is refused`() {
        val token = JWT.create()
            .withIssuer("escapin").withAudience("app").withSubject("1").withClaim("sid", 1L)
            .withExpiresAt(Instant.now().plusSeconds(60))
            .sign(Algorithm.none())
        assertFailsWith<JWTVerificationException> { service.verifier.verify(token) }
    }

    @Test
    fun `token without session claim is refused`() {
        val token = JWT.create()
            .withIssuer("escapin").withAudience("app").withSubject("1")
            .withExpiresAt(Instant.now().plusSeconds(60))
            .sign(Algorithm.HMAC256(secret))
        assertFailsWith<JWTVerificationException> { service.verifier.verify(token) }
    }

    @Test
    fun `tampered payload is refused`() {
        val parts = service.generateAccessToken(1, 1).split(".")
        val forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"999","sid":1}""".toByteArray())
        val forged = "${parts[0]}.$forgedPayload.${parts[2]}"
        assertFailsWith<JWTVerificationException> { service.verifier.verify(forged) }
    }
}
