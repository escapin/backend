/** Tests for Nominatim answer parsing: labels, duplicates, distance and bad data. */
package features.geocoding

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class NominatimParsingTest {
    @Suppress("LongParameterList")
    private fun place(
        lat: String,
        lon: String,
        displayName: String,
        name: String? = null,
        address: String? = null,
        boundingBox: String = """["0.0","1.0","0.0","1.0"]""",
        addressType: String = "city",
    ): String {
        val nameField = name?.let { """"name":"$it",""" }.orEmpty()
        val addressField = address?.let { ""","address":$it""" }.orEmpty()
        return """{"lat":"$lat","lon":"$lon","boundingbox":$boundingBox,"display_name":"$displayName",$nameField"addresstype":"$addressType"$addressField}"""
    }

    private fun parse(vararg places: String) = parseSearchResponse(places.joinToString(",", "[", "]"))

    @Test
    fun `simple city`() {
        val result = parse(
            place(
                "50.4108", "4.4446", "Charleroi, Hainaut, Belgique", name = "Charleroi",
                address = """{"city":"Charleroi","state":"Hainaut","country":"Belgique","country_code":"be"}""",
                boundingBox = """["50.3","50.5","4.3","4.6"]""",
            ),
        ).single()
        assertEquals("Charleroi", result.name)
        assertEquals("Charleroi, Belgique", result.label)
        assertEquals("BE", result.countryCode)
        assertEquals("city", result.type)
        assertEquals(50.4108, result.lat)
        assertEquals(4.4446, result.lon)
        assertEquals(BoundingBox(minLat = 50.3, maxLat = 50.5, minLon = 4.3, maxLon = 4.6), result.boundingBox)
    }

    @Test
    fun `street address without name uses street and number`() {
        val result = parse(
            place(
                "50.41", "4.44", "21, Rue Trieu Kaisin, Charleroi, Belgique", name = "",
                address = """{"house_number":"21","road":"Rue Trieu Kaisin","city":"Charleroi","country":"Belgique","country_code":"be"}""",
                addressType = "building",
            ),
        ).single()
        assertEquals("Rue Trieu Kaisin 21", result.name)
        assertEquals("Rue Trieu Kaisin 21, Charleroi, Belgique", result.label)
    }

    @Test
    fun `island is added as context when it differs from the name`() {
        val result = parse(
            place(
                "39.67", "19.70", "Paleokastritsa, Corfou, Grece", name = "Paleokastritsa",
                address = """{"village":"Paleokastritsa","island":"Corfou","country":"Grece","country_code":"gr"}""",
            ),
        ).single()
        assertEquals("Paleokastritsa, Corfou, Grece", result.label)
    }

    @Test
    fun `without address the label is the display name and the name is its first part`() {
        val result = parse(place("1.0", "2.0", "Somewhere, Far, Away")).single()
        assertEquals("Somewhere", result.name)
        assertEquals("Somewhere, Far, Away", result.label)
        assertEquals(null, result.countryCode)
    }

    @Test
    fun `candidates closer than 10 km to a better one are dropped`() {
        val results = parse(
            place("39.6243", "19.9217", "Corfu, Grece", name = "Corfu", address = """{"island":"Corfu","country":"Grece","country_code":"gr"}"""),
            place("39.6200", "19.9100", "Corfu Town, Grece", name = "Corfu Town", address = """{"town":"Corfu Town","country":"Grece","country_code":"gr"}"""),
            place("50.4108", "4.4446", "Charleroi, Belgique", name = "Charleroi", address = """{"city":"Charleroi","country":"Belgique","country_code":"be"}"""),
        )
        assertEquals(listOf("Corfu", "Charleroi"), results.map { it.name })
    }

    @Test
    fun `nominatim order is kept`() {
        val results = parse(
            place("10.0", "10.0", "B place", name = "B place"),
            place("20.0", "20.0", "A place", name = "A place"),
        )
        assertEquals(listOf("B place", "A place"), results.map { it.name })
    }

    @Test
    fun `same labels far apart get the region`() {
        val iowa = place(
            "42.49", "-92.34", "Waterloo, Iowa, US", name = "Waterloo",
            address = """{"city":"Waterloo","state":"Iowa","country":"Etats-Unis","country_code":"us"}""",
        )
        val illinois = place(
            "38.33", "-90.15", "Waterloo, Illinois, US", name = "Waterloo",
            address = """{"city":"Waterloo","state":"Illinois","country":"Etats-Unis","country_code":"us"}""",
        )
        val labels = parse(iowa, illinois).map { it.label }
        assertEquals(listOf("Waterloo, Iowa, Etats-Unis", "Waterloo, Illinois, Etats-Unis"), labels)
    }

    @Test
    fun `labels stay unique when the region is the same too`() {
        val a = place("42.0", "-92.0", "Springfield, North, A", name = "Springfield", address = """{"city":"Springfield","state":"X","country":"Y","country_code":"us"}""")
        val b = place("38.0", "-90.0", "Springfield, South, B", name = "Springfield", address = """{"city":"Springfield","state":"X","country":"Y","country_code":"us"}""")
        val labels = parse(a, b).map { it.label }
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test
    fun `empty answer gives an empty list`() {
        assertEquals(emptyList(), parseSearchResponse("[]"))
    }

    @Test
    fun `broken data is rejected`() {
        assertFails { parseSearchResponse("not json") }
        assertFails { parseSearchResponse("""{"error":"oops"}""") }
        assertFails { parse(place("1.0", "2.0", "X", boundingBox = """["0","1","0"]""")) }
        assertFails { parse(place("abc", "2.0", "X")) }
        assertFails { parse(place("NaN", "2.0", "X")) }
        assertFails { parse(place("1.0", "Infinity", "X")) }
    }

    @Test
    fun `distance between Paris and London is about 344 km`() {
        val paris = result(48.8566, 2.3522)
        val london = result(51.5074, -0.1278)
        assertTrue(kotlin.math.abs(distanceKm(paris, london) - 343.6) < 3.0)
    }

    @Test
    fun `distance is zero for the same point and symmetric`() {
        val a = result(10.0, 20.0)
        val b = result(-30.0, 100.0)
        assertEquals(0.0, distanceKm(a, a))
        assertEquals(distanceKm(a, b), distanceKm(b, a), 1e-9)
    }

    private fun result(lat: Double, lon: Double) =
        GeocodeResult("l", "n", lat, lon, BoundingBox(0.0, 0.0, 0.0, 0.0), "city", null)
}
