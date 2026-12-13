package features.geocoding

import common.ApiException
import common.FieldError
import io.ktor.http.*
import java.text.Normalizer
import java.util.Locale

const val QUERY_MIN_LENGTH = 2
const val QUERY_MAX_LENGTH = 200

private val DIACRITICS = Regex("\\p{M}+")
private val WHITESPACE = Regex("\\s+")

/** Texte saisi par l'utilisateur (trimé), transmis tel quel à Nominatim. */
data class GeocodeQuery(val text: String) {

    val cacheKey: String
        get() = normalizeQuery(text)

    companion object {
        fun parse(q: String?): GeocodeQuery {
            val text = q?.trim().orEmpty()

            val length = text.codePointCount(0, text.length)
            val error = when {
                length == 0 -> FieldError("q", "required", "The 'q' parameter is required.")
                length < QUERY_MIN_LENGTH -> FieldError("q", "too_short", "'q' must be at least $QUERY_MIN_LENGTH characters.")
                length > QUERY_MAX_LENGTH -> FieldError("q", "too_long", "'q' must be at most $QUERY_MAX_LENGTH characters.")
                else -> null
            }
            if (error != null) {
                throw ApiException(HttpStatusCode.BadRequest, "invalid_query", "The geocoding query is invalid.", listOf(error))
            }

            return GeocodeQuery(text)
        }
    }
}

/** Clé de cache : trim, minuscules, espaces réduits, diacritiques retirés ("Corfou  Grèce " → "corfou grece"). */
fun normalizeQuery(raw: String): String =
    Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .replace(WHITESPACE, " ")
        .trim()
