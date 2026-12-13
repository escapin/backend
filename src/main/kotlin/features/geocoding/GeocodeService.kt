package features.geocoding

import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/**
 * # Geocoding service
 *
 * Cache PostgreSQL d'abord, Nominatim ensuite. Un résultat vide est gardé [emptyTtl], un résultat non vide [ttl].
 * Un échec Nominatim n'est jamais mis en cache. Le cache est best-effort : s'il est en panne, on interroge Nominatim.
 *
 * Chaque appel Nominatim passe par [throttle], unique pour tout le serveur : une seule instance de ce service.
 * Timeout ou erreur réseau : un seul nouvel essai, qui reprend sa place dans la file.
 */
class GeocodeService(
    private val nominatim: NominatimClient,
    private val cache: GeocodeCache,
    private val throttle: NominatimThrottle = NominatimThrottle(),
    private val clock: Clock = Clock.systemUTC(),
    private val ttl: Duration = 90.days,
    private val emptyTtl: Duration = 1.days,
) {
    private val log = LoggerFactory.getLogger(GeocodeService::class.java)

    /**
     * Liste vide = adresse introuvable. Lève [GeocoderUnavailableException] si Nominatim ne répond pas,
     * [GeocoderBusyException] si la file Nominatim est saturée.
     */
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
        // Une requête identique passée juste avant dans la file a pu remplir le cache pendant l'attente.
        findFresh(key)?.let { return@withTurn it }

        val results = call { nominatim.search(text) }
        // Écrit avant de rendre le tour, pour que la requête identique suivante le trouve.
        saveCached(key, results)
        results
    }

    private suspend fun findFresh(key: String): List<GeocodeResult>? =
        findCached(key)?.takeIf { it.isFresh() }?.results

    private fun CachedGeocode.isFresh(): Boolean {
        val lifetime = if (results.isEmpty()) emptyTtl else ttl
        return clock.instant() < createdAt.plusSeconds(lifetime.inWholeSeconds)
    }

    private suspend fun findCached(key: String): CachedGeocode? = try {
        cache.find(key)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Geocode cache read failed, falling back to Nominatim", e)
        null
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
