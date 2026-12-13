package features.friendList

import database.tables.Friendships
import database.tables.Users
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.select
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Database access for friendships and friend requests */

class FriendListRepository(private val database : R2dbcDatabase) {
    // A friendship is stored in one direction, so both are checked
    suspend fun areFriends(a: Long, b: Long): Boolean = suspendTransaction(database) {
        Friendships.selectAll().where {
            (((Friendships.senderId eq a) and (Friendships.receiverId eq b)) or
                    ((Friendships.senderId eq b) and (Friendships.receiverId eq a))) and
                    (Friendships.status eq "accepted")
        }.limit(1).count() > 0
    }

    suspend fun getAllFriends(userId: Long): List<Friend> = suspendTransaction(database) {
        val friendIds = Friendships
            .selectAll()
            .where {
                (Friendships.status eq "accepted") and
                        ((Friendships.senderId eq userId) or (Friendships.receiverId eq userId))
            }
            .map { row ->
                val sender = row[Friendships.senderId].value
                if (sender == userId) row[Friendships.receiverId].value else sender
            }
            .toList()

        if (friendIds.isEmpty()) return@suspendTransaction emptyList()

        Users
            .selectAll()
            .where { Users.id inList friendIds }
            .map { row ->
                Friend(
                    id = row[Users.id].value,
                    pseudo = row[Users.username],
                    name = row[Users.name],
                    avatarMediaId = row[Users.avatarMediaId]?.value?.toString(),
                )
            }
            .toList()
    }

    suspend fun getFriendRequests( idUser : Long): List<Friend> = suspendTransaction(database) {
        Friendships.join(Users, JoinType.INNER, Friendships.senderId, Users.id)
            .select(Users.id, Users.username, Users.name, Users.avatarMediaId)
            .where { (Friendships.receiverId eq idUser) and (Friendships.status eq "pending") }
            .map {
                Friend(
                    id = it[Users.id].value,
                    pseudo = it[Users.username],
                    name = it[Users.name],
                    avatarMediaId = it[Users.avatarMediaId]?.value?.toString(),
                    )
                }.toList()
    }


    suspend fun removeFriend(idUser: Long, idFriend: Long): Boolean = suspendTransaction(database){
        Friendships.deleteWhere {
            (((senderId eq idUser) and (receiverId eq idFriend)) or
                    ((senderId eq idFriend) and (receiverId eq idUser))) and
                    (status eq "accepted")
        } > 0
    }


    suspend fun sendFriendRequest(idUser: Long, idFriend: Long):FriendRequestOutcome = suspendTransaction(database){
       val friendRequestAlreadyReceived = getFriendRequests(idUser).any{ it.id == idFriend }
        if(friendRequestAlreadyReceived){
            Friendships.update({( Friendships.senderId eq idFriend) and (Friendships.receiverId eq idUser) and (Friendships.status eq "pending")}){
                it[Friendships.status] = "accepted"
                it[Friendships.friendshipStartAt] = OffsetDateTime.now(ZoneOffset.UTC)
            }
            return@suspendTransaction FriendRequestOutcome.ACCEPTED
        }else{
            Friendships.insert{
                it[Friendships.senderId] = idUser
                it[Friendships.receiverId] = idFriend
                it[Friendships.status] = "pending"
            }

            return@suspendTransaction FriendRequestOutcome.SENT
        }
    }


    suspend fun acceptFriendRequest(idUser: Long, idsender: Long):Boolean = suspendTransaction(database){
        Friendships.update({( Friendships.senderId eq idsender) and (Friendships.receiverId eq idUser) and (Friendships.status eq "pending")}){
            it[Friendships.status] = "accepted"
            it[Friendships.friendshipStartAt] = OffsetDateTime.now(ZoneOffset.UTC)
        }>0
    }


    suspend fun refuseFriendRequest(idUser: Long, idSender: Long):Boolean = suspendTransaction(database){
        Friendships.deleteWhere {
            (( (Friendships.senderId eq idSender) and (Friendships.receiverId eq idUser) and (status eq "pending") ))
        } > 0
    }

    suspend fun searchUsers(idUser: Long, query: String): List<Friend> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()

        return suspendTransaction(database) {
            Users.select(Users.id, Users.username, Users.name, Users.avatarMediaId)
                .where { (Users.username.lowerCase() like "%$q%") and (Users.id neq idUser) }
                .orderBy(Users.username)
                .limit(20)
                .map {
                    Friend(
                        id = it[Users.id].value,
                        pseudo = it[Users.username],
                        name = it[Users.name],
                        avatarMediaId = it[Users.avatarMediaId]?.value?.toString(),
                    )
                }
                .toList()
        }
    }
}
