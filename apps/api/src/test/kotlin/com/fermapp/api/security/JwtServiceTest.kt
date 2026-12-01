package com.fermapp.api.security

import com.fermapp.api.common.error.ApiException
import com.fermapp.api.config.AppProperties
import com.fermapp.api.domain.model.Role
import java.util.UUID
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/** Access tokens: round trip, tampering and the secret check. */
class JwtServiceTest {

    private val jwt = JwtService(properties("test-secret-test-secret-test-secret-123456"))

    @Test
    fun `signs and verifies the same context`() {
        val auth = AuthContext(UUID.randomUUID(), UUID.randomUUID(), Role.AGRONOMIST)
        assertThat(jwt.verify(jwt.sign(auth))).isEqualTo(auth)
    }

    @Test
    fun `rejects a token signed with another secret`() {
        val other = JwtService(properties("another-secret-another-secret-another-1"))
        val token = other.sign(AuthContext(UUID.randomUUID(), UUID.randomUUID(), Role.ADMIN))
        assertThatThrownBy { jwt.verify(token) }
            .isInstanceOf(ApiException::class.java)
            .hasMessage(JwtService.EXPIRED_MESSAGE)
    }

    @Test
    fun `rejects garbage`() {
        assertThatThrownBy { jwt.verify("not-a-token") }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `hashes like node crypto`() {
        assertThat(TokenHashing.sha256("abc")).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    private companion object {
        fun properties(secret: String) = AppProperties(
            "test", "http://localhost:8081", null, secret, 900, 30, null, null, null,
            "https://identity.example/token", "https://sh.example", null, "claude-opus-5-5", null, null, null, null,
            ".tmp/uploads", false, false, 600,
        )
    }
}
