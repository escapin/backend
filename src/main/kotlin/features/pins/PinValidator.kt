package features.pins

import common.FieldError
import common.ValidationException
import common.toUuidOrNull
import database.tables.Visibility
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Validates and cleans the pin creation request */

object PinValidator {
    const val TITLE_MAX_LENGTH = 100
    const val PLACE_MAX_LENGTH = 300
    const val DESCRIPTION_MAX_LENGTH = 2000
    const val MAX_PARTICIPANTS = 20
    const val MAX_PHOTOS = 10

    private val COUNTRY_CODE_REGEX = Regex("^[a-z]{2}$")
    private val CONTROL_CHARS = Regex("[\\p{Cc}&&[^\\n\\t]]")

    fun validate(request: CreatePinRequest, today: LocalDate = LocalDate.now()): NewPin {
        val errors = mutableListOf<FieldError>()

        val title = request.title.trim()
        when {
            title.isEmpty() -> errors += FieldError("title", "required", "Title is required.")
            title.length > TITLE_MAX_LENGTH || CONTROL_CHARS.containsMatchIn(title) ->
                errors += FieldError("title", "invalid_format", "Must be at most $TITLE_MAX_LENGTH characters, without control characters.")
        }

        if (!request.latitude.isFinite() || request.latitude !in -90.0..90.0) {
            errors += FieldError("latitude", "out_of_range", "Latitude must be between -90 and 90.")
        }
        if (!request.longitude.isFinite() || request.longitude !in -180.0..180.0) {
            errors += FieldError("longitude", "out_of_range", "Longitude must be between -180 and 180.")
        }

        val place = cleanText("place", request.place, PLACE_MAX_LENGTH, errors)
        val description = cleanText("description", request.description, DESCRIPTION_MAX_LENGTH, errors)

        val countryCode = request.countryCode?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (countryCode != null && !COUNTRY_CODE_REGEX.matches(countryCode)) {
            errors += FieldError("countryCode", "invalid_format", "Must be an ISO 3166-1 alpha-2 code (e.g. 'be').")
        }

        val pinDate = parseDate(request.pinDate, today, errors)

        val visibility = Visibility.entries.firstOrNull { it.db == request.visibility }
        if (visibility == null) {
            errors += FieldError("visibility", "invalid", "Must be one of: ${Visibility.entries.joinToString { it.db }}.")
        }

        val participantIds = request.participantIds.distinct()
        if (participantIds.size > MAX_PARTICIPANTS) {
            errors += FieldError("participantIds", "too_many", "At most $MAX_PARTICIPANTS participants.")
        }

        val mediaIds = request.mediaIds.distinct().map { it.toUuidOrNull() }
        if (mediaIds.any { it == null }) {
            errors += FieldError("mediaIds", "invalid", "Each media id must be a UUID.")
        }
        if (mediaIds.size > MAX_PHOTOS) {
            errors += FieldError("mediaIds", "too_many", "At most $MAX_PHOTOS photos.")
        }

        if (errors.isNotEmpty()) throw ValidationException(errors)
        return NewPin(
            title = title,
            latitude = request.latitude,
            longitude = request.longitude,
            place = place,
            countryCode = countryCode,
            pinDate = pinDate!!,
            description = description,
            participantIds = participantIds,
            mediaIds = mediaIds.map { it!! },
            visibility = visibility!!,
        )
    }

    private fun cleanText(field: String, value: String?, maxLength: Int, errors: MutableList<FieldError>): String? {
        val cleaned = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (cleaned.length > maxLength || CONTROL_CHARS.containsMatchIn(cleaned)) {
            errors += FieldError(field, "invalid_format", "Must be at most $maxLength characters, without control characters.")
            return null
        }
        return cleaned
    }

    private fun parseDate(raw: String?, today: LocalDate, errors: MutableList<FieldError>): LocalDate? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return today
        val date = try {
            LocalDate.parse(value)

        } catch (_: DateTimeParseException) {
            errors += FieldError("pinDate", "invalid_format", "Date must use the format YYYY-MM-DD.")
            return null
        }

        // One day of margin because the phone may use a later time zone
        if (date.isAfter(today.plusDays(1))) {
            errors += FieldError("pinDate", "in_future", "Date cannot be in the future.")
            return null
        }
        return date
    }
}
