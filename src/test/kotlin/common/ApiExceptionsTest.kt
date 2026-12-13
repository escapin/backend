package common

import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Tests for API error types and UUID parsing */

class ApiExceptionsTest {
    @Test
    fun `validation exception is 422 and keeps field errors`() {
        val error = FieldError("pseudo", "invalid_format", "bad")
        val e = ValidationException(listOf(error))
        assertEquals(HttpStatusCode.UnprocessableEntity, e.status)
        assertEquals("validation_failed", e.code)
        assertEquals(listOf(error), e.errors)
    }

    @Test
    fun `conflict, unauthorized and not found use the right status`() {
        assertEquals(HttpStatusCode.Conflict, ConflictException("c", "m").status)
        assertEquals(HttpStatusCode.Unauthorized, UnauthorizedException("c", "m").status)
        assertEquals(HttpStatusCode.NotFound, NotFoundException("c", "m").status)
    }

    @Test
    fun `toUuidOrNull accepts only real uuids`() {
        assertNotNull("123e4567-e89b-12d3-a456-426614174000".toUuidOrNull())
        assertNull("not-a-uuid".toUuidOrNull())
        assertNull("".toUuidOrNull())
        assertNull((null as String?).toUuidOrNull())
    }
}
