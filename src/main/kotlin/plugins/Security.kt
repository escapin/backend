package plugins

import common.ProblemDetail
import common.respondProblem
import io.ktor.client.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import io.ktor.util.StatelessHmacNonceManager
import security.JwtService
import security.SessionRevocationStore
import security.UserPrincipal

/** Authentication setup: JWT access tokens and GitHub OAuth */

const val AUTH_JWT = "auth-jwt"
const val AUTH_GITHUB = "github"

fun Application.configureSecurity(httpClient: HttpClient, jwtService: JwtService, revocationStore: SessionRevocationStore) {
    val config = environment.config
    val secret = config.property("jwt.secret").getString()
    val githubClientId = config.property("oauth2.github.client-id").getString()
    val githubClientSecret = config.property("oauth2.github.client-secret").getString()
    val githubRedirectUri = config.property("oauth2.github.redirect-uri").getString()

    authentication {
        jwt(AUTH_JWT) {
            val realm = config.property("jwt.realm").getString()
            verifier(jwtService.verifier)

            validate { credential ->
                val userId = credential.payload.subject?.toLongOrNull() ?: return@validate null
                val sessionId = credential.payload.getClaim(JwtService.SESSION_CLAIM).asLong() ?: return@validate null
                if (revocationStore.isRevoked(sessionId)) return@validate null
                UserPrincipal(userId, sessionId)
            }

            // Same answer for missing, expired or forged tokens: the client tries a refresh
            challenge { _, _ ->
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer realm=\"$realm\", error=\"invalid_token\"")
                call.respondProblem(
                    ProblemDetail(
                        title = HttpStatusCode.Unauthorized.description,
                        status = HttpStatusCode.Unauthorized.value,
                        detail = "The access token is missing, invalid or expired.",
                        code = "invalid_access_token",
                    )
                )
            }
        }

        oauth(AUTH_GITHUB) {
            urlProvider = { githubRedirectUri }
            providerLookup = {
                OAuthServerSettings.OAuth2ServerSettings(
                    name = "github",
                    authorizeUrl = "https://github.com/login/oauth/authorize",
                    accessTokenUrl = "https://github.com/login/oauth/access_token",
                    clientId = githubClientId,
                    clientSecret = githubClientSecret,
                    defaultScopes = listOf("read:user", "user:email"),
                    requestMethod = HttpMethod.Post,
                    nonceManager = StatelessHmacNonceManager(secret.toByteArray(), timeoutMillis = 600_000),
                )
            }
            client = httpClient
        }
    }
}
