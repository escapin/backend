package features.geocoding

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.config.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import plugins.configureRateLimiting
import plugins.configureSecurity
import plugins.configureSerialization
import plugins.configureStatusPages
import security.InMemorySessionRevocationStore
import security.JwtService
import java.time.Clock
import java.time.Duration as JavaDuration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * `GET /api/v1/geocode` de bout en bout : vraie auth JWT, vrai client HTTP, Nominatim remplacé par un faux serveur
 * (externalServices de ktor-server-test-host). Aucune base ni réseau : le cache est en mémoire.
 * Le cache PostgreSQL est couvert par [GeocodeCacheRepositoryTest].
 */
class GeocodeRoutesTest {

    private val fixture = javaClass.getResource("/nominatim/search-corfou-grece.json")!!.readText()
    private val waterloo = javaClass.getResource("/nominatim/search-waterloo.json")!!.readText()

    @Test
    fun `nominal search returns the candidates in the expected format`() = geocodeTest { harness ->
        val response = client.get("/api/v1/geocode?q=Corfou%20Gr%C3%A8ce") { bearer() }

        assertEquals(HttpStatusCode.OK, response.status)
        val results = Json.parseToJsonElement(response.bodyAsText()).jsonArray
        assertEquals(1, results.size, "the city of Corfu is 0.1 km from the island: duplicate")

        val first = results[0].jsonObject
        assertEquals(setOf("label", "name", "lat", "lon", "boundingBox", "type", "countryCode"), first.keys)
        assertEquals("Corfou, Grèce", first.string("label"))
        assertEquals("Corfou", first.string("name"))
        assertEquals(39.6249838, first["lat"]!!.jsonPrimitive.double)
        assertEquals(19.9223461, first["lon"]!!.jsonPrimitive.double)
        assertEquals("island", first.string("type"))
        assertEquals("GR", first.string("countryCode"))
        val box = first["boundingBox"]!!.jsonObject
        assertEquals(39.3725421, box["minLat"]!!.jsonPrimitive.double)
        assertEquals(39.8065938, box["maxLat"]!!.jsonPrimitive.double)
        assertEquals(19.6227385, box["minLon"]!!.jsonPrimitive.double)
        assertEquals(20.1214913, box["maxLon"]!!.jsonPrimitive.double)

        val call = harness.calls.single()
        assertEquals("Corfou Grèce", call.parameters["q"])
        assertEquals("jsonv2", call.parameters["format"])
        assertEquals("5", call.parameters["limit"])
        assertEquals("fr", call.parameters["accept-language"])
        assertEquals("1", call.parameters["addressdetails"])
        assertNull(call.parameters["viewbox"])
        assertNull(call.parameters["bounded"])
        assertEquals("Escapin/9.9.9 (dev@escapin.test)", call.userAgent)
    }

    @Test
    fun `homonyms come back with distinct labels`() = geocodeTest(nominatim = { call.respondJson(waterloo) }) { _ ->
        val response = client.get("/api/v1/geocode?q=Waterloo") { bearer() }

        assertEquals(HttpStatusCode.OK, response.status)
        val labels = Json.parseToJsonElement(response.bodyAsText()).jsonArray.map { it.jsonObject.string("label") }
        assertEquals(listOf("Waterloo, Belgique", "Waterloo, Canada", "Waterloo, Iowa, États-Unis", "Waterloo, New York, États-Unis"), labels)
    }

    @Test
    fun `viewbox is ignored, never forwarded and not part of the cache key`() = geocodeTest { harness ->
        val boxed = client.get("/api/v1/geocode?q=Waterloo&viewbox=4.30,50.80,4.50,50.60") { bearer() }
        val invalidBox = client.get("/api/v1/geocode?q=Waterloo&viewbox=oops") { bearer() }

        assertEquals(HttpStatusCode.OK, boxed.status)
        assertEquals(HttpStatusCode.OK, invalidBox.status)
        assertEquals(1, harness.calls.size, "second call is served by the cache")
        assertNull(harness.calls.single().parameters["viewbox"])
        assertEquals(setOf("waterloo"), harness.cache.entries.keys)
    }

    @Test
    fun `identical second call is served from the cache`() = geocodeTest { harness ->
        val first = client.get("/api/v1/geocode?q=Corfou%20%20Gr%C3%A8ce%20") { bearer() }
        val second = client.get("/api/v1/geocode?q=corfou%20grece") { bearer() }

        assertEquals(HttpStatusCode.OK, second.status)
        assertEquals(first.bodyAsText(), second.bodyAsText())
        assertEquals(1, harness.calls.size)
        assertEquals(setOf("corfou grece"), harness.cache.entries.keys)
    }

    @Test
    fun `non empty result is kept 90 days`() = geocodeTest { harness ->
        client.get("/api/v1/geocode?q=Charleroi") { bearer() }

        harness.clock.advance(JavaDuration.ofDays(89))
        client.get("/api/v1/geocode?q=Charleroi") { bearer() }
        assertEquals(1, harness.calls.size)

        harness.clock.advance(JavaDuration.ofDays(1).plusSeconds(1))
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/geocode?q=Charleroi") { bearer() }.status)
        assertEquals(2, harness.calls.size, "expired entry must be fetched again")
        assertEquals(harness.clock.instant(), harness.cache.entries["charleroi"]!!.createdAt, "expired entry must be overwritten")
    }

    @Test
    fun `no result is a 404, cached for one day only`() = geocodeTest(nominatim = { call.respondJson("[]") }) { harness ->
        val response = client.get("/api/v1/geocode?q=xqzwvk") { bearer() }

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("""{"error":"ADDRESS_NOT_FOUND"}""", response.bodyAsText())
        assertEquals(emptyList(), harness.cache.entries["xqzwvk"]!!.results)

        harness.clock.advance(JavaDuration.ofHours(23))
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/geocode?q=xqzwvk") { bearer() }.status)
        assertEquals(1, harness.calls.size, "empty result is still cached after 23 h")

        harness.clock.advance(JavaDuration.ofHours(1).plusSeconds(1))
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/geocode?q=xqzwvk") { bearer() }.status)
        assertEquals(2, harness.calls.size, "empty result expires after 1 day")
    }

    @Test
    fun `nominatim 500 is a 503, without retry, and nothing is cached`() =
        geocodeTest(nominatim = { call.respond(HttpStatusCode.InternalServerError, "boom") }) { harness ->
            assertUnavailable(client.get("/api/v1/geocode?q=Charleroi") { bearer() })
            assertEquals(1, harness.calls.size)
            assertTrue(harness.cache.entries.isEmpty())
        }

    @Test
    fun `nominatim timeout is retried once, through the throttle`() =
        geocodeTest(timeout = 300.milliseconds, nominatim = { index -> if (index == 0) delay(3.seconds); call.respondJson(fixture) }) { harness ->
            val response = client.get("/api/v1/geocode?q=Charleroi") { bearer() }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(2, harness.calls.size)
            val gap = (harness.calls[1].atNanos - harness.calls[0].atNanos).nanoseconds
            assertTrue(gap >= 1.seconds, "retry hit Nominatim only $gap after the first call")
            assertEquals(setOf("charleroi"), harness.cache.entries.keys)
        }

    @Test
    fun `nominatim timing out twice is a 503 and nothing is cached`() =
        geocodeTest(timeout = 300.milliseconds, nominatim = { delay(3.seconds); call.respondJson(fixture) }) { harness ->
            val started = System.nanoTime()
            assertUnavailable(client.get("/api/v1/geocode?q=Charleroi") { bearer() })

            assertTrue(System.nanoTime() - started < 2.5.seconds.inWholeNanoseconds, "each attempt must give up at the timeout")
            assertEquals(2, harness.calls.size)
            assertTrue(harness.cache.entries.isEmpty())
        }

    @Test
    fun `unreadable nominatim answer is a 503, without retry, and nothing is cached`() =
        geocodeTest(nominatim = { call.respondJson("""{"error":"Bad request"}""") }) { harness ->
            assertUnavailable(client.get("/api/v1/geocode?q=Charleroi") { bearer() })
            assertEquals(1, harness.calls.size)
            assertTrue(harness.cache.entries.isEmpty())
        }

    @Test
    fun `empty, too short or too long q is a 400 and nominatim is not called`() = geocodeTest { harness ->
        val invalid = listOf(
            "/api/v1/geocode",
            "/api/v1/geocode?q=",
            "/api/v1/geocode?q=%20%20%20",
            "/api/v1/geocode?q=a",
            "/api/v1/geocode?q=" + "a".repeat(201),
        )
        for (url in invalid) {
            val response = client.get(url) { bearer() }
            assertEquals(HttpStatusCode.BadRequest, response.status, url)
            assertEquals("invalid_query", Json.parseToJsonElement(response.bodyAsText()).jsonObject.string("code"), url)
        }
        assertTrue(harness.calls.isEmpty())

        assertEquals(HttpStatusCode.OK, client.get("/api/v1/geocode?q=%20" + "a".repeat(200) + "%20") { bearer() }.status)
    }

    @Test
    fun `missing or invalid token is a 401 and nominatim is not called`() = geocodeTest { harness ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/geocode?q=Charleroi").status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/v1/geocode?q=Charleroi") { bearerAuth("not-a-jwt") }.status,
        )
        assertTrue(harness.calls.isEmpty())
    }

    @Test
    fun `concurrent different queries hit nominatim at least one second apart`() = geocodeTest { harness ->
        val statuses = coroutineScope {
            listOf("Charleroi", "Waterloo").map { q ->
                async { client.get("/api/v1/geocode?q=$q") { bearer() }.status }
            }.awaitAll()
        }

        assertEquals(listOf(HttpStatusCode.OK, HttpStatusCode.OK), statuses)
        assertEquals(2, harness.calls.size)
        val gap = (harness.calls[1].atNanos - harness.calls[0].atNanos).nanoseconds
        assertTrue(gap >= 1.seconds, "calls to Nominatim were only $gap apart")
    }

    @Test
    fun `beyond 10 queued requests, the next ones are rejected at once as busy`() = geocodeTest(
        minInterval = 10.milliseconds,
        maxWait = 30.seconds,
        nominatim = { delay(300.milliseconds); call.respondJson(fixture) },
    ) { harness ->
        val responses = coroutineScope {
            (1..12).map { i -> async { client.get("/api/v1/geocode?q=place$i") { bearer() } } }.awaitAll()
        }

        val (busy, served) = responses.partition { it.status == HttpStatusCode.ServiceUnavailable }
        assertEquals(List(10) { HttpStatusCode.OK }, served.map { it.status })
        assertEquals(2, busy.size)
        busy.forEach { assertBusy(it) }
        assertEquals(10, harness.calls.size)
    }

    @Test
    fun `request waiting longer than the max wait is busy and never calls nominatim`() = geocodeTest(
        maxWait = 300.milliseconds,
        nominatim = { delay(1.seconds); call.respondJson(fixture) },
    ) { harness ->
        val (slow, late) = coroutineScope {
            val slow = async { client.get("/api/v1/geocode?q=Charleroi") { bearer() } }
            delay(100.milliseconds)
            val late = async { client.get("/api/v1/geocode?q=Waterloo") { bearer() } }
            slow.await() to late.await()
        }

        assertEquals(HttpStatusCode.OK, slow.status)
        assertBusy(late)
        delay(1.5.seconds) // le créneau suivant serait passé : rien ne doit partir pour Waterloo
        assertEquals(listOf("Charleroi"), harness.calls.map { it.parameters["q"] })
        assertNull(harness.cache.entries["waterloo"])
    }

    @Test
    fun `identical simultaneous requests call nominatim once, the others read the cache in their turn`() = geocodeTest(
        nominatim = { delay(500.milliseconds); call.respondJson(fixture) },
    ) { harness ->
        val started = System.nanoTime()
        val responses = coroutineScope {
            (1..3).map { async { client.get("/api/v1/geocode?q=Corfou%20Gr%C3%A8ce") { bearer() } } }.awaitAll()
        }

        assertEquals(List(3) { HttpStatusCode.OK }, responses.map { it.status })
        assertEquals(1, responses.map { it.bodyAsText() }.toSet().size)
        assertEquals(1, harness.calls.size)
        // Un tour servi par le cache ne consomme pas le créneau d'1 s : sinon plus de 2,5 s au total.
        assertTrue(System.nanoTime() - started < 1.5.seconds.inWholeNanoseconds)
    }

    // --- Harnais ---------------------------------------------------------------------------------------------------

    private class NominatimCall(val parameters: Parameters, val userAgent: String?, val atNanos: Long)

    private class Harness(val calls: List<NominatimCall>, val cache: InMemoryGeocodeCache, val clock: MutableClock)

    /** [nominatim] reçoit l'index de l'appel au faux serveur (0 pour le premier). */
    private fun geocodeTest(
        timeout: Duration = 5.seconds,
        minInterval: Duration = 1.seconds,
        maxWait: Duration = 10.seconds,
        nominatim: suspend RoutingContext.(index: Int) -> Unit = { call.respondJson(fixture) },
        block: suspend ApplicationTestBuilder.(Harness) -> Unit,
    ) = testApplication {
        // Config minimale : ne charge pas application.yaml (qui exige les variables d'environnement).
        environment {
            config = MapApplicationConfig(
                "jwt.secret" to SECRET,
                "jwt.realm" to "test",
                "oauth2.github.client-id" to "unused",
                "oauth2.github.client-secret" to "unused",
                "oauth2.github.redirect-uri" to "http://localhost/unused",
            )
        }

        val calls = CopyOnWriteArrayList<NominatimCall>()
        externalServices {
            hosts(NOMINATIM_URL) {
                routing {
                    get("/search") {
                        val index = synchronized(calls) {
                            calls += NominatimCall(call.request.queryParameters, call.request.headers[HttpHeaders.UserAgent], System.nanoTime())
                            calls.size - 1
                        }
                        nominatim(index)
                    }
                }
            }
        }

        val http = createClient { }
        val harness = Harness(calls, InMemoryGeocodeCache(), MutableClock())
        val service = GeocodeService(
            nominatim = NominatimClient(http, NominatimConfig(NOMINATIM_URL, "dev@escapin.test", "9.9.9", timeout)),
            cache = harness.cache,
            throttle = NominatimThrottle(minInterval = minInterval, maxWait = maxWait),
            clock = harness.clock,
        )

        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity(http, jwtService, InMemorySessionRevocationStore())
            configureRateLimiting()
            routing {
                route("/api/v1") { geocodeRoutes(service) }
            }
        }

        block(harness)
    }

    private fun HttpRequestBuilder.bearer() = bearerAuth(jwtService.generateAccessToken(userId = 1, sessionId = 1))

    private suspend fun assertUnavailable(response: HttpResponse) {
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals("""{"error":"GEOCODER_UNAVAILABLE"}""", response.bodyAsText())
    }

    private suspend fun assertBusy(response: HttpResponse) {
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertEquals("""{"error":"GEOCODER_BUSY"}""", response.bodyAsText())
        assertEquals("5", response.headers[HttpHeaders.RetryAfter])
    }

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.content

    private companion object {
        const val SECRET = "test-secret-that-is-at-least-32-bytes"
        const val NOMINATIM_URL = "http://nominatim.test"
        val jwtService = JwtService(SECRET, "https://escapin.app/", "escapin-app")

        suspend fun io.ktor.server.application.ApplicationCall.respondJson(body: String) =
            respondText(body, ContentType.Application.Json)
    }
}

/** Cache en mémoire, même contrat que [GeocodeCacheRepository]. */
class InMemoryGeocodeCache : GeocodeCache {
    val entries = ConcurrentHashMap<String, CachedGeocode>()

    override suspend fun find(key: String) = entries[key]

    override suspend fun save(key: String, results: List<GeocodeResult>, createdAt: Instant) {
        entries[key] = CachedGeocode(results, createdAt)
    }
}

class MutableClock(private var now: Instant = Instant.parse("2026-12-09T12:00:00Z")) : Clock() {
    fun advance(duration: JavaDuration) {
        now = now.plus(duration)
    }

    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
}
