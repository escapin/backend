package features.geocoding

import common.ApiException
import io.ktor.http.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GeocodeQueryTest {

    @Test
    fun `normalization trims, lowercases, collapses spaces and strips accents`() {
        assertEquals("corfou grece", normalizeQuery("Corfou  Grèce "))
        assertEquals("corfou grece", normalizeQuery("\tCORFOU \n grèce"))
        assertEquals("liege", normalizeQuery("Liège"))
        assertEquals("sao paulo", normalizeQuery("São Paulo"))
        assertEquals("zurich", normalizeQuery("ZÜRICH"))
        assertEquals("rue trieu kaisin 21 charleroi", normalizeQuery("rue Trieu Kaisin 21 Charleroi"))
    }

    @Test
    fun `cache key is the normalized query only`() {
        val query = GeocodeQuery.parse("Corfou  Grèce ")
        assertEquals("corfou grece", query.cacheKey)
        assertEquals(GeocodeQuery.parse("corfou grece").cacheKey, query.cacheKey)
        assertEquals(GeocodeQuery.parse("CORFOU GRÈCE").cacheKey, query.cacheKey)
    }

    @Test
    fun `query is trimmed and kept as typed for nominatim`() {
        assertEquals("Corfou  Grèce", GeocodeQuery.parse("  Corfou  Grèce ").text)
    }

    @Test
    fun `length is checked after trim, between 2 and 200 characters`() {
        GeocodeQuery.parse("ab")
        GeocodeQuery.parse("é".repeat(200))

        assertInvalid(null, "required")
        assertInvalid("", "required")
        assertInvalid("    ", "required")
        assertInvalid(" a ", "too_short")
        assertInvalid("a".repeat(201), "too_long")
    }

    private fun assertInvalid(q: String?, code: String) {
        val error = assertFailsWith<ApiException> { GeocodeQuery.parse(q) }
        assertEquals(HttpStatusCode.BadRequest, error.status)
        assertEquals("invalid_query", error.code)
        assertEquals(code, error.errors?.single()?.code)
    }
}
