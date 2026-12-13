package features.media

import database.tables.MediaKind
import database.tables.Medias
import database.tables.PinMedias
import database.tables.Users
import database.tables.Trips
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.notExists
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import java.time.OffsetDateTime
import java.util.UUID

/** Database access for media records */

data class MediaRecord(
    val id: UUID,
    val ownerUserId: Long,
    val kind: MediaKind,
    val storageKey: String,
    val thumbnailKey: String?,
    val width: Int,
    val height: Int,
    val sizeBytes: Int,
    val mimeType: String,
)

private fun ResultRow.toMediaRecord(): MediaRecord {
    return MediaRecord(
        id = this[Medias.id].value,
        ownerUserId = this[Medias.ownerUserId].value,
        kind = this[Medias.kind],
        storageKey = this[Medias.storageKey],
        thumbnailKey = this[Medias.thumbnailKey],
        width = this[Medias.width],
        height = this[Medias.height],
        sizeBytes = this[Medias.sizeBytes],
        mimeType = this[Medias.mimeType],
    )
}

private fun UUID.asMediaId() = EntityID(this, Medias)
private fun Long.asUserId() = EntityID(this, Users)

class MediaRepository(private val database: R2dbcDatabase) {
    suspend fun insert(media: MediaRecord) {
        suspendTransaction(database) {
            Medias.insert {
                it[Medias.id] = media.id.asMediaId()
                it[Medias.ownerUserId] = media.ownerUserId.asUserId()
                it[Medias.kind] = media.kind
                it[Medias.storageKey] = media.storageKey
                it[Medias.thumbnailKey] = media.thumbnailKey
                it[Medias.width] = media.width
                it[Medias.height] = media.height
                it[Medias.sizeBytes] = media.sizeBytes
                it[Medias.mimeType] = media.mimeType
            }
        }
    }

    suspend fun find(id: UUID): MediaRecord? = suspendTransaction(database) {
        Medias.selectAll()
            .where {
                Medias.id eq id.asMediaId()
            }
            .firstOrNull()?.toMediaRecord()
    }

    suspend fun findAll(ids: Collection<UUID>): List<MediaRecord> {
        if (ids.isEmpty()) return emptyList()
        return suspendTransaction(database) {
            Medias.selectAll()
                .where {
                    Medias.id inList ids.map { it.asMediaId() }
                }
                .map { it.toMediaRecord() }
                .toList()
        }
    }

    suspend fun delete(id: UUID) {
        suspendTransaction(database) {
            Medias.deleteWhere {
                Medias.id eq id.asMediaId()
            }
        }
    }

    suspend fun findOrphans(cutoff: OffsetDateTime, limit: Int): List<MediaRecord> = suspendTransaction(database) {
        Medias.selectAll()
            .where {
                (Medias.createdAt less cutoff) and
                    notExists(
                        PinMedias.selectAll().where {
                            PinMedias.mediaId eq Medias.id
                        }
                    ) and
                    notExists(
                        Users.selectAll().where {
                            (Medias.id eq Users.avatarMediaId) or (Medias.id eq Users.bannerMediaId)
                        }
                    ) and
                    notExists(
                        Trips.selectAll().where {
                            Medias.id eq Trips.coverMediaId
                        }
                    )
            }
            .limit(limit)
            .map { it.toMediaRecord() }
            .toList()
    }
}
