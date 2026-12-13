package security

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.server.config.*
import java.time.Duration
import java.time.Instant

/** Creates and verifies short lived access tokens (JWT) */

class JwtService(
    secret: String,
    private val issuer: String,
    private val audience: String,
    val accessTokenLifetime: Duration = Duration.ofMinutes(15),
) {
    init {
        // A short secret makes HS256 easy to brute force offline
        require(secret.toByteArray().size >= MIN_SECRET_BYTES) {
            "JWT secret must be at least $MIN_SECRET_BYTES bytes (JWT_SECRET, ex. openssl rand -base64 64)."
        }
    }

    private val algorithm = Algorithm.HMAC256(secret)

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(issuer)
        .withAudience(audience)
        .withClaimPresence(SESSION_CLAIM)
        .build()

    fun generateAccessToken(userId: Long, sessionId: Long): String {
        val now = Instant.now()
        return JWT.create()
            .withIssuer(issuer)
            .withAudience(audience)
            .withSubject(userId.toString())
            .withClaim(SESSION_CLAIM, sessionId)
            .withIssuedAt(now)
            .withExpiresAt(now.plus(accessTokenLifetime))
            .sign(algorithm)
    }

    companion object {
        const val SESSION_CLAIM = "sid"
        private const val MIN_SECRET_BYTES = 32

        fun from(config: ApplicationConfig) = JwtService(
            secret = config.property("jwt.secret").getString(),
            issuer = config.property("jwt.issuer").getString(),
            audience = config.property("jwt.audience").getString(),
            accessTokenLifetime = Duration.ofMinutes(
                config.propertyOrNull("jwt.access-token-minutes")?.getString()?.toLong() ?: 15
            ),
        )
    }
}
