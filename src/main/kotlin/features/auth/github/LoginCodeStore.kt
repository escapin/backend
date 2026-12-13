package features.auth.github

import security.TokenHasher
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** One time codes given to the app after a browser login (GitHub) */

class LoginCodeStore(
    private val tokenHasher: TokenHasher = TokenHasher(),
    private val ttl: Duration = Duration.ofSeconds(60),
    private val clock: Clock = Clock.systemUTC(),
) {
    private data class Entry(val userId: Long, val expiresAt: Instant)

    private val codes = ConcurrentHashMap<String, Entry>()

    fun issue(userId: Long): String {
        purgeExpired()
        val code = tokenHasher.generate()
        codes[tokenHasher.hash(code)] = Entry(userId, clock.instant().plus(ttl))
        return code
    }

    fun consume(code: String): Long? {
        if (code.isBlank() || code.length > MAX_CODE_LENGTH) return null
        val entry = codes.remove(tokenHasher.hash(code)) ?: return null
        return entry.userId.takeIf {
            entry.expiresAt.isAfter(clock.instant())
        }
    }

    private fun purgeExpired() {
        val now = clock.instant()
        codes.values.removeIf { !it.expiresAt.isAfter(now) }
    }

    private companion object {
        const val MAX_CODE_LENGTH = 256
    }
}
