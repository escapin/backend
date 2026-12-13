package features.geocoding

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class NominatimParsingTest {

    private val corfou = javaClass.getResource("/nominatim/search-corfou-grece.json")!!.readText()
    private val waterloo = javaClass.getResource("/nominatim/search-waterloo.json")!!.readText()

    @Test
    fun `parses string coordinates whatever the JVM locale`() {
        // La machine de dev est en fr-BE : séparateur décimal = virgule.
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("fr-BE"))
        try {
            assertEquals(
                listOf(
                    GeocodeResult(
                        label = "Corfou, Grèce",
                        name = "Corfou",
                        lat = 39.6249838,
                        lon = 19.9223461,
                        boundingBox = BoundingBox(minLat = 39.3725421, maxLat = 39.8065938, minLon = 19.6227385, maxLon = 20.1214913),
                        type = "island",
                        countryCode = "GR",
                    ),
                ),
                parseSearchResponse(corfou),
            )
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `candidates closer than 10 km are duplicates, the best ranked one is kept`() {
        // Fixture Corfou : l'île puis la ville, à 0,1 km l'une de l'autre.
        assertEquals(listOf("island"), parseSearchResponse(corfou).map { it.type })

        val near = place(name = "A", lat = "50.0", lon = "4.0") + "," + place(name = "B", lat = "50.08", lon = "4.0")
        val far = place(name = "A", lat = "50.0", lon = "4.0") + "," + place(name = "B", lat = "50.1", lon = "4.0")
        assertEquals(listOf("A"), parseSearchResponse("[$near]").map { it.name }, "8.9 km apart")
        assertEquals(listOf("A", "B"), parseSearchResponse("[$far]").map { it.name }, "11.1 km apart")
    }

    @Test
    fun `homonyms keep Nominatim order and get distinct labels`() {
        val results = parseSearchResponse(waterloo)

        assertEquals(
            listOf("Waterloo, Belgique", "Waterloo, Canada", "Waterloo, Iowa, États-Unis", "Waterloo, New York, États-Unis"),
            results.map { it.label },
        )
        assertEquals(listOf("BE", "CA", "US", "US"), results.map { it.countryCode })
        assertTrue(results.all { it.name == "Waterloo" })
        assertEquals(50.717901, results[0].lat, "the Belgian town node is kept, not the boundary 1.2 km away")
    }

    @Test
    fun `identical labels that the region cannot separate fall back to display_name`() {
        val body = listOf(
            place(name = "Saint-Pierre", lat = "45.0", lon = "1.0", display = "Saint-Pierre, Corrèze, France", country = "France"),
            place(name = "Saint-Pierre", lat = "47.0", lon = "3.0", display = "Saint-Pierre, Yonne, France", country = "France"),
        ).joinToString(",", "[", "]")

        assertEquals(
            listOf("Saint-Pierre, Corrèze, France", "Saint-Pierre, Yonne, France"),
            parseSearchResponse(body).map { it.label },
        )
    }

    @Test
    fun `empty response is an empty list`() {
        assertEquals(emptyList(), parseSearchResponse("[]"))
    }

    @Test
    fun `malformed responses are rejected`() {
        assertFails { parseSearchResponse("""{"error":"Bad request"}""") }
        assertFails { parseSearchResponse("[${place(lat = "39,62")}]") }
        assertFails { parseSearchResponse("[${place(boundingBox = """["1","2","3"]""")}]") }
        assertFails { parseSearchResponse("<html>502 Bad Gateway</html>") }
    }

    @Test
    fun `name comes from Nominatim, else street and number, else locality`() {
        assertEquals("Gare de Charleroi-Central", placeName("Gare de Charleroi-Central", address("road" to "Square des Martyrs"), "x"))
        assertEquals("Rue Trieu Kaisin 21", placeName("", address("house_number" to "21", "road" to "Rue Trieu Kaisin", "city" to "Charleroi"), "x"))
        assertEquals("Rue Neuve", placeName(null, address("road" to "Rue Neuve", "city" to "Bruxelles"), "x"))
        assertEquals("Charleroi", placeName(null, address("city" to "Charleroi", "state" to "Hainaut"), "x"))
        assertEquals("Mer Ionienne", placeName(null, null, "Mer Ionienne, Grèce"))
    }

    @Test
    fun `label is the name, then the locality or island when different, then the country`() {
        fun label(name: String, vararg parts: Pair<String, String>) = buildLabel(name, address(*parts), "display name")

        assertEquals("Charleroi, Belgique", label("Charleroi", "city" to "Charleroi", "state" to "Hainaut", "country" to "Belgique"))
        assertEquals("Waterloo, Belgique", label("Waterloo", "town" to "Waterloo", "state" to "Brabant wallon", "country" to "Belgique"))
        assertEquals("Corfou, Grèce", label("Corfou", "island" to "Corfou", "state" to "Région des Îles Ioniennes", "country" to "Grèce"))
        assertEquals("Paleokastritsa, Corfou, Grèce", label("Paleokastritsa", "village" to "Paleokastritsa", "island" to "Corfou", "country" to "Grèce"))
        assertEquals(
            "Rue Trieu Kaisin 21, Charleroi, Belgique",
            label("Rue Trieu Kaisin 21", "house_number" to "21", "road" to "Rue Trieu Kaisin", "city" to "Charleroi", "country" to "Belgique"),
        )
        assertEquals("Gare de Charleroi-Central, Charleroi, Belgique", label("Gare de Charleroi-Central", "city" to "Charleroi", "country" to "Belgique"))
        assertEquals("Grèce", label("Grèce", "country" to "Grèce"))
    }

    @Test
    fun `label adds the region only when asked, and falls back to display_name without address`() {
        val iowa = address("city" to "Waterloo", "state" to "Iowa", "country" to "États-Unis")
        assertEquals("Waterloo, États-Unis", buildLabel("Waterloo", iowa, "x"))
        assertEquals("Waterloo, Iowa, États-Unis", buildLabel("Waterloo", iowa, "x", withRegion = true))
        assertEquals("Mer Ionienne", buildLabel("Mer Ionienne", null, "Mer Ionienne"))
    }

    private fun address(vararg parts: Pair<String, String>): NominatimAddress {
        val map = parts.toMap()
        return NominatimAddress(
            houseNumber = map["house_number"],
            road = map["road"],
            city = map["city"],
            town = map["town"],
            village = map["village"],
            island = map["island"],
            state = map["state"],
            country = map["country"],
        )
    }

    private fun place(
        name: String = "Corfou",
        lat: String = "39.62",
        lon: String = "19.92",
        boundingBox: String = """["1","2","3","4"]""",
        display: String = name,
        country: String = "Grèce",
    ) = """{"lat":"$lat","lon":"$lon","boundingbox":$boundingBox,"display_name":"$display","name":"$name",""" +
        """"address":{"city":"$name","country":"$country"}}"""
}
