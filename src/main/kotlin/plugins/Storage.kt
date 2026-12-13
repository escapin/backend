package plugins

import features.media.MediaStorage
import features.media.StorageConfig
import features.media.TigrisMediaStorage
import io.ktor.server.application.*

/** Creates the media storage client and closes it on shutdown */

fun Application.configureMediaStorage(): MediaStorage {
    val config = environment.config

    val storageConfig = StorageConfig(
        endpoint = config.propertyOrNull("storage.endpoint")?.getString() ?: "https://t3.storage.dev",
        region = config.propertyOrNull("storage.region")?.getString() ?: "auto",
        bucket = config.property("storage.bucket").getString(),
        accessKeyId = config.property("storage.access-key-id").getString(),
        secretAccessKey = config.property("storage.secret-access-key").getString(),
    )

    val storage = TigrisMediaStorage.create(storageConfig)
    monitor.subscribe(ApplicationStopped) {
        storage.close()
    }

    log.info("Media storage configured: bucket=${storageConfig.bucket}")
    return storage
}
