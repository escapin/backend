package common

import java.util.UUID

fun String?.toUuidOrNull(): UUID? {
    if (this == null) return null

    return try {
        UUID.fromString(this)

    } catch (_: IllegalArgumentException) {
        null
    }
}
