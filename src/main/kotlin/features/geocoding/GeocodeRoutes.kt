package features.geocoding

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.slf4j.LoggerFactory
import plugins.AUTH_JWT
import plugins.RateLimits

private val log = LoggerFactory.getLogger("features.geocoding.GeocodeRoutes")

private const val BUSY_RETRY_AFTER_SECONDS = 5

fun Route.geocodeRoutes(geocodeService: GeocodeService) {
    // Authentifié : sinon le serveur devient un proxy Nominatim ouvert à tous.
    authenticate(AUTH_JWT) {
        rateLimit(RateLimits.GEOCODE) {
            get("/geocode") {
                // Seul `q` est lu : tout autre paramètre (ex. un ancien `viewbox`) est ignoré.
                val query = GeocodeQuery.parse(call.request.queryParameters["q"])

                val results = try {
                    geocodeService.search(query)
                } catch (e: GeocoderUnavailableException) {
                    log.warn("Geocoder unavailable: {}", e.message)
                    return@get call.respond(HttpStatusCode.ServiceUnavailable, GeocodeErrorResponse("GEOCODER_UNAVAILABLE"))
                } catch (e: GeocoderBusyException) {
                    log.warn("Geocoder busy: {}", e.message)
                    call.response.header(HttpHeaders.RetryAfter, BUSY_RETRY_AFTER_SECONDS)
                    return@get call.respond(HttpStatusCode.ServiceUnavailable, GeocodeErrorResponse("GEOCODER_BUSY"))
                }

                call.response.header(HttpHeaders.CacheControl, "no-store")
                if (results.isEmpty()) {
                    call.respond(HttpStatusCode.NotFound, GeocodeErrorResponse("ADDRESS_NOT_FOUND"))
                } else {
                    call.respond(results)
                }
            }
        }
    }
}
