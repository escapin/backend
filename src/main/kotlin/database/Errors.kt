package database

import io.r2dbc.spi.R2dbcException

/** Helpers to detect unique violations and database connection failures */

private const val UNIQUE_VIOLATION = "23505"

// SQLSTATE class 08 means connection error
private const val CONNECTION_EXCEPTION_CLASS = "08"

fun Throwable.isUniqueViolation(): Boolean =
    generateSequence(this) { it.cause }.any { it is R2dbcException && it.sqlState == UNIQUE_VIOLATION }

fun Throwable.isConnectionFailure(): Boolean =
    generateSequence(this) { it.cause }.any { it is R2dbcException && it.sqlState?.startsWith(CONNECTION_EXCEPTION_CLASS) == true }
