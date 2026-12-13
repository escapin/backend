package features.geocoding

import common.AppVersion
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.config.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

const val DEFAULT_NOMINATIM_TIMEOUT_MS = 8_000L
const val DEFAULT_NOMINATIM_MAX_QUEUE = 10
const val DEFAULT_NOMINATIM_MAX_WAIT_MS = 10_000L

/** Nominatim injoignable, trop lent, en erreur ou réponse illisible. Jamais mis en cache. */
open class GeocoderUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Timeout ou erreur réseau : la seule panne qui mérite un nouvel essai (pas une réponse 4xx/5xx). */
class NominatimTransientException(message: String, cause: Throwable? = null) : GeocoderUnavailableException(message, cause)

data class NominatimConfig(
    val baseUrl: String,
    val contactEmail: String,
    val appVersion: String,
    val timeout: Duration = DEFAULT_NOMINATIM_TIMEOUT_MS.milliseconds,
    val maxQueue: Int = DEFAULT_NOMINATIM_MAX_QUEUE,
    val maxWait: Duration = DEFAULT_NOMINATIM_MAX_WAIT_MS.milliseconds,
) {
    init {
        require('@' in contactEmail) { "NOMINATIM_CONTACT_EMAIL must be a contact e-mail address (Nominatim usage policy)." }
        require(timeout.isPositive()) { "NOMINATIM_TIMEOUT_MS must be positive." }
        require(maxQueue > 0) { "NOMINATIM_MAX_QUEUE must be positive." }
        require(maxWait.isPositive()) { "NOMINATIM_MAX_WAIT_MS must be positive." }
    }

    // Policy Nominatim : identifier l'application et donner un contact.
    val userAgent get() = "Escapin/$appVersion ($contactEmail)"

    companion object {
        fun from(config: ApplicationConfig) = NominatimConfig(
            baseUrl = config.property("nominatim.base-url").getString().trimEnd('/'),
            contactEmail = config.property("nominatim.contact-email").getString(),
            appVersion = AppVersion.current,
            timeout = (config.optional("nominatim.timeout-ms")?.toLong() ?: DEFAULT_NOMINATIM_TIMEOUT_MS).milliseconds,
            maxQueue = config.optional("nominatim.max-queue")?.toInt() ?: DEFAULT_NOMINATIM_MAX_QUEUE,
            maxWait = (config.optional("nominatim.max-wait-ms")?.toLong() ?: DEFAULT_NOMINATIM_MAX_WAIT_MS).milliseconds,
        )

        private fun ApplicationConfig.optional(path: String) = propertyOrNull(path)?.getString()?.takeIf { it.isNotBlank() }
    }
}

/**
 * Un appel free-form à `/search`. Ni throttle ni retry ici : [GeocodeService] fait passer chaque appel par
 * l'unique [NominatimThrottle] du serveur.
 */
class NominatimClient(
    private val http: HttpClient,
    private val config: NominatimConfig,
) {
    /** Lève [NominatimTransientException] sur timeout ou erreur réseau, [GeocoderUnavailableException] sinon. */
    suspend fun search(query: String): List<GeocodeResult> {
        val body = fetch(query)
        return try {
            parseSearchResponse(body)
        } catch (e: Exception) {
            throw GeocoderUnavailableException("Nominatim /search: unreadable response", e)
        }
    }

    private suspend fun fetch(query: String): String = try {
        withTimeoutOrNull(config.timeout) {
            val response = http.get("${config.baseUrl}/search") {
                parameter("q", query)
                parameter("format", "jsonv2")
                parameter("limit", 5)
                parameter("accept-language", "fr")
                parameter("addressdetails", 1)
                header(HttpHeaders.UserAgent, config.userAgent)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            }
            if (!response.status.isSuccess()) throw GeocoderUnavailableException("Nominatim /search: ${response.status}")
            response.bodyAsText()
        } ?: throw NominatimTransientException("Nominatim /search: no response within ${config.timeout}")
    } catch (e: CancellationException) {
        throw e
    } catch (e: GeocoderUnavailableException) {
        throw e
    } catch (e: Exception) {
        throw NominatimTransientException("Nominatim /search: ${e::class.simpleName}", e)
    }
}
