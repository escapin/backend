package features.pins

import common.FieldError
import common.ValidationException
import features.friendList.FriendListRepository
import features.media.MediaService

/** Rules for creating and listing pins */

class PinService(
    private val repository: PinRepository,
    private val friendListRepository: FriendListRepository,
    private val mediaService: MediaService,
) {

    suspend fun create(userId: Long, request: CreatePinRequest): PinDto {
        val pin = PinValidator.validate(request)
        val errors = mutableListOf<FieldError>()

        if (pin.participantIds.isNotEmpty()) {
            val friendIds = friendListRepository.getAllFriends(userId).map { it.id }.toSet()
            if (!friendIds.containsAll(pin.participantIds)) {
                errors += FieldError("participantIds", "not_friend", "Participants must be in your friend list.")
            }
        }

        val attachable = repository.findAttachableMediaIds(userId, pin.mediaIds)
        if (!attachable.containsAll(pin.mediaIds)) {
            errors += FieldError("mediaIds", "invalid", "Each photo must be one of your unused 'pin_photo' uploads.")
        }

        if (errors.isNotEmpty()) throw ValidationException(errors)

        val pinId = repository.create(userId, pin)
        return toDtos(listOfNotNull(repository.findById(pinId))).single()
    }

    suspend fun getMyPins(userId: Long): List<PinDto> =
        toDtos(repository.findByOwner(userId))

    suspend fun getFriendsPins(userId: Long): List<PinDto> {
        val friendIds = friendListRepository.getAllFriends(userId).map { it.id }
        return toDtos(repository.findVisibleToFriends(friendIds))
    }

    private suspend fun toDtos(pins: List<PinRecord>): List<PinDto> {
        val pinIds = pins.map { it.id }
        val participants = repository.findParticipants(pinIds)
        val mediaIds = repository.findMediaIds(pinIds)
        val medias = mediaService.resolveAll(mediaIds.values.flatten())

        return pins.map { pin ->
            PinDto(
                id = pin.id,
                owner = pin.owner,
                title = pin.title,
                description = pin.description,
                place = pin.place,
                countryCode = pin.countryCode,
                latitude = pin.latitude,
                longitude = pin.longitude,
                pinDate = pin.pinDate.toString(),
                visibility = pin.visibility.db,
                favorite = pin.favorite,
                createdAt = pin.createdAt.toInstant().toString(),
                participants = participants[pin.id].orEmpty(),
                photos = mediaIds[pin.id].orEmpty().mapNotNull { medias[it] },
            )
        }
    }
}
