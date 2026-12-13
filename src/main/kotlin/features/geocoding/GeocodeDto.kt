package features.geocoding

import kotlinx.serialization.Serializable

/** Models returned by the geocoding route */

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
