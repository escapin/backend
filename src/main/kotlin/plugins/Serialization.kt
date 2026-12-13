package plugins

import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation

/** JSON serialization setup */

fun Application.configureSerialization() {
    install(ContentNegotiation) {
        json()
    }
}
