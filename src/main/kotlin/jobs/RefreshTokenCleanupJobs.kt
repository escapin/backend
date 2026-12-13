package jobs

import features.auth.token.RefreshTokenRepository
import io.ktor.server.application.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/** Background job that deletes old expired or revoked refresh tokens */

fun Application.startRefreshTokenCleanup(
    repository: RefreshTokenRepository,
    interval: Duration = 6.hours,
    retention: Duration = 7.days,
) {
    val logger = log
    launch {
        while (isActive) {
            try {
                val cutoff = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(retention.inWholeSeconds)
                val deleted = repository.deleteDeadBefore(cutoff)
                if (deleted > 0) logger.info("Refresh token cleanup: removed $deleted rows")

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {
                logger.error("Refresh token cleanup failed", e)
            }
            delay(interval)
        }
    }
}
