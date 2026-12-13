package features.geocoding

import database.tables.GeocodeCacheEntries
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.upsert
import java.time.Instant
import java.time.ZoneOffset

/** Reads and writes cached geocoding results in PostgreSQL */

data class CachedGeocode(val results: List<GeocodeResult>, val createdAt: Instant)

interface GeocodeCache {
    suspend fun find(key: String): CachedGeocode?

    suspend fun save(key: String, results: List<GeocodeResult>, createdAt: Instant)
}

private val resultsSerializer = ListSerializer(GeocodeResult.serializer())
private val cacheJson = Json { ignoreUnknownKeys = true }

class GeocodeCacheRepository(private val database: R2dbcDatabase) : GeocodeCache {
    override suspend fun find(key: String): CachedGeocode? = suspendTransaction(database) {
        GeocodeCacheEntries.selectAll()
            .where { GeocodeCacheEntries.queryNormalized eq key }
            .firstOrNull()
            ?.let {
                CachedGeocode(
                    results = cacheJson.decodeFromString(resultsSerializer, it[GeocodeCacheEntries.results]),
                    createdAt = it[GeocodeCacheEntries.createdAt].toInstant(),
                )
            }
    }

    override suspend fun save(key: String, results: List<GeocodeResult>, createdAt: Instant) {
        suspendTransaction(database) {
            GeocodeCacheEntries.upsert {
                it[queryNormalized] = key
                it[GeocodeCacheEntries.results] = cacheJson.encodeToString(resultsSerializer, results)
                it[GeocodeCacheEntries.createdAt] = createdAt.atOffset(ZoneOffset.UTC)
            }
        }
    }
}
