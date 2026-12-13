package database.tables

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/** Réponses Nominatim déjà converties, indexées par requête normalisée (+ viewbox). */
object GeocodeCacheEntries : Table("geocode_cache") {
    val queryNormalized = text("query_normalized")
    val results = jsonb("results")
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(queryNormalized)
}
