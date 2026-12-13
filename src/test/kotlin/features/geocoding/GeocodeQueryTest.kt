package features.geocoding

import common.ApiException
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** Tests for geocoding query validation and the cache key */

class GeocodeQueryTest {
    private fun errorCode(q: String?): String {
        val e = assertFailsWith<ApiException> { GeocodeQuery.parse(q) }
        assertEquals(HttpStatusCode.BadRequest, e.status)
        assertEquals("invalid_query", e.code)
        return e.errors!!.single().code
    }

    @Test
    fun `text is trimmed`() {
        assertEquals("Corfu", GeocodeQuery.parse("  Corfu ").text)
    }

    @Test
    fun `missing or blank text is required`() {
        assertEquals("required", errorCode(null))
        assertEquals("required", errorCode("    "))
    }

    @Test
    fun `length limits`() {
        assertEquals("too_short", errorCode("a"))
        assertEquals("too_long", errorCode("a".repeat(201)))
        GeocodeQuery.parse("ab")
        GeocodeQuery.parse("a".repeat(200))
    }

    @Test
    fun `length counts characters and not UTF-16 units`() {
        GeocodeQuery.parse("\ud83d\ude00".repeat(2))
        assertEquals("too_short", errorCode("\ud83d\ude00"))
    }

    @Test
    fun `cache key ignores case, accents and extra spaces`() {
        assertEquals("corfou grece", normalizeQuery("  Corfou   Gr\u00e8ce "))
        assertEquals(normalizeQuery("CORFOU grece"), GeocodeQuery.parse("Corfou  Gr\u00e8ce").cacheKey)
    }

    @Test
    fun `different places have different cache keys`() {
        assertNotEquals(normalizeQuery("Waterloo Belgium"), normalizeQuery("Waterloo Iowa"))
    }
}
