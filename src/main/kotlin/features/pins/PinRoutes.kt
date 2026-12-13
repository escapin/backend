package features.pins

import common.userId
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import plugins.AUTH_JWT
import plugins.RateLimits

/** Routes to create pins and list own and friends pins */

fun Route.pinRoutes(pinService: PinService) {
    authenticate(AUTH_JWT) {
        rateLimit(RateLimits.PIN_CREATE) {
            post("/pins") {
                val request = call.receive<CreatePinRequest>()
                val pin = pinService.create(call.userId(), request)

                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.Created, pin)
            }
        }

        rateLimit(RateLimits.PIN_READ) {
            get("/me/pins") {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(pinService.getMyPins(call.userId()))
            }

            get("/me/friends/pins") {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(pinService.getFriendsPins(call.userId()))
            }
        }
    }
}
