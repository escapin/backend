package features.pins

import common.FieldError
import common.ValidationException
import database.tables.Visibility
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests for pin creation rules: text, coordinates, date, visibility, participants and photos */

class PinValidatorTest {
    private val today = LocalDate.of(2026, 12, 13)

    private fun request(
        title: String = "Sunset in Corfu",
        latitude: Double = 39.62,
        longitude: Double = 19.92,
        place: String? = null,
        countryCode: String? = null,
        pinDate: String? = null,
        description: String? = null,
        participantIds: List<Long> = emptyList(),
        mediaIds: List<String> = emptyList(),
        visibility: String = "friends",
    ) = CreatePinRequest(title, latitude, longitude, place, countryCode, pinDate, description, participantIds, mediaIds, visibility)

    private fun errorsOf(request: CreatePinRequest): List<FieldError> =
        assertFailsWith<ValidationException> { PinValidator.validate(request, today) }.errors.orEmpty()

    private fun List<FieldError>.has(field: String, code: String) = any { it.field == field && it.code == code }

    @Test
    fun `minimal request uses today and friends visibility`() {
        val pin = PinValidator.validate(request(), today)
        assertEquals(today, pin.pinDate)
        assertEquals(Visibility.FRIENDS, pin.visibility)
        assertNull(pin.place)
        assertNull(pin.description)
    }

    @Test
    fun `texts are trimmed and empty texts become null`() {
        val pin = PinValidator.validate(request(title = "  Hello  ", place = "   ", description = " text "), today)
        assertEquals("Hello", pin.title)
        assertNull(pin.place)
        assertEquals("text", pin.description)
    }

    @Test
    fun `title rules`() {
        assertTrue(errorsOf(request(title = "   ")).has("title", "required"))
        assertTrue(errorsOf(request(title = "a".repeat(101))).has("title", "invalid_format"))
        assertTrue(errorsOf(request(title = "bad\u0000title")).has("title", "invalid_format"))
        PinValidator.validate(request(title = "a".repeat(100)), today)
    }

    @Test
    fun `description may contain new lines but not other control characters`() {
        PinValidator.validate(request(description = "line 1\nline 2\tend"), today)
        assertTrue(errorsOf(request(description = "bad\u0007")).has("description", "invalid_format"))
        assertTrue(errorsOf(request(description = "a".repeat(2001))).has("description", "invalid_format"))
    }

    @Test
    fun `coordinates must be finite and in range`() {
        assertTrue(errorsOf(request(latitude = 90.1)).has("latitude", "out_of_range"))
        assertTrue(errorsOf(request(latitude = -90.1)).has("latitude", "out_of_range"))
        assertTrue(errorsOf(request(longitude = 180.1)).has("longitude", "out_of_range"))
        assertTrue(errorsOf(request(latitude = Double.NaN)).has("latitude", "out_of_range"))
        assertTrue(errorsOf(request(longitude = Double.POSITIVE_INFINITY)).has("longitude", "out_of_range"))
        PinValidator.validate(request(latitude = 90.0, longitude = -180.0), today)
    }

    @Test
    fun `country code is normalized to lowercase`() {
        assertEquals("be", PinValidator.validate(request(countryCode = " BE "), today).countryCode)
        assertNull(PinValidator.validate(request(countryCode = "  "), today).countryCode)
        assertTrue(errorsOf(request(countryCode = "bel")).has("countryCode", "invalid_format"))
        assertTrue(errorsOf(request(countryCode = "b1")).has("countryCode", "invalid_format"))
    }

    @Test
    fun `date rules`() {
        assertEquals(LocalDate.of(2026, 1, 2), PinValidator.validate(request(pinDate = "2026-01-02"), today).pinDate)
        assertEquals(today.plusDays(1), PinValidator.validate(request(pinDate = "2026-12-14"), today).pinDate)
        assertTrue(errorsOf(request(pinDate = "2026-12-15")).has("pinDate", "in_future"))
        assertTrue(errorsOf(request(pinDate = "13/12/2026")).has("pinDate", "invalid_format"))
        assertTrue(errorsOf(request(pinDate = "2026-02-30")).has("pinDate", "invalid_format"))
    }

    @Test
    fun `visibility must be known`() {
        assertEquals(Visibility.PRIVATE, PinValidator.validate(request(visibility = "private"), today).visibility)
        assertEquals(Visibility.PUBLIC, PinValidator.validate(request(visibility = "public"), today).visibility)
        assertTrue(errorsOf(request(visibility = "everyone")).has("visibility", "invalid"))
        assertTrue(errorsOf(request(visibility = "PRIVATE")).has("visibility", "invalid"))
    }

    @Test
    fun `participants are deduplicated and limited to 20`() {
        assertEquals(listOf(1L, 2L), PinValidator.validate(request(participantIds = listOf(1, 2, 1, 2)), today).participantIds)
        PinValidator.validate(request(participantIds = (1L..20L).toList()), today)
        assertTrue(errorsOf(request(participantIds = (1L..21L).toList())).has("participantIds", "too_many"))
    }

    @Test
    fun `media ids must be uuids, unique and limited to 10`() {
        val id = UUID.randomUUID()
        val pin = PinValidator.validate(request(mediaIds = listOf(id.toString(), id.toString())), today)
        assertEquals(listOf(id), pin.mediaIds)
        assertTrue(errorsOf(request(mediaIds = listOf("nope"))).has("mediaIds", "invalid"))
        val eleven = List(11) { UUID.randomUUID().toString() }
        assertTrue(errorsOf(request(mediaIds = eleven)).has("mediaIds", "too_many"))
    }

    @Test
    fun `media order is kept`() {
        val ids = List(3) { UUID.randomUUID() }
        val pin = PinValidator.validate(request(mediaIds = ids.map { it.toString() }), today)
        assertEquals(ids, pin.mediaIds)
    }
}
