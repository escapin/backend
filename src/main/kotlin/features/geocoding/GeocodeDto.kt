package features.geocoding

import kotlinx.serialization.Serializable

/**
 * [name] : nom court du lieu ("Charleroi", "Rue Trieu Kaisin 21"), à afficher en titre.
 * [label] : nom + contexte ("Rue Trieu Kaisin 21, Charleroi, Belgique"), distinct entre les candidats d'une même réponse.
 */
@Serializable
data class GeocodeResult(
    val label: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val boundingBox: BoundingBox,
    val type: String,
    val countryCode: String?,
)

@Serializable
data class BoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
)

@Serializable
data class GeocodeErrorResponse(val error: String)
