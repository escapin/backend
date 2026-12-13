package features.friendList

import common.ConflictException
import common.FieldError
import common.ValidationException
import common.NotFoundException
import database.isUniqueViolation

/** Rules for friends and friend requests */

class FriendListService (
    private val repository: FriendListRepository,
) {
    suspend fun getFriends(idUser: Long): List<Friend> {
        return repository.getAllFriends(idUser)
    }

    suspend fun getFriendRequests(idUser: Long): List<Friend> {
        return repository.getFriendRequests(idUser)
    }

    suspend fun sendFriendRequest(idUser: Long, idFriend: Long): FriendRequestOutcome {
        if (idUser == idFriend) {
            throw ValidationException(listOf(FieldError("idFriend", "self_request", "You cannot add yourself.")))
        }

        if (repository.areFriends(idUser, idFriend)) {
            throw ConflictException("already_friends", "You are already friends.")
        }

        return try {
            repository.sendFriendRequest(idUser, idFriend)

        } catch (e: Exception) {
            if (e.isUniqueViolation()) {
                throw ConflictException("request_already_sent", "Friend request already sent.")
            }

            throw e
        }
    }

    suspend fun acceptFriendRequest(idUser: Long, idSender: Long) {
        if (!repository.acceptFriendRequest(idUser, idSender)) {
            throw NotFoundException("request_not_found", "No pending friend request from this user.")
        }
    }

    suspend fun refuseFriendRequest(idUser: Long, idSender: Long) {
        if (!repository.refuseFriendRequest(idUser, idSender)) {
            throw NotFoundException("request_not_found", "No pending friend request from this user.")
        }
    }

    suspend fun removeFriend(idUser: Long, idFriend: Long) {
        if (!repository.removeFriend(idUser, idFriend)) {
            throw NotFoundException("friend_not_found", "This user is not in your friend list.")
        }
    }

    suspend fun searchUsers(idUser: Long, rawQuery: String?): List<Friend> {
        val query = rawQuery?.trim().orEmpty()
        if (query.isEmpty()) {
            throw ValidationException(listOf(FieldError(
                "query", "required", "Query parameter 'query' is required."
            )))
        }
        return repository.searchUsers(idUser, query)
    }
}
