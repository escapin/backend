package features.auth.token

import common.UnauthorizedException
import features.IssuedRefreshToken
import security.SessionRevocationStore
import security.TokenHasher
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Creates, rotates and revokes refresh tokens */

class RefreshTokenService(
    private val tokenHasher: TokenHasher,
    private val repository: RefreshTokenRepository,
    private val revocationStore: SessionRevocationStore,
    private val accessTokenLifetime: Duration,
    private val tokenLifetime: Duration = Duration.ofDays(15),
) {
    suspend fun create(userId: Long, deviceName: String?): IssuedRefreshToken {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val rawToken = tokenHasher.generate()
        val tokenHash = tokenHasher.hash(rawToken)
        val expiresAt = now.plus(tokenLifetime)

        val sessionId = repository.insert(userId, tokenHash, deviceName, expiresAt)

        return IssuedRefreshToken(sessionId, rawToken,userId)
    }

    suspend fun rotate(rawToken: String): IssuedRefreshToken {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val hashToken = tokenHasher.hash(rawToken)
        val record = repository.findByHash(hashToken)

        if (record == null ) {
            throw UnauthorizedException("INVALID_REFRESH_TOKEN" , "Session invalide")

        } else if(record.revokedAt!= null ) {
            throw UnauthorizedException("INVALID_REFRESH_TOKEN" , "Session invalide" )

        } else if(record.expiresAt.isBefore(now)) {
            throw UnauthorizedException("INVALID_REFRESH_TOKEN" , "Session invalide" )
        }

        if (!repository.revoke(record.id)) {
            throw UnauthorizedException("INVALID_REFRESH_TOKEN" , "Session invalide" )
        }

        return create(record.userId, record.deviceName)
    }

    suspend fun revoke(rawToken: String) {
        val record = repository.findByHash(tokenHasher.hash(rawToken))
        if (record != null) {
            repository.revoke(record.id)
            revocationStore.revoke(record.id, accessTokenLifetime)
        }
    }

    suspend fun revokeSession(sessionId: Long) {
        repository.revoke(sessionId)
        revocationStore.revoke(sessionId, accessTokenLifetime)
    }
}
