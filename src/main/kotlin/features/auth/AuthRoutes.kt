package features.auth

import features.auth.github.GithubService
import features.auth.google.GoogleService
import features.auth.github.githubRoutes
import features.auth.google.googleRoutes
import features.auth.session.SessionService
import features.auth.session.sessionRoutes
import features.auth.token.TokenIssuer
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.routing.*
import plugins.RateLimits

/** Groups all authentication routes */

fun Route.authRoutes(
    googleService: GoogleService,
    githubService: GithubService,
    tokenIssuer: TokenIssuer,
    appRedirectUri: String,
    sessionService: SessionService,
) {
    sessionRoutes(sessionService)

    route("/auth") {
        rateLimit(RateLimits.OAUTH) {
            githubRoutes(
                githubService = githubService,
                tokenIssuer = tokenIssuer,
                appRedirectUri = appRedirectUri,
            )

            googleRoutes(googleService)
        }
    }
}
