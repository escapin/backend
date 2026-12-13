package features.friendList

import common.FieldError
import common.ValidationException
import io.ktor.http.HttpHeaders
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import plugins.RateLimits
import common.userId
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.post
import plugins.AUTH_JWT

/** Routes for friends, friend requests and user search */

fun Route.friendListRoutes(friendListService: FriendListService) {
    authenticate(AUTH_JWT) {
        rateLimit(RateLimits.FRIEND_REQUEST_SEND) {
            post("/friend-requests/{friendId}") {
                val friendId = call.parameters["friendId"]?.toLongOrNull()
                    ?: throw ValidationException(
                        listOf(
                            FieldError(
                                "friendId", "invalid", "friendId must be a number."
                            )
                        )
                    )

                val outcome = friendListService.sendFriendRequest(call.userId(), friendId)
                val status = if (outcome == FriendRequestOutcome.ACCEPTED) HttpStatusCode.OK else HttpStatusCode.Created

                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(status, mapOf("outcome" to outcome.name))
            }
        }

        rateLimit(RateLimits.FRIEND_ACTIONS) {
            get("/me/friends") {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(friendListService.getFriends(call.userId()))
            }

            get("/me/friend-requests"){
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(friendListService.getFriendRequests(call.userId()))
            }

            post("/me/friend-requests/{friendId}/accept") {
                val friendId = call.parameters["friendId"]?.toLongOrNull()
                    ?: throw ValidationException(
                        listOf(
                            FieldError(
                                "friendId", "invalid", "friendId must be a number."
                            )
                        )
                    )

                call.response.header(HttpHeaders.CacheControl, "no-store")
                friendListService.acceptFriendRequest(call.userId(), friendId)
                call.respond(HttpStatusCode.NoContent)
            }

            post("/me/friend-requests/{friendId}") {
                val friendId = call.parameters["friendId"]?.toLongOrNull()
                    ?: throw ValidationException(
                        listOf(
                            FieldError(
                                "friendId", "invalid", "friendId must be a number."
                            )
                        )
                    )

                call.response.header(HttpHeaders.CacheControl, "no-store")
                friendListService.refuseFriendRequest(call.userId(), friendId)
                call.respond(HttpStatusCode.NoContent)
            }

            post("/me/friends/{friendId}") {
                val friendId = call.parameters["friendId"]?.toLongOrNull()
                    ?: throw ValidationException(
                        listOf(
                            FieldError(
                                "friendId", "invalid", "friendId must be a number."
                            )
                        )
                    )

                call.response.header(HttpHeaders.CacheControl, "no-store")
                friendListService.removeFriend(call.userId(), friendId)
                call.respond(HttpStatusCode.NoContent)
            }
        }

        rateLimit(RateLimits.FRIEND_SEARCH) {
            get("/users/search") {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(friendListService.searchUsers(call.userId(), call.request.queryParameters["query"]))
            }
        }
    }
}
