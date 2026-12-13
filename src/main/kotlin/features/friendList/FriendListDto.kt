package features.friendList

import kotlinx.serialization.Serializable

/** Friend model returned by the friend routes */

@Serializable
data class Friend(
    val id: Long,
    val pseudo: String,
    val name: String?,
    val avatarMediaId: String?,
)
