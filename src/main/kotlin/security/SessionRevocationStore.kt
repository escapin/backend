package security

import io.lettuce.core.RedisClient
import io.lettuce.core.SetArgs
import io.lettuce.core.api.coroutines
import io.lettuce.core.ExperimentalLettuceCoroutinesApi
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/** Tracks revoked sessions in Redis, with an in memory version for tests */

interface SessionRevocationStore {
    suspend fun revoke(sessionId: Long, ttl: Duration)
    suspend fun isRevoked(sessionId: Long): Boolean
    suspend fun isHealthy(): Boolean
}

@OptIn(ExperimentalLettuceCoroutinesApi::class)
class RedisSessionRevocationStore(redisUrl: String) : SessionRevocationStore, AutoCloseable {
    private val log = LoggerFactory.getLogger(javaClass)
    private val client = RedisClient.create(redisUrl)
    private val connection = client.connect()
    private val commands = connection.coroutines()

    override suspend fun revoke(sessionId: Long, ttl: Duration) {
        commands.set(key(sessionId), "1", SetArgs.Builder.ex(ttl.seconds))
    }

    override suspend fun isRevoked(sessionId: Long): Boolean {
        try {
            return (commands.exists(key(sessionId)) ?: 0L) > 0L

        } catch (e: CancellationException) {
            throw e

        } catch (e: Exception) {
            // If Redis is down, requests are allowed instead of blocking everyone
            log.warn("Redis unavailable, revocation check ignored", e)
            return false
        }
    }

    override suspend fun isHealthy(): Boolean {
        try {
            return commands.ping() == "PONG"

        } catch (e: CancellationException) {
            throw e

        } catch (_: Exception) {
            log.warn("Redis unavailable, health check failed")
            return false
        }
    }


    override fun close() {
        connection.close()
        client.shutdown()
    }

    private fun key(sessionId: Long) = "revoked:sid:$sessionId"
}


class InMemorySessionRevocationStore : SessionRevocationStore {
    private val revoked = ConcurrentHashMap<Long, Instant>()

    override suspend fun revoke(sessionId: Long, ttl: Duration) {
        revoked[sessionId] = Instant.now().plus(ttl)
    }

    override suspend fun isRevoked(sessionId: Long): Boolean {
        val expiresAt = revoked[sessionId] ?: return false
        if (expiresAt.isBefore(Instant.now())) {
            revoked.remove(sessionId)
            return false
        }
        return true
    }

    override suspend fun isHealthy() = true
}
