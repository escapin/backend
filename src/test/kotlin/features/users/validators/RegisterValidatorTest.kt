package features.users.validators

import common.FieldError
import common.ValidationException
import features.users.RegisterRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests for registration rules: pseudo, email, password, names and terms */

class RegisterValidatorTest {
    private fun request(
        pseudo: String = "tamara.a",
        email: String = "tamara@example.com",
        password: String = "a-long-passphrase",
        name: String? = null,
        surname: String? = null,
        cguAccepted: Boolean = true,
    ) = RegisterRequest(pseudo, email, password, name, surname, cguAccepted)

    private fun errorsOf(request: RegisterRequest): List<FieldError> =
        assertFailsWith<ValidationException> { RegisterValidator.validate(request) }.errors.orEmpty()

    private fun List<FieldError>.has(field: String, code: String) = any { it.field == field && it.code == code }

    @Test
    fun `valid request is cleaned`() {
        val user = RegisterValidator.validate(
            request(pseudo = "  tamara.a ", email = "  Tamara@Example.COM ", name = " Tamara ", surname = "  "),
        )
        assertEquals("tamara.a", user.pseudo)
        assertEquals("tamara@example.com", user.email)
        assertEquals("Tamara", user.name)
        assertNull(user.surname)
    }

    @Test
    fun `pseudo must follow the format`() {
        for (bad in listOf("ab", "a".repeat(31), "has space", "UPPER", "acc\u00e9nt", "semi;colon", "")) {
            assertTrue(errorsOf(request(pseudo = bad)).has("pseudo", "invalid_format"), "pseudo '$bad'")
        }
    }

    @Test
    fun `pseudo of 3 and 30 characters is accepted`() {
        RegisterValidator.validate(request(pseudo = "abc"))
        RegisterValidator.validate(request(pseudo = "a".repeat(30)))
    }

    @Test
    fun `reserved pseudos are refused`() {
        for (reserved in listOf("admin", "root", "support", "escapin", "null")) {
            assertTrue(errorsOf(request(pseudo = reserved)).has("pseudo", "reserved"), reserved)
        }
    }

    @Test
    fun `pseudoError is null for a good pseudo`() {
        assertNull(RegisterValidator.pseudoError("good_pseudo"))
        assertNotNull(RegisterValidator.pseudoError("no"))
    }

    @Test
    fun `bad emails are refused`() {
        for (bad in listOf("", "no-at-sign", "a@b", "a b@c.de", "@c.de", "a@@c.de", "a@c.de ".repeat(2))) {
            assertTrue(errorsOf(request(email = bad)).has("email", "invalid_format"), "email '$bad'")
        }
    }

    @Test
    fun `email longer than 254 characters is refused`() {
        val long = "a".repeat(250) + "@b.de"
        assertTrue(errorsOf(request(email = long)).has("email", "invalid_format"))
    }

    @Test
    fun `password length rules`() {
        assertTrue(errorsOf(request(password = "1234567")).has("password", "too_short"))
        assertTrue(errorsOf(request(password = "a".repeat(129))).has("password", "too_long"))
        RegisterValidator.validate(request(password = "12345678"))
        RegisterValidator.validate(request(password = "a".repeat(128)))
    }

    @Test
    fun `blank password is reported as required`() {
        assertTrue(errorsOf(request(password = "        ")).has("password", "required"))
    }

    @Test
    fun `password length counts characters and not UTF-16 units`() {
        RegisterValidator.validate(request(password = "\ud83d\ude00".repeat(8)))
        assertTrue(errorsOf(request(password = "\ud83d\ude00".repeat(7))).has("password", "too_short"))
    }

    @Test
    fun `terms must be accepted`() {
        assertTrue(errorsOf(request(cguAccepted = false)).has("cguAccepted", "must_be_accepted"))
    }

    @Test
    fun `names reject control characters and long values`() {
        assertTrue(errorsOf(request(name = "Ta\u0000mara")).has("name", "invalid_format"))
        assertTrue(errorsOf(request(surname = "a".repeat(51))).has("surname", "invalid_format"))
    }

    @Test
    fun `all errors are reported together`() {
        val errors = errorsOf(request(pseudo = "x", email = "bad", password = "1", cguAccepted = false))
        assertTrue(errors.has("pseudo", "invalid_format"))
        assertTrue(errors.has("email", "invalid_format"))
        assertTrue(errors.has("password", "too_short"))
        assertTrue(errors.has("cguAccepted", "must_be_accepted"))
    }
}
