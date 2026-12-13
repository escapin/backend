package features.pins

import database.tables.MediaKind
import database.tables.Medias
import database.tables.PinMedias
import database.tables.PinParticipants
import database.tables.Pins
import database.tables.Users
import database.tables.Visibility
import features.friendList.Friend
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.notExists
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.insertAndGetId
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

data class PinRecord(
    val id: Long,
    val owner: Friend,
    val title: String,
    val description: String?,
    val place: String?,
    val countryCode: String?,
    val latitude: Double,
    val longitude: Double,
    val pinDate: LocalDate,
    val visibility: Visibility,
    val favorite: Boolean,
    val createdAt: OffsetDateTime,
)

private fun ResultRow.toFriend() = Friend(
    id = this[Users.id].value,
    pseudo = this[Users.username],
    name = this[Users.name],
    avatarMediaId = this[Users.avatarMediaId]?.value?.toString(),
)

private fun ResultRow.toPinRecord() = PinRecord(
    id = this[Pins.id].value,
    owner = toFriend(),
    title = this[Pins.title],
    description = this[Pins.description],
    place = this[Pins.place],
    countryCode = this[Pins.countryCode],
    latitude = this[Pins.latitude],
    longitude = this[Pins.longitude],
    pinDate = this[Pins.pinDate],
    visibility = this[Pins.visibility],
    favorite = this[Pins.favorite],
    createdAt = this[Pins.createdAt],
)

class PinRepository(private val database: R2dbcDatabase) {

    // Photos utilisables pour un nouveau pin : à l'utilisateur, de type pin_photo, pas encore liées à un pin
    suspend fun findAttachableMediaIds(userId: Long, mediaIds: Collection<UUID>): Set<UUID> {
        if (mediaIds.isEmpty()) return emptySet()
        return suspendTransaction(database) {
            Medias.selectAll()
                .where {
                    (Medias.id inList mediaIds.map { EntityID(it, Medias) }) and
                        (Medias.ownerUserId eq userId) and
                        (Medias.kind eq MediaKind.PIN_PHOTO) and
                        notExists(PinMedias.selectAll().where { PinMedias.mediaId eq Medias.id })
                }
                .map { it[Medias.id].value }
                .toList()
                .toSet()
        }
    }

    // Pin + photos + participants dans une seule transaction
    suspend fun create(userId: Long, pin: NewPin): Long = suspendTransaction(database) {
        val pinId = Pins.insertAndGetId {
            it[Pins.userId] = userId
            it[Pins.title] = pin.title
            it[Pins.description] = pin.description
            it[Pins.place] = pin.place
            it[Pins.countryCode] = pin.countryCode
            it[Pins.latitude] = pin.latitude
            it[Pins.longitude] = pin.longitude
            it[Pins.pinDate] = pin.pinDate
            it[Pins.visibility] = pin.visibility
        }

        pin.mediaIds.forEachIndexed { index, mediaId ->
            PinMedias.insert {
                it[PinMedias.pinId] = pinId
                it[PinMedias.mediaId] = mediaId
                it[PinMedias.position] = index.toShort()
            }
        }

        pin.participantIds.forEach { participantId ->
            PinParticipants.insert {
                it[PinParticipants.pinId] = pinId
                it[PinParticipants.userId] = participantId
            }
        }

        pinId.value
    }

    suspend fun findById(pinId: Long): PinRecord? = findWhere { Pins.id eq pinId }.firstOrNull()

    suspend fun findByOwner(userId: Long): List<PinRecord> = findWhere { Pins.userId eq userId }

    // Pins des amis, sauf ceux qu'ils ont gardés pour eux (visibility = private)
    suspend fun findVisibleToFriends(ownerIds: Collection<Long>): List<PinRecord> {
        if (ownerIds.isEmpty()) return emptyList()
        return findWhere { (Pins.userId inList ownerIds) and (Pins.visibility neq Visibility.PRIVATE) }
    }

    suspend fun findParticipants(pinIds: Collection<Long>): Map<Long, List<Friend>> {
        if (pinIds.isEmpty()) return emptyMap()
        return suspendTransaction(database) {
            PinParticipants.join(Users, JoinType.INNER, PinParticipants.userId, Users.id)
                .selectAll()
                .where { PinParticipants.pinId inList pinIds }
                .orderBy(Users.username)
                .map { it[PinParticipants.pinId].value to it.toFriend() }
                .toList()
                .groupBy({ it.first }, { it.second })
        }
    }

    suspend fun findMediaIds(pinIds: Collection<Long>): Map<Long, List<UUID>> {
        if (pinIds.isEmpty()) return emptyMap()
        return suspendTransaction(database) {
            PinMedias.selectAll()
                .where { PinMedias.pinId inList pinIds }
                .orderBy(PinMedias.position)
                .map { it[PinMedias.pinId].value to it[PinMedias.mediaId].value }
                .toList()
                .groupBy({ it.first }, { it.second })
        }
    }

    private suspend fun findWhere(predicate: () -> Op<Boolean>): List<PinRecord> = suspendTransaction(database) {
        Pins.join(Users, JoinType.INNER, Pins.userId, Users.id)
            .selectAll()
            .where(predicate)
            .orderBy(Pins.pinDate to SortOrder.DESC, Pins.createdAt to SortOrder.DESC)
            .map { it.toPinRecord() }
            .toList()
    }
}
