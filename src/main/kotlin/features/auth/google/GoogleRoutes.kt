package features.auth.google

import features.auth.GoogleAuthRequest
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/** Route for Google sign in */

fun Route.googleRoutes(
    googleService: GoogleService,
) {
    route("/google") {
        post {
            val request = call.receive<GoogleAuthRequest>()
            val response = googleService.login(request)

            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respond(response)
        }
    }
}
