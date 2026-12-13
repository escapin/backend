package database

import io.r2dbc.spi.R2dbcDataIntegrityViolationException
import io.r2dbc.spi.R2dbcNonTransientResourceException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tests for SQLSTATE detection (unique violation and connection failure) */

class ErrorsTest {
    @Test
    fun `unique violation is detected`() {
        assertTrue(R2dbcDataIntegrityViolationException("duplicate", "23505").isUniqueViolation())
    }

    @Test
    fun `unique violation is found inside wrapped exceptions`() {
        val wrapped = RuntimeException("outer", IllegalStateException("middle", R2dbcDataIntegrityViolationException("dup", "23505")))
        assertTrue(wrapped.isUniqueViolation())
    }

    @Test
    fun `other integrity errors are not unique violations`() {
        assertFalse(R2dbcDataIntegrityViolationException("foreign key", "23503").isUniqueViolation())
        assertFalse(RuntimeException("plain").isUniqueViolation())
    }

    @Test
    fun `connection errors are detected by SQLSTATE class 08`() {
        assertTrue(R2dbcNonTransientResourceException("down", "08006").isConnectionFailure())
        assertTrue(RuntimeException("outer", R2dbcNonTransientResourceException("refused", "08001")).isConnectionFailure())
    }

    @Test
    fun `other errors are not connection failures`() {
        assertFalse(R2dbcDataIntegrityViolationException("dup", "23505").isConnectionFailure())
        assertFalse(RuntimeException("plain").isConnectionFailure())
    }
}
