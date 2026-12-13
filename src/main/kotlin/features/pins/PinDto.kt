package features.pins

import database.tables.Visibility
import features.friendList.Friend
import features.media.MediaDto
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

/**
 * Corps de POST /pins (page "Nouveau pin").
 * [place] / [countryCode] / [latitude] / [longitude] : repris du résultat GET /geocode choisi (ou du marqueur déplacé).
 * [mediaIds] : médias `pin_photo` déjà uploadés via POST /media, dans l'ordre d'affichage.
 */
@Serializable
data class CreatePinRequest(
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val place: String? = null,
    val countryCode: String? = null,
    val pinDate: String? = null,
    val description: String? = null,
    val participantIds: List<Long> = emptyList(),
    val mediaIds: List<String> = emptyList(),
    val visibility: String = Visibility.FRIENDS.db,
)

data class NewPin(
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val place: String?,
    val countryCode: String?,
    val pinDate: LocalDate,
    val description: String?,
    val participantIds: List<Long>,
    val mediaIds: List<UUID>,
    val visibility: Visibility,
)

@Serializable
data class PinDto(
    val id: Long,
    val owner: Friend,
    val title: String,
    val description: String?,
    val place: String?,
    val countryCode: String?,
    val latitude: Double,
    val longitude: Double,
    val pinDate: String,
    val visibility: String,
    val favorite: Boolean,
    val createdAt: String,
    val participants: List<Friend>,
    val photos: List<MediaDto>,
)
