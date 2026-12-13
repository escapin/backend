package features.pins

import common.ValidationException
import database.tables.Visibility
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PinValidatorTest {

    private val today = LocalDate.parse("2026-12-13")

    private fun request(
        title: String = "Rue Trieu Kaisin",
        latitude: Double = 50.4108,
        longitude: Double = 4.4446,
        countryCode: String? = "BE",
        pinDate: String? = null,
        mediaIds: List<String> = emptyList(),
        visibility: String = "friends",
    ) = CreatePinRequest(
        title = title,
        latitude = latitude,
        longitude = longitude,
        countryCode = countryCode,
        pinDate = pinDate,
        mediaIds = mediaIds,
        visibility = visibility,
    )

    private fun errorFields(block: () -> Unit) =
        assertFailsWith<ValidationException> { block() }.errors!!.map { it.field to it.code }

    @Test
    fun `valid request is trimmed and normalized`() {
        val mediaId = UUID.randomUUID()
        val pin = PinValidator.validate(
            request(title = "  Rue Trieu Kaisin ", mediaIds = listOf(mediaId.toString(), mediaId.toString()), visibility = "public"),
            today,
        )

        assertEquals("Rue Trieu Kaisin", pin.title)
        assertEquals("be", pin.countryCode)
        assertEquals(today, pin.pinDate)
        assertEquals(listOf(mediaId), pin.mediaIds)
        assertEquals(Visibility.PUBLIC, pin.visibility)
        assertNull(pin.description)
    }

    @Test
    fun `explicit date is kept`() {
        assertEquals(LocalDate.parse("2025-07-01"), PinValidator.validate(request(pinDate = "2025-07-01"), today).pinDate)
    }

    @Test
    fun `invalid fields are all reported`() {
        val errors = errorFields {
            PinValidator.validate(
                request(title = " ", latitude = 91.0, longitude = Double.NaN, countryCode = "BEL", pinDate = "13/12/2026", mediaIds = listOf("nope"), visibility = "everyone"),
                today,
            )
        }

        assertEquals(
            listOf(
                "title" to "required",
                "latitude" to "out_of_range",
                "longitude" to "out_of_range",
                "countryCode" to "invalid_format",
                "pinDate" to "invalid_format",
                "visibility" to "invalid",
                "mediaIds" to "invalid",
            ),
            errors,
        )
    }

    @Test
    fun `future date is rejected`() {
        assertEquals(listOf("pinDate" to "in_future"), errorFields { PinValidator.validate(request(pinDate = "2026-12-20"), today) })
    }
}
