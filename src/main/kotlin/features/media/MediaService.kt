package features.media

import database.tables.MediaKind
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * # Media service
 *
 * **Main operations**:
 * - [upload]: stores a media item.
 * - [get]: fetches a media item (with access control).
 * - [delete]: deletes a media item (owned by [common.userId]).
 * - [resolve] / [resolveAll]: maps IDs to [MediaDto] with fresh presigned URLs (no access check).
 */
class MediaService(
    private val repository: MediaRepository,
    private val storage: MediaStorage,
    private val processor: ImageProcessor,

    val maxUploadBytes: Int = 10 * 1024 * 1024,
    private val presignTtl: Duration = 1.hours,
) {
    private val log = LoggerFactory.getLogger(MediaService::class.java)

    suspend fun upload(userId: Long, kind: MediaKind, raw: ByteArray): MediaDto {
        if (raw.size > maxUploadBytes) throw MediaTooLargeException(maxUploadBytes)

        val image = processor.process(raw)

        val id = UUID.randomUUID()
        val folder = folderFor(kind)
        val record = MediaRecord(
            id = id,
            ownerUserId = userId,
            kind = kind,
            storageKey = "$folder/$id/full.jpg",
            thumbnailKey = "$folder/$id/thumb.jpg",
            width = image.width,
            height = image.height,
            sizeBytes = image.sizeBytes,
            mimeType = image.mimeType,
        )

        try {
            storage.put(record.storageKey, image.fullBytes, image.mimeType)
            storage.put(record.thumbnailKey!!, image.thumbBytes, image.mimeType)
            repository.insert(record)

        } catch (e: Throwable) {
            withContext(NonCancellable) {
                deleteObjects(record.storageKey, record.thumbnailKey)
            }

            throw e
        }

        return toDto(record)
    }

    suspend fun get(viewerId: Long, mediaId: UUID): MediaDto {
        val record = repository.find(mediaId) ?: throw MediaNotFoundException()
        if (!canViewMedia(viewerId, record)) throw MediaNotFoundException()

        return toDto(record)
    }

    suspend fun delete(userId: Long, mediaId: UUID) {
        val record = repository.find(mediaId) ?: throw MediaNotFoundException()
        if (record.ownerUserId != userId) throw MediaNotFoundException()
        deleteMedia(record)
    }


    suspend fun resolve(mediaId: UUID): MediaDto? {
        val media = repository.find(mediaId) ?: return null
        return toDto(media)
    }

    suspend fun resolveAll(mediaIds: Collection<UUID>): Map<UUID, MediaDto> {
        val medias = repository.findAll(mediaIds.toSet())
        val result = mutableMapOf<UUID, MediaDto>()

        for (media in medias) {
            val dto = toDto(media)
            result[media.id] = dto
        }

        return result
    }


    suspend fun deleteOrphans(minAge: Duration, batchSize: Int = 100): Int {
        val cutoff = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(minAge.inWholeSeconds)
        var total = 0
        for (i in 1..50) { // Avoid cleaning everything in one goes and split it into several sessions
            val batch = repository.findOrphans(cutoff, batchSize)
            if (batch.isEmpty()) break
            batch.forEach { deleteMedia(it) }
            total += batch.size
        }
        return total
    }


    private fun canViewMedia(viewerId: Long, record: MediaRecord): Boolean {
        if (record.ownerUserId == viewerId) return true

        return when (record.kind) {
            MediaKind.AVATAR, MediaKind.BANNER -> true
            MediaKind.VOYAGE_COVER, MediaKind.PIN_PHOTO -> false
        }
    }

    private suspend fun deleteMedia(record: MediaRecord) {
        repository.delete(record.id)
        deleteObjects(record.storageKey, record.thumbnailKey)
    }

    private suspend fun deleteObjects(vararg keys: String?) {
        for (key in keys) {
            if (key == null) continue
            try {
                storage.delete(key)

            } catch (e: Exception) {
                log.warn("Could not delete object '{}' from storage", key, e)
            }
        }
    }

    private fun folderFor(kind: MediaKind) = when (kind) {
        MediaKind.AVATAR -> "avatars"
        MediaKind.BANNER -> "banners"
        MediaKind.PIN_PHOTO, MediaKind.VOYAGE_COVER -> "pins"
    }

    private suspend fun toDto(record: MediaRecord): MediaDto {
        val expiresAt = Instant.now().plusSeconds(presignTtl.inWholeSeconds)
        return MediaDto(
            id = record.id.toString(),
            kind = record.kind.db,
            url = storage.presignGet(record.storageKey, presignTtl),
            thumbnailUrl = record.thumbnailKey?.let { storage.presignGet(it, presignTtl) },
            width = record.width,
            height = record.height,
            expiresAt = expiresAt.toString(),
        )
    }
}
