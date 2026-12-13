package features.profil

import kotlinx.serialization.Serializable

/** Request and response models for profiles */

@Serializable
data class PublicProfileResponse(
    val name : String?=null,
    val pseudo : String?=null,
    val surname : String?=null,
    val avatarMediaId : String?=null,
    val bannerMediaId : String?=null
)

@Serializable
data class UpdateProfileRequest(
    val name: String?=null,
    val email: String?=null,
    val surname: String?=null,
    val homeCity: String?=null,
    val pseudo: String?=null,
    val avatarMediaId: String?=null,
    val bannerMediaId: String?=null,
)

@Serializable
data class ProfileResponse(
    val id :Long ,
    val email : String?=null,
    val name : String?=null,
    val pseudo : String?=null,
    val surname : String?=null,
    val homeCity : String?=null,
    val avatarMediaId : String?=null,
    val bannerMediaId : String?=null
)
