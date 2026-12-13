import database.configureDatabase
import io.ktor.server.application.*
import io.ktor.server.netty.EngineMain
import io.ktor.server.plugins.forwardedheaders.*
import plugins.*
import security.JwtService

/** Application entry point: installs all plugins in order */

fun main(args: Array<String>) {
    EngineMain.main(args)
}

fun Application.module() {
    configureMonitoring()
    val database = configureDatabase()
    val httpClient = configureHttpClient()
    val revocationStore = configureSessionRevocation()
    val jwtService = JwtService.from(environment.config)

    install(XForwardedHeaders)

    configureSerialization()
    configureStatusPages()
    configureSecurity(httpClient, jwtService, revocationStore)
    configureRateLimiting()
    configureHttp()
    configureRouting(database, httpClient, jwtService, revocationStore)
}
