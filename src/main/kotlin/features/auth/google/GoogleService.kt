package features.auth.google

import common.ApiException
import common.ConflictException
import common.FieldError
import common.ValidationException
import database.isUniqueViolation
import database.tables.ProviderType
import features.auth.AuthResponse
import features.auth.GoogleAuthRequest
import features.auth.token.TokenIssuer
import features.users.UserRepository
import features.users.UserResponse
import features.users.validators.RegisterValidator
import io.ktor.http.*

/** Google sign in: opens a session or asks the app to register first */

class GoogleService(
    private val userRepository: UserRepository,
    private val tokenVerifier: GoogleTokenVerifier,
    private val tokenIssuer: TokenIssuer,
) {
    suspend fun login(request: GoogleAuthRequest): AuthResponse {
        val identity = verify(request.idToken)

        userRepository.findUserByProvider(ProviderType.GOOGLE, identity.subject)?.let {
            return authResponse(it, request.deviceName)
        }

        // Checked before the pseudo so the user does not fill a form that will fail
        // No automatic link: the email of a password account is never verified
        if (isEmailUsed(identity.email)) throw emailTaken()

        val rawPseudo = request.pseudo ?: throw ApiException(
            HttpStatusCode.NotFound,
            "registration_required",
            "No account is linked to this Google identity. Send a pseudo and accept the terms of use.",
        )
        val pseudo = validateRegistration(rawPseudo, request.cguAccepted)
        if (userRepository.existsByPseudo(pseudo)) throw pseudoTaken()

        return authResponse(createUser(identity, pseudo), request.deviceName)
    }

    private suspend fun verify(idToken: String): GoogleIdentity {
        val identity = try {
            tokenVerifier.verify(idToken)
        } catch (_: GoogleUnavailableException) {
            throw ApiException(HttpStatusCode.ServiceUnavailable, "google_unavailable", "Google is unavailable.")
        }

        return identity ?: throw ApiException(
            HttpStatusCode.Unauthorized,
            "invalid_google_token",
            "The Google ID token is invalid or expired.",
        )
    }

    private fun validateRegistration(rawPseudo: String, cguAccepted: Boolean?): String {
        val pseudo = rawPseudo.trim()
        val errors = listOfNotNull(
            RegisterValidator.pseudoError(pseudo),
            FieldError("cguAccepted", "must_be_accepted", "You must accept the terms of use.")
                .takeIf { cguAccepted != true },
        )

        if (errors.isNotEmpty()) throw ValidationException(errors)
        return pseudo
    }

    private suspend fun createUser(identity: GoogleIdentity, pseudo: String): UserResponse {
        val name = cleanProfileName(identity.name)
        val surname = cleanProfileName(identity.surname)

        return try {
            val id = userRepository.createFromProvider(
                provider = ProviderType.GOOGLE,
                providerUid = identity.subject,
                pseudo = pseudo,
                email = identity.email,
                name = name,
                surname = surname,
            )
            UserResponse(id = id, pseudo = pseudo, name = name, surname = surname)

        } catch (e: Exception) {
            if (!e.isUniqueViolation()) throw e
            userRepository.findUserByProvider(ProviderType.GOOGLE, identity.subject)
                // Two requests at once: return the account created by the other one.
                ?: throw if (isEmailUsed(identity.email)) emailTaken() else pseudoTaken()
        }
    }

    private suspend fun isEmailUsed(email: String?) = email != null && userRepository.existsByEmail(email)

    private suspend fun authResponse(user: UserResponse, deviceName: String?): AuthResponse {
        return AuthResponse(tokenIssuer.open(user.id, deviceName), user)
    }

    private fun cleanProfileName(value: String?): String? {
        return value?.filterNot(Char::isISOControl)?.trim()?.take(NAME_MAX_LENGTH)?.ifEmpty { null }
    }

    private fun emailTaken() = ConflictException("email_taken", "An account with this email already exists.")

    private fun pseudoTaken() = ConflictException("pseudo_taken", "This pseudo is already taken.")

    private companion object {
        const val NAME_MAX_LENGTH = 50
    }
}
