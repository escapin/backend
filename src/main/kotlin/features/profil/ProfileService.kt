package features.profil

import common.ProfileNotFoundException
import database.tables.MediaKind
import features.media.MediaNotFoundException
import features.media.MediaRepository
import features.media.MediaService
import java.util.UUID

class ProfileService(
    private val repository: ProfileRepository,
    private val mediaRepository: MediaRepository,
    private val mediaService: MediaService,
) {
    suspend fun getPublicProfile(pseudo: String): PublicProfileResponse {
        val p = repository.findByPseudo(pseudo) ?: throw ProfileNotFoundException("profile not found", "This profile does not exist")

        val ids = listOfNotNull(p.avatarMediaId, p.bannerMediaId).map(UUID::fromString)
        val medias = mediaService.resolveAll(ids)
        return PublicProfileResponse(
            name = p.name,
            pseudo= p.pseudo,
            surname = p.surname,
            avatarMediaId = p.avatarMediaId?.let { medias[UUID.fromString(it)] } as String?,
            bannerMediaId = p.bannerMediaId?.let { medias[UUID.fromString(it)] } as String?,
        )
    }
    suspend fun getProfile(id: Long): ProfileResponse {
        val p = repository.findById(id) ?: throw ProfileNotFoundException("profile not found", "This profile does not exist")

        val ids = listOfNotNull(p.avatarMediaId, p.bannerMediaId).map(UUID::fromString)
        val medias = mediaService.resolveAll(ids)
        return ProfileResponse(
            id= id,
            email = p.email,
            name = p.name,
            pseudo= p.pseudo,
            surname = p.surname,
            homeCity = p.homeCity,
            avatarMediaId = p.avatarMediaId?.let { medias[UUID.fromString(it)] } as String?,
            bannerMediaId = p.bannerMediaId?.let { medias[UUID.fromString(it)] } as String?,
        )
    }
    /**
     * Ensures a media can be used as the user's avatar or banner.
     *
     * The media must exist, belong to [userId] and be of the expected [kind].
     *
     * @throws MediaNotFoundException if any check fails.
     */
    private suspend fun checkMedia(userID:Long, mediaId: UUID, kind: MediaKind) {
        val media = mediaRepository.find(mediaId) ?: throw MediaNotFoundException()
        if (media.ownerUserId != userID || media.kind != kind) throw MediaNotFoundException()
    }

    suspend fun updateProfile(
        userId: Long,
        name: String? = null,
        email: String? = null,
        surname: String? = null,
        homeCity: String? = null,
        pseudo: String?=null,
        avatarMediaId: String? = null,
        bannerMediaId: String? = null,
    ): ProfileResponse {
        val avatarId = avatarMediaId?.let { UUID.fromString(it) }
        val bannerId = bannerMediaId?.let { UUID.fromString(it) }

        avatarId?.let { checkMedia(userId, it, MediaKind.AVATAR) }
        bannerId?.let { checkMedia(userId, it, MediaKind.BANNER) }

        repository.update(userId, name, email, surname, homeCity, pseudo, avatarId, bannerId)
        return getProfile(userId)
    }
}