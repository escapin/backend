package features.auth.session

import common.UnauthorizedException
import features.auth.LoginRequest
import features.auth.RefreshRequest
import features.auth.TokenResponse
import features.auth.token.RefreshTokenService
import features.auth.token.TokenIssuer
import features.users.UserRepository
import security.PasswordHasher

/** Login with email and password, refresh and logout */

class SessionService(
    private val userRepository: UserRepository,
    private val passwordHasher: PasswordHasher,
    private val tokenIssuer: TokenIssuer,
    private val refreshTokenService: RefreshTokenService,
) {
    suspend fun login(request: LoginRequest): TokenResponse {
        val userCred = userRepository.findCredentialsByEmail(request.email)

        // Same error in every case so the existence of an email is not revealed
        if (userCred == null || userCred.passwordHash == null ||
            !passwordHasher.verify(request.password, userCred.passwordHash)
        ) {
            throw UnauthorizedException("invalid_credentials", "Incorrect email or password.")
        }

        return tokenIssuer.open(userCred.id, request.deviceName)
    }

    suspend fun refresh(request: RefreshRequest): TokenResponse {
        return tokenIssuer.refresh(request.refreshToken)
    }

    suspend fun logout(sessionId: Long) {
        refreshTokenService.revokeSession(sessionId)
    }

    suspend fun logoutWithRefreshToken(request: RefreshRequest) {
        refreshTokenService.revoke(request.refreshToken)
    }
}
