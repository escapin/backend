package plugins

import io.ktor.server.application.*
import io.ktor.server.plugins.ratelimit.*
import kotlin.time.Duration.Companion.minutes

/** Rate limits for the global API and for each sensitive route */

object RateLimits {
    val REGISTER = RateLimitName("register")
    val PSEUDO_CHECK = RateLimitName("pseudo-check")
    val MEDIA_UPLOAD = RateLimitName("media-upload")
    val LOGIN = RateLimitName("login")
    val OAUTH = RateLimitName("oauth")
    val REFRESH = RateLimitName("refresh")
    val FRIEND_REQUEST_SEND = RateLimitName("friend-request-send")
    val FRIEND_SEARCH = RateLimitName("friend-search")
    val FRIEND_ACTIONS = RateLimitName("friend-actions")
    val GET_PUBLIC_PROFILE = RateLimitName("get-public-profile")
    val GET_MY_PROFILE = RateLimitName("get-my-profile")
    val UPDATE_PROFILE = RateLimitName("update-profile")
    val GEOCODE = RateLimitName("geocode")
    val PIN_CREATE = RateLimitName("pin-create")
    val PIN_READ = RateLimitName("pin-read")
}

fun Application.configureRateLimiting() {
    install(RateLimit) {
        global {
            rateLimiter(limit = 100, refillPeriod = 1.minutes)
        }

        register(RateLimits.REGISTER) {
            rateLimiter(limit = 5, refillPeriod = 1.minutes)
        }

        register(RateLimits.PSEUDO_CHECK) {
            rateLimiter(limit = 30, refillPeriod = 1.minutes)
        }

        register(RateLimits.MEDIA_UPLOAD) {
            rateLimiter(limit = 20, refillPeriod = 1.minutes)
        }

        register(RateLimits.LOGIN) {
            rateLimiter(limit = 5, refillPeriod = 1.minutes)
        }

        register(RateLimits.OAUTH) {
            rateLimiter(limit = 20, refillPeriod = 1.minutes)
        }

        register(RateLimits.REFRESH) {
            rateLimiter(limit = 20, refillPeriod = 1.minutes)
        }

        register(RateLimits.FRIEND_REQUEST_SEND) {
            rateLimiter(limit = 20, refillPeriod = 60.minutes)
        }

        register(RateLimits.FRIEND_SEARCH) {
            rateLimiter(limit = 30, refillPeriod = 1.minutes)
        }

        register(RateLimits.FRIEND_ACTIONS) {
            rateLimiter(limit = 60, refillPeriod = 1.minutes)
        }

        register(RateLimits.GET_PUBLIC_PROFILE) {
            rateLimiter(limit = 5, refillPeriod = 5.minutes)
        }

        register(RateLimits.UPDATE_PROFILE) {
            rateLimiter(limit = 5, refillPeriod = 1.minutes)
        }

        register(RateLimits.GET_MY_PROFILE) {
            rateLimiter(limit = 10, refillPeriod = 1.minutes)
        }

        // Nominatim allows 1 request per second, so one client must not fill the queue
        register(RateLimits.GEOCODE) {
            rateLimiter(limit = 30, refillPeriod = 1.minutes)
        }

        register(RateLimits.PIN_CREATE) {
            rateLimiter(limit = 20, refillPeriod = 1.minutes)
        }

        register(RateLimits.PIN_READ) {
            rateLimiter(limit = 60, refillPeriod = 1.minutes)
        }
    }
}
