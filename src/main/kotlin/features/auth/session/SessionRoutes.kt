package features.auth.session

import features.auth.LoginRequest
import features.auth.RefreshRequest
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.receive
import io.ktor.server.response.*
import io.ktor.server.routing.*
import plugins.AUTH_JWT
import plugins.RateLimits
import security.currentUser

/** Routes to log in, refresh and log out */

fun Route.sessionRoutes(sessionService: SessionService) {
    route("/sessions") {
        rateLimit(RateLimits.LOGIN) {
            post {
                val request = call.receive<LoginRequest>()
                val tokens = sessionService.login(request)

                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.Created, tokens)
            }
        }

        rateLimit(RateLimits.REFRESH) {
            // Public because the access token is already expired when refresh is called
            post("/refresh") {
                val request = call.receive<RefreshRequest>()
                val tokens = sessionService.refresh(request)

                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.OK, tokens)
            }

            post("/logout") {
                val request = call.receive<RefreshRequest>()
                sessionService.logoutWithRefreshToken(request)
                call.respond(HttpStatusCode.NoContent)
            }
        }

        authenticate(AUTH_JWT) {
            delete("/current") {
                sessionService.logout(call.currentUser().sessionId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
