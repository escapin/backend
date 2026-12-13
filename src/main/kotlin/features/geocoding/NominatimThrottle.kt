package features.geocoding

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Global queue that sends one Nominatim request at a time with a minimum delay */

class GeocoderBusyException(message: String) : RuntimeException(message)

class NominatimThrottle(
    private val minInterval: Duration = 1.seconds,
    private val maxQueue: Int = DEFAULT_NOMINATIM_MAX_QUEUE,
    private val maxWait: Duration = DEFAULT_NOMINATIM_MAX_WAIT_MS.milliseconds,
) {
    private val mutex = Mutex()
    private val queued = AtomicInteger(0)

    private var lastCallEnd: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun <T> withTurn(block: suspend Turn.() -> T): T {
        if (queued.incrementAndGet() > maxQueue) {
            queued.decrementAndGet()
            throw GeocoderBusyException("Nominatim queue is full ($maxQueue requests)")
        }

        try {
            // If the timeout hits during the lock, Mutex.lock releases it by itself.
            withTimeoutOrNull(maxWait) { mutex.lock() } ?: throw GeocoderBusyException("No Nominatim turn within $maxWait")
            try {
                return Turn().block()

            } finally {
                mutex.unlock()
            }

        } finally {
            queued.decrementAndGet()
        }
    }

    inner class Turn internal constructor() {
        suspend fun <R> call(request: suspend () -> R): R {
            lastCallEnd?.let { end ->
                val wait = minInterval - end.elapsedNow()
                if (wait.isPositive()) delay(wait)
            }

            try {
                return request()

            } finally {
                // Measured at the end so network delay cannot bring two requests closer.
                lastCallEnd = TimeSource.Monotonic.markNow()
            }
        }
    }
}
