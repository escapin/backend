package features.geocoding

import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.junit.Assume.assumeTrue
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Cache géocodage sur une vraie base PostgreSQL (schéma de database/init.sql).
 * Ignorés si TEST_DB_URL n'est pas défini, ex. : r2dbc:postgresql://postgres:test@localhost:5433/escapin
 * Chaque test utilise des clés uniques : rien n'est supprimé.
 */
class GeocodeCacheRepositoryTest {

    private lateinit var repository: GeocodeCacheRepository

    @BeforeTest
    fun setUp() {
        val url = System.getenv("TEST_DB_URL")
        assumeTrue("TEST_DB_URL not set: database tests skipped", !url.isNullOrBlank())
        repository = GeocodeCacheRepository(R2dbcDatabase.connect(url = url!!))
    }

    @Test
    fun `unknown key is a miss`() = runBlocking {
        assertNull(repository.find(uniqueKey()))
    }

    @Test
    fun `results round-trip through jsonb, including accents and null country`() = runBlocking {
        val key = uniqueKey()
        val createdAt = Instant.parse("2026-12-09T12:00:00Z")
        val results = listOf(
            GeocodeResult("Corfou, Grèce", "Corfou", 39.6249838, 19.9223461, BoundingBox(39.3725421, 39.8065938, 19.6227385, 20.1214913), "island", "GR"),
            GeocodeResult("Mer Ionienne", "Mer Ionienne", 38.0, 19.0, BoundingBox(-1.5, 1.5, -0.25, 0.25), "sea", null),
        )

        repository.save(key, results, createdAt)

        assertEquals(CachedGeocode(results, createdAt), repository.find(key))
    }

    @Test
    fun `empty result is cached`() = runBlocking {
        val key = uniqueKey()
        val createdAt = Instant.parse("2026-12-09T12:00:00Z")

        repository.save(key, emptyList(), createdAt)

        assertEquals(CachedGeocode(emptyList(), createdAt), repository.find(key))
    }

    @Test
    fun `saving an existing key overwrites results and created_at`() = runBlocking {
        val key = uniqueKey()
        repository.save(key, emptyList(), Instant.parse("2026-01-01T00:00:00Z"))

        val refreshed = listOf(GeocodeResult("Charleroi, Belgique", "Charleroi", 50.4108, 4.4446, BoundingBox(50.33, 50.49, 4.35, 4.53), "city", "BE"))
        val now = Instant.parse("2026-12-09T12:00:00Z")
        repository.save(key, refreshed, now)

        assertEquals(CachedGeocode(refreshed, now), repository.find(key))
    }

    private fun uniqueKey() = "test ${UUID.randomUUID()}"
}
