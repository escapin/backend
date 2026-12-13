package features.media

import aws.sdk.kotlin.runtime.auth.credentials.StaticCredentialsProvider
import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.PutObjectRequest
import aws.sdk.kotlin.services.s3.presigners.presignGetObject
import aws.smithy.kotlin.runtime.content.ByteStream
import aws.smithy.kotlin.runtime.net.url.Url
import kotlin.time.Duration

/** Storage for media files (S3 compatible), with an in memory version for tests */

interface MediaStorage {
    suspend fun put(key: String, bytes: ByteArray, contentType: String)
    suspend fun delete(key: String)

    suspend fun presignGet(key: String, ttl: Duration): String
}

data class StorageConfig(
    val endpoint: String,
    val region: String,
    val bucket: String,
    val accessKeyId: String,
    val secretAccessKey: String,
)


class TigrisMediaStorage private constructor(
    private val client: S3Client,
    private val bucketName: String,
) : MediaStorage, AutoCloseable {

    override suspend fun put(key: String, bytes: ByteArray, contentType: String) {
        client.putObject(PutObjectRequest {
            bucket = bucketName
            this.key = key
            body = ByteStream.fromBytes(bytes)
            this.contentType = contentType
            contentLength = bytes.size.toLong()
            cacheControl = "private, max-age=31536000, immutable"
        })
    }

    override suspend fun delete(key: String) {
        client.deleteObject(DeleteObjectRequest {
            bucket = bucketName
            this.key = key
        })
    }

    override suspend fun presignGet(key: String, ttl: Duration): String {
        val request = GetObjectRequest {
            bucket = bucketName
            this.key = key
        }
        return client.presignGetObject(request, ttl).url.toString()
    }

    override fun close() = client.close()

    companion object {
        fun create(config: StorageConfig): TigrisMediaStorage {
            val client = S3Client {
                region = config.region
                endpointUrl = Url.parse(config.endpoint)
                credentialsProvider = StaticCredentialsProvider {
                    accessKeyId = config.accessKeyId
                    secretAccessKey = config.secretAccessKey
                }
            }
            return TigrisMediaStorage(client, config.bucket)
        }
    }
}

class InMemoryMediaStorage : MediaStorage {
    val objects = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    override suspend fun put(key: String, bytes: ByteArray, contentType: String) {
        objects[key] = bytes
    }

    override suspend fun delete(key: String) {
        objects.remove(key)
    }

    override suspend fun presignGet(key: String, ttl: Duration) = "https://test.invalid/$key?ttl=${ttl.inWholeSeconds}"
}
