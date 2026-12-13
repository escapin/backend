package security

import common.UnauthorizedException
import io.ktor.server.application.*
import io.ktor.server.auth.*

/** Authenticated user taken from the access token */

data class UserPrincipal(val userId: Long, val sessionId: Long)

fun ApplicationCall.currentUser(): UserPrincipal {
    return principal<UserPrincipal>() ?: throw UnauthorizedException("invalid_access_token", "Authentication required.")
}