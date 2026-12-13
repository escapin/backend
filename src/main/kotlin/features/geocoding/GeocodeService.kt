package features.geocoding

import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/** Address search: database cache first, then Nominatim through a global throttle */

class GeocodeService(
    private val nominatim: NominatimClient,
    private val cache: GeocodeCache,
    private val throttle: NominatimThrottle = NominatimThrottle(),
    private val clock: Clock = Clock.systemUTC(),
    private val ttl: Duration = 90.days,
    private val emptyTtl: Duration = 1.days,
) {
    private val log = LoggerFactory.getLogger(GeocodeService::class.java)

    suspend fun search(query: GeocodeQuery): List<GeocodeResult> {
        val key = query.cacheKey
        findFresh(key)?.let { return it }

        return try {
            fetchInTurn(key, query.text)

        } catch (e: NominatimTransientException) {
            log.info("Nominatim failed ({}), retrying once", e.message)

            try {
                fetchInTurn(key, query.text)

            } catch (retry: NominatimTransientException) {
                throw GeocoderUnavailableException("${retry.message} (after one retry)", retry)
            }
        }
    }

    private suspend fun fetchInTurn(key: String, text: String): List<GeocodeResult> = throttle.withTurn {
        // Another identical request may have filled the cache while this one waited
        findFresh(key)?.let { return@withTurn it }

        val results = call { nominatim.search(text) }
        // Saved before the turn ends so the next identical request finds it
        saveCached(key, results)
        results
    }

    private suspend fun findFresh(key: String): List<GeocodeResult>? {
        return findCached(key)?.takeIf { it.isFresh() }?.results
    }

    private fun CachedGeocode.isFresh(): Boolean {
        val lifetime = if (results.isEmpty()) emptyTtl else ttl
        return clock.instant() < createdAt.plusSeconds(lifetime.inWholeSeconds)
    }

    private suspend fun findCached(key: String): CachedGeocode? {
        try {
            return cache.find(key)

        } catch (e: CancellationException) {
            throw e

        } catch (e: Exception) {
            log.warn("Geocode cache read failed, falling back to Nominatim", e)
            return null
        }
    }

    private suspend fun saveCached(key: String, results: List<GeocodeResult>) {
        try {
            cache.save(key, results, Instant.now(clock))

        } catch (e: CancellationException) {
            throw e

        } catch (e: Exception) {
            log.warn("Geocode cache write failed", e)
        }
    }
}
