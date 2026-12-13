package database.tables

import org.jetbrains.exposed.v1.core.dao.id.java.UUIDTable
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object Medias : UUIDTable("media") {
    val ownerUserId = reference("owner_user_id", Users)
    val kind = pgEnumeration(
        name = "kind",
        sqlTypeName = "media_kind",
        fromDb = { value -> MediaKind.fromDb(value as String) },
        toDb = { kindEnum -> kindEnum.db },
    )
    val storageKey = text("storage_key")
    val thumbnailKey = text("thumbnail_key").nullable()
    val width = integer("width")
    val height = integer("height")
    val sizeBytes = integer("size_bytes")
    val mimeType = text("mime_type")
    val createdAt = timestampWithTimeZone("created_at").databaseGenerated()
}
