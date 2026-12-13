package plugins

import io.ktor.server.application.*
import io.ktor.server.plugins.swagger.*
import io.ktor.server.routing.*

/** Exposes the Swagger UI when enabled */

fun Application.configureHttp() {
    if (environment.config.property("app.swagger-enabled").getString().toBoolean()) {
        routing {
            swaggerUI(path = "openapi", swaggerFile = "documentation.yaml")
        }
    }
}
