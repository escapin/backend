package common

import io.ktor.server.application.ApplicationCall
import security.currentUser

fun ApplicationCall.userId(): Long {
    return currentUser().userId
}