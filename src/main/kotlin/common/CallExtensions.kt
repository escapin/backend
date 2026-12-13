package common

import io.ktor.server.application.ApplicationCall
import security.currentUser

/** Shortcut to read the current user id from a call */

fun ApplicationCall.userId(): Long {
    return currentUser().userId
}
