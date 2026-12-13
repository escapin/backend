package features.profil

import common.userId
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.route
import plugins.AUTH_JWT
import plugins.RateLimits

/** Routes to read and update profiles */

fun Route.profileRoutes(profileService: ProfileService) {
    authenticate(AUTH_JWT) {
        route("/users") {
            rateLimit(RateLimits.GET_MY_PROFILE) {
                get("/me") {
                    call.respond(profileService.getProfile(call.userId()))
                }
            }

            rateLimit(RateLimits.GET_PUBLIC_PROFILE) {
                get("/{pseudo}") {
                    val pseudo = call.parameters["pseudo"]
                        ?: throw BadRequestException("Invalid user id")
                    call.respond(profileService.getPublicProfile(pseudo))
                }
            }

            rateLimit(RateLimits.UPDATE_PROFILE) {
                patch("/me/change-data") {
                    val req = call.receive<UpdateProfileRequest>()
                    call.respond(
                        profileService.updateProfile(
                            userId = call.userId(),
                            name = req.name,
                            email = req.email,
                            surname = req.surname,
                            homeCity = req.homeCity,
                            pseudo = req.pseudo,
                            avatarMediaId = req.avatarMediaId,
                            bannerMediaId = req.bannerMediaId,
                        )
                    )
                }
            }
        }
    }
}
