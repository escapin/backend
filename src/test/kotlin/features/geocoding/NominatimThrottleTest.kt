/** Tests for the global Nominatim queue: one at a time, spacing, full queue and max wait. */
package features.geocoding

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

class NominatimThrottleTest {
    @Test
    fun `only one turn runs at a time`() = runBlocking {
        val throttle = NominatimThrottle(minInterval = 1.milliseconds, maxQueue = 10, maxWait = 5_000.milliseconds)
        val running = AtomicInteger(0)
        val maxRunning = AtomicInteger(0)
        List(5) {
            async {
                throttle.withTurn {
                    val now = running.incrementAndGet()
                    maxRunning.updateAndGet { maxOf(it, now) }
                    call { delay(20) }
                    running.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals(1, maxRunning.get())
    }

    @Test
    fun `calls are spaced by the minimum interval`() = runBlocking {
        val throttle = NominatimThrottle(minInterval = 300.milliseconds, maxQueue = 10, maxWait = 5_000.milliseconds)
        throttle.withTurn { call { } }
        val start = TimeSource.Monotonic.markNow()
        throttle.withTurn { call { } }
        assertTrue(start.elapsedNow() >= 250.milliseconds, "second call came after ${start.elapsedNow()}")
    }

    @Test
    fun `a turn that does not call nominatim does not delay the next one`() = runBlocking {
        val throttle = NominatimThrottle(minInterval = 500.milliseconds, maxQueue = 10, maxWait = 5_000.milliseconds)
        throttle.withTurn { call { } }
        throttle.withTurn { /* cache hit, no call */ }
        val start = TimeSource.Monotonic.markNow()
        throttle.withTurn { }
        assertTrue(start.elapsedNow() < 250.milliseconds)
    }

    @Test
    fun `full queue is refused at once`() = runBlocking {
        val throttle = NominatimThrottle(minInterval = 1.milliseconds, maxQueue = 1, maxWait = 5_000.milliseconds)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = async {
            throttle.withTurn {
                started.complete(Unit)
                release.await()
            }
        }
        started.await()
        assertFailsWith<GeocoderBusyException> { throttle.withTurn { } }
        release.complete(Unit)
        holder.await()
    }

    @Test
    fun `waiting too long is refused and the queue still works after`() = runBlocking {
        val throttle = NominatimThrottle(minInterval = 1.milliseconds, maxQueue = 5, maxWait = 100.milliseconds)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = async {
            throttle.withTurn {
                started.complete(Unit)
                release.await()
            }
        }
        started.await()
        assertFailsWith<GeocoderBusyException> { throttle.withTurn { } }
        release.complete(Unit)
        holder.await()
        assertEquals("ok", throttle.withTurn { "ok" })
    }

    @Test
    fun `an error inside a turn frees the queue`() = runBlocking {
        val throttle = NominatimThrottle(minInterval = 1.milliseconds, maxQueue = 1, maxWait = 1_000.milliseconds)
        assertFailsWith<IllegalStateException> { throttle.withTurn { error("boom") } }
        assertEquals(42, throttle.withTurn { 42 })
    }
}
