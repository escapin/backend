package features.auth.token

import java.time.OffsetDateTime

data class RefreshTokenRecord(
    val id: Long,
    val userId: Long,
    val deviceName: String?,
    val expiresAt: OffsetDateTime,
    val revokedAt: OffsetDateTime?
)
