package features.geocoding

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** File Nominatim pleine, ou tour pas obtenu à temps. Réponse immédiate, Nominatim n'est pas appelé. */
class GeocoderBusyException(message: String) : RuntimeException(message)

/**
 * File d'attente globale vers Nominatim : un seul tour à la fois, et au moins [minInterval] entre la fin d'un appel
 * et le début du suivant (policy : 1 requête/s max pour tout le serveur). Une seule instance par processus,
 * partagée par tous les utilisateurs.
 *
 * La file compte la requête qui a son tour et celles qui l'attendent : au-delà de [maxQueue], refus immédiat.
 * Une requête qui n'a pas obtenu son tour après [maxWait] quitte la file sans jamais appeler Nominatim.
 */
class NominatimThrottle(
    private val minInterval: Duration = 1.seconds,
    private val maxQueue: Int = DEFAULT_NOMINATIM_MAX_QUEUE,
    private val maxWait: Duration = DEFAULT_NOMINATIM_MAX_WAIT_MS.milliseconds,
) {
    private val mutex = Mutex()
    private val queued = AtomicInteger(0)

    // Lu et écrit uniquement par le détenteur du tour.
    private var lastCallEnd: TimeSource.Monotonic.ValueTimeMark? = null

    /**
     * Attend son tour puis exécute [block] seul. Seul [Turn.call] consomme le créneau : un tour qui se termine
     * sans appeler Nominatim (ex. résultat trouvé en cache entre-temps) ne retarde pas le suivant.
     * Lève [GeocoderBusyException] si la file est pleine ou si le tour n'arrive pas dans [maxWait].
     */
    suspend fun <T> withTurn(block: suspend Turn.() -> T): T {
        if (queued.incrementAndGet() > maxQueue) {
            queued.decrementAndGet()
            throw GeocoderBusyException("Nominatim queue is full ($maxQueue requests)")
        }
        try {
            // Si le timeout tombe pile à l'acquisition, Mutex.lock relâche le verrou avant de propager l'annulation.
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
        /** Respecte l'intervalle minimal depuis le dernier appel, puis exécute [request]. */
        suspend fun <R> call(request: suspend () -> R): R {
            lastCallEnd?.let { end ->
                val wait = minInterval - end.elapsedNow()
                if (wait.isPositive()) delay(wait)
            }
            try {
                return request()
            } finally {
                // Mesuré à la fin : la latence réseau ne peut pas rapprocher deux requêtes côté Nominatim.
                lastCallEnd = TimeSource.Monotonic.markNow()
            }
        }
    }
}
