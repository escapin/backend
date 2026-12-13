package plugins

import database.tables.Users
import features.auth.session.SessionService
import features.auth.github.GithubClient
import features.auth.google.GoogleService
import features.auth.google.JwksGoogleTokenVerifier
import features.auth.token.RefreshTokenRepository
import features.auth.token.RefreshTokenService
import features.auth.token.TokenIssuer
import features.auth.authRoutes
import features.auth.github.GithubService
import features.friendList.FriendListRepository
import features.friendList.FriendListRoutes
import features.friendList.FriendListService
import features.geocoding.GeocodeCacheRepository
import features.geocoding.GeocodeService
import features.geocoding.NominatimClient
import features.geocoding.NominatimConfig
import features.geocoding.NominatimThrottle
import features.geocoding.geocodeRoutes
import features.media.ImageProcessor
import features.media.MediaRepository
import features.media.MediaService
import features.media.mediaRoutes
import features.pins.PinRepository
import features.pins.PinService
import features.pins.pinRoutes
import features.profil.ProfileRepository
import features.profil.ProfileService
import features.profil.profileRoutes
import jobs.startMediaCleanup
import features.users.UserRepository
import features.users.UserService
import features.users.userRoutes
import io.ktor.client.*
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import jobs.startRefreshTokenCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import security.CompromisedPasswordChecker
import security.JwtService
import security.PasswordHasher
import security.SessionRevocationStore
import security.TokenHasher

fun Application.configureRouting(database: R2dbcDatabase, httpClient: HttpClient, jwtService: JwtService, revocationStore: SessionRevocationStore) {
    val userRepository = UserRepository(database)
    val refreshTokenRepository = RefreshTokenRepository(database)
    val passwordHasher = PasswordHasher()

    val refreshTokenService = RefreshTokenService(
        tokenHasher = TokenHasher(),
        repository = refreshTokenRepository,
        revocationStore = revocationStore,
        accessTokenLifetime = jwtService.accessTokenLifetime,
    )
    val tokenIssuer = TokenIssuer(refreshTokenService, jwtService)

    val sessionService = SessionService(
        userRepository = userRepository,
        passwordHasher = passwordHasher,
        tokenIssuer = tokenIssuer,
        refreshTokenService = refreshTokenService,
    )
    val googleService = GoogleService(
        userRepository = userRepository,
        tokenVerifier = JwksGoogleTokenVerifier(environment.config.property("oauth2.google.web-client-id").getString()),
        tokenIssuer = tokenIssuer,
    )
    val githubService = GithubService(
        githubClient = GithubClient(httpClient),
        userRepository = userRepository,
    )
    val userService = UserService(
        userRepository = userRepository,
        passwordHasher = passwordHasher,
        compromisedPasswordChecker = CompromisedPasswordChecker(),
    )
    val friendListRepository = FriendListRepository(database)
    val friendListService = FriendListService(friendListRepository)

    val mediaService = MediaService(
        repository = MediaRepository(database),
        storage = configureMediaStorage(),
        processor = ImageProcessor(),
    )

    val pinService = PinService(
        repository = PinRepository(database),
        friendListRepository = friendListRepository,
        mediaService = mediaService,
    )

    val profileService = ProfileService(
        repository =  ProfileRepository(database),
        mediaRepository = MediaRepository(database),
        mediaService = mediaService
    )
    
    // Une seule instance de GeocodeService : son throttle Nominatim est global à tout le serveur.
    val nominatimConfig = NominatimConfig.from(environment.config)
    val geocodeService = GeocodeService(
        nominatim = NominatimClient(httpClient, nominatimConfig),
        cache = GeocodeCacheRepository(database),
        throttle = NominatimThrottle(maxQueue = nominatimConfig.maxQueue, maxWait = nominatimConfig.maxWait),
    )

    // Start background jobs
    startMediaCleanup(mediaService)
    startRefreshTokenCleanup(refreshTokenRepository)

    val appRedirectUri = environment.config.property("oauth2.github.app-redirect").getString()

    routing {
        get("/") { call.respondText("Escapin API") }
        get("/health") { call.respondText("OK") }
        get("/ready") {
            val dbOk = try {
                suspendTransaction(database) {
                    Users.selectAll().limit(1).toList()
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                log.warn("Database unavailable, readiness check failed")
                false
            }

            val redisOk = revocationStore.isHealthy()

            val status = if (dbOk && redisOk) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
            call.respond(status)
        }

        route("/api/v1") {
            authRoutes(googleService, githubService, tokenIssuer, appRedirectUri, sessionService)
            userRoutes(userService)
            FriendListRoutes(friendListService)
            mediaRoutes(mediaService)
            profileRoutes(profileService)
            geocodeRoutes(geocodeService)
            pinRoutes(pinService)
        }
    }
}
