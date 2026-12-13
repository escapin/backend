package plugins

import io.ktor.server.application.*
import security.RedisSessionRevocationStore
import security.SessionRevocationStore

/** Creates the session revocation store and closes it on shutdown */

fun Application.configureSessionRevocation(): SessionRevocationStore {
    val store = RedisSessionRevocationStore(environment.config.property("redis.url").getString())
    monitor.subscribe(ApplicationStopped) { store.close() }
    return store
}
