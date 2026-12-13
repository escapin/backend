package features.geocoding

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Deux candidats à moins de cette distance désignent le même lieu (ex. l'île de Corfou et la ville de Corfou). */
const val DUPLICATE_DISTANCE_KM = 10.0

private const val EARTH_RADIUS_KM = 6371.0

private val nominatimJson = Json { ignoreUnknownKeys = true }

/** Un résultat de `/search?format=jsonv2&addressdetails=1`. Coordonnées et bounding box arrivent en string. */
@Serializable
internal data class NominatimPlace(
    val lat: String,
    val lon: String,
    @SerialName("boundingbox") val boundingBox: List<String>,
    @SerialName("display_name") val displayName: String,
    val name: String? = null,
    @SerialName("addresstype") val addressType: String? = null,
    val type: String? = null,
    val address: NominatimAddress? = null,
)

@Serializable
internal data class NominatimAddress(
    @SerialName("house_number") val houseNumber: String? = null,
    val road: String? = null,
    val city: String? = null,
    val town: String? = null,
    val village: String? = null,
    val island: String? = null,
    val state: String? = null,
    val country: String? = null,
    @SerialName("country_code") val countryCode: String? = null,
) {
    val street get() = road?.let { listOfNotNull(it, houseNumber).joinToString(" ") }
    val locality get() = city ?: town ?: village
}

private class Candidate(val place: NominatimPlace, val result: GeocodeResult)

/**
 * Garde l'ordre de Nominatim (pertinence), retire les doublons à moins de [DUPLICATE_DISTANCE_KM] du candidat
 * mieux classé, puis rend les labels distincts. Lève une exception si la réponse ne respecte pas le format attendu.
 */
internal fun parseSearchResponse(body: String): List<GeocodeResult> {
    val candidates = nominatimJson.decodeFromString<List<NominatimPlace>>(body).map { Candidate(it, it.toGeocodeResult()) }
    return disambiguateLabels(dropNearbyDuplicates(candidates))
}

internal fun NominatimPlace.toGeocodeResult(): GeocodeResult {
    require(boundingBox.size == 4) { "boundingbox must have 4 values, got ${boundingBox.size}" }
    // Ordre Nominatim : [minLat, maxLat, minLon, maxLon]
    val (minLat, maxLat, minLon, maxLon) = boundingBox.map { it.toCoordinate() }
    val placeName = placeName(name, address, displayName)

    return GeocodeResult(
        label = buildLabel(placeName, address, displayName),
        name = placeName,
        lat = lat.toCoordinate(),
        lon = lon.toCoordinate(),
        boundingBox = BoundingBox(minLat, maxLat, minLon, maxLon),
        type = addressType ?: type ?: "unknown",
        countryCode = address?.countryCode?.uppercase(Locale.ROOT),
    )
}

/**
 * `name` de Nominatim. Vide pour un bâtiment sans nom (adresse précise) : rue + numéro, sinon localité, île, région,
 * puis le premier élément de `display_name`.
 */
internal fun placeName(name: String?, address: NominatimAddress?, displayName: String): String =
    name?.trim()?.takeIf { it.isNotEmpty() }
        ?: address?.let { it.street ?: it.locality ?: it.island ?: it.state }?.takeIf { it.isNotBlank() }
        ?: displayName.substringBefore(',').trim().ifEmpty { displayName }

/**
 * Nom, puis la localité (ou l'île) si elle diffère du nom, puis le pays : "Rue Trieu Kaisin 21, Charleroi, Belgique",
 * "Paleokastritsa, Corfou, Grèce", "Charleroi, Belgique". [withRegion] insère la région avant le pays, pour départager
 * deux homonymes d'un même pays ("Waterloo, Iowa, États-Unis"). Sans `address` : `display_name`.
 */
internal fun buildLabel(name: String, address: NominatimAddress?, displayName: String, withRegion: Boolean = false): String {
    if (address == null) return displayName

    val context = listOfNotNull(address.locality, address.island).firstOrNull { !it.equals(name, ignoreCase = true) }
    val region = address.state.takeIf { withRegion }
    return listOfNotNull(name, context, region, address.country)
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .joinToString(", ")
}

private fun dropNearbyDuplicates(candidates: List<Candidate>): List<Candidate> =
    candidates.fold(emptyList()) { kept, candidate ->
        val duplicate = kept.any { distanceKm(it.result, candidate.result) < DUPLICATE_DISTANCE_KM }
        if (duplicate) kept else kept + candidate
    }

/** Homonymes restants (plus de 10 km d'écart) : ajoute la région, et en dernier recours le `display_name` complet. */
private fun disambiguateLabels(candidates: List<Candidate>): List<GeocodeResult> {
    val withRegion = relabelDuplicates(candidates.map { it.result }) { i, result ->
        val place = candidates[i].place
        result.copy(label = buildLabel(result.name, place.address, place.displayName, withRegion = true))
    }
    return relabelDuplicates(withRegion) { i, result -> result.copy(label = candidates[i].place.displayName) }
}

private fun relabelDuplicates(results: List<GeocodeResult>, relabel: (Int, GeocodeResult) -> GeocodeResult): List<GeocodeResult> {
    val duplicated = results.groupingBy { it.label }.eachCount().filterValues { it > 1 }.keys
    return results.mapIndexed { i, result -> if (result.label in duplicated) relabel(i, result) else result }
}

/** Distance orthodromique (haversine) entre les deux points renvoyés par Nominatim. */
internal fun distanceKm(a: GeocodeResult, b: GeocodeResult): Double {
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
    return 2 * EARTH_RADIUS_KM * asin(sqrt(h.coerceAtMost(1.0)))
}

// Double.parseDouble : point décimal quelle que soit la locale de la JVM (fr-BE utilise la virgule).
private fun String.toCoordinate(): Double {
    val value = trim().toDouble()
    require(value.isFinite()) { "Coordinate is not a finite number: $this" }
    return value
}
