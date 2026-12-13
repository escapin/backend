/** Tests for one time login codes: single use, expiry and input limits. */
package features.auth.github

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class LoginCodeStoreTest {
    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now
    }

    private val clock = MutableClock(Instant.parse("2026-12-13T10:00:00Z"))
    private val store = LoginCodeStore(ttl = Duration.ofSeconds(60), clock = clock)

    @Test
    fun `code gives back the user once`() {
        val code = store.issue(42)
        assertEquals(42L, store.consume(code))
        assertNull(store.consume(code))
    }

    @Test
    fun `code expires after its lifetime`() {
        val code = store.issue(42)
        clock.now = clock.now.plusSeconds(61)
        assertNull(store.consume(code))
    }

    @Test
    fun `code is still valid just before expiry`() {
        val code = store.issue(42)
        clock.now = clock.now.plusSeconds(59)
        assertEquals(42L, store.consume(code))
    }

    @Test
    fun `unknown, blank and oversized codes are refused`() {
        assertNull(store.consume("unknown"))
        assertNull(store.consume(""))
        assertNull(store.consume("   "))
        assertNull(store.consume("a".repeat(257)))
    }

    @Test
    fun `each issue gives a different code and keeps users apart`() {
        val first = store.issue(1)
        val second = store.issue(2)
        assertNotEquals(first, second)
        assertEquals(2L, store.consume(second))
        assertEquals(1L, store.consume(first))
    }

    @Test
    fun `an expired code is useless even if another one is issued later`() {
        val old = store.issue(1)
        clock.now = clock.now.plusSeconds(120)
        store.issue(2)
        assertNull(store.consume(old))
    }
}
