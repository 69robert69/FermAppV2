package com.fermapp.api.security

import com.fermapp.api.common.error.Errors
import com.fermapp.api.config.AppProperties
import com.fermapp.api.domain.model.Role
import com.nimbusds.jose.jwk.source.ImmutableSecret
import com.nimbusds.jose.proc.SecurityContext
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.stereotype.Service

/**
 * Access tokens: HS256 JWTs with `sub` = user id, `farmId`, `role` and
 * `iss` = "fermapp". The format is the one jsonwebtoken produced, so tokens issued by
 * the previous server keep working with the same secret.
 */
@Service
class JwtService(private val properties: AppProperties) {

    private val encoder: JwtEncoder
    private val decoder: JwtDecoder

    init {
        val key = SecretKeySpec(properties.jwtAccessSecret!!.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
        encoder = NimbusJwtEncoder(ImmutableSecret<SecurityContext>(key))
        val nimbus = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build()
        // jsonwebtoken has no clock tolerance by default, so neither does this validator.
        nimbus.setJwtValidator(
            DelegatingOAuth2TokenValidator(JwtTimestampValidator(Duration.ZERO), JwtIssuerValidator(ISSUER)),
        )
        decoder = nimbus
    }

    fun sign(auth: AuthContext): String {
        val now = Instant.now()
        val claims = JwtClaimsSet.builder()
            .subject(auth.userId.toString())
            .issuer(ISSUER)
            .issuedAt(now)
            .expiresAt(now.plusSeconds(properties.jwtAccessTtlSeconds.toLong()))
            .claim("farmId", auth.farmId.toString())
            .claim("role", auth.role.name)
            .build()
        val header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build()
        return encoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
    }

    /** Verifies the token; any problem becomes 401 "Your session has expired...". */
    fun verify(token: String): AuthContext {
        try {
            val jwt: Jwt = decoder.decode(token)
            return AuthContext(
                UUID.fromString(jwt.subject),
                UUID.fromString(jwt.getClaimAsString("farmId")),
                Role.valueOf(jwt.getClaimAsString("role")),
            )
        } catch (e: JwtException) {
            throw Errors.unauthorized(EXPIRED_MESSAGE)
        } catch (e: IllegalArgumentException) {
            throw Errors.unauthorized(EXPIRED_MESSAGE)
        } catch (e: NullPointerException) {
            throw Errors.unauthorized(EXPIRED_MESSAGE)
        }
    }

    fun accessTtlSeconds(): Int = properties.jwtAccessTtlSeconds

    companion object {
        const val ISSUER = "fermapp"
        const val EXPIRED_MESSAGE = "Your session has expired. Please sign in again."
    }
}
