package com.fermapp.api.security

import java.nio.charset.StandardCharsets
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.stereotype.Component

/**
 * bcrypt with cost 12, compatible with the hashes bcryptjs produced. bcrypt only reads the
 * first 72 bytes of a password; bcryptjs truncated silently, so this class does the same
 * instead of letting Spring Security reject longer multi-byte passwords.
 */
@Component
class PasswordHasher {

    private val encoder = BCryptPasswordEncoder(ROUNDS)

    /** Comparing against a fake hash keeps the same response time for non-existent accounts. */
    private val dummyHash: String = encoder.encode("fermapp-dummy-password")

    fun hash(password: String): String = encoder.encode(truncate(password))

    fun matches(password: String, hash: String?): Boolean = encoder.matches(truncate(password), hash ?: dummyHash)

    private companion object {
        const val ROUNDS = 12
        const val MAX_BYTES = 72

        fun truncate(password: String): String {
            val bytes = password.toByteArray(StandardCharsets.UTF_8)
            if (bytes.size <= MAX_BYTES) {
                return password
            }
            // Cut on a character boundary so the string stays valid UTF-8, as bcryptjs effectively did.
            var end = MAX_BYTES
            while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) {
                end--
            }
            return String(bytes, 0, end, StandardCharsets.UTF_8)
        }
    }
}
