package com.fermapp.api.config

import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated

/**
 * Typed configuration, bound from application.yml (which reads the same environment
 * variables as the TypeScript server). Invalid values stop the application at startup,
 * like the zod schema in config/env.ts did.
 *
 * Required strings stay nullable: a missing value must reach the validator, which names it,
 * instead of failing in the constructor.
 */
@Validated
@ConfigurationProperties(prefix = "fermapp")
@JvmRecord
final data class AppProperties(
    @field:NotBlank val environment: String?,
    @field:NotBlank val corsOrigins: String?,
    val redisUrl: String?,
    @field:NotBlank
    @field:Size(min = 32, message = "JWT_ACCESS_SECRET must be at least 32 characters long.")
    val jwtAccessSecret: String?,
    @field:Positive val jwtAccessTtlSeconds: Int,
    @field:Positive val refreshTokenTtlDays: Int,
    val openweatherApiKey: String?,
    val sentinelClientId: String?,
    val sentinelClientSecret: String?,
    @field:NotBlank val sentinelTokenUrl: String?,
    @field:NotBlank val sentinelApiUrl: String?,
    val anthropicApiKey: String?,
    @field:NotBlank val anthropicModel: String?,
    val mqttUrl: String?,
    val mqttUsername: String?,
    val mqttPassword: String?,
    val expoAccessToken: String?,
    @field:NotBlank val uploadDir: String?,
    val jobsEnabled: Boolean,
    val seedDemoData: Boolean,
    @field:Min(1) val globalRateLimitPerMinute: Int,
) {

    val isTest: Boolean
        get() = environment == "test"

    val isProduction: Boolean
        get() = environment == "production"

    fun corsOriginList(): List<String> =
        corsOrigins!!.split(",").map { origin -> origin.trim { it <= ' ' } }.filter { it.isNotEmpty() }

    fun hasRedis(): Boolean = present(redisUrl)

    fun hasOpenWeather(): Boolean = present(openweatherApiKey)

    fun hasSentinel(): Boolean = present(sentinelClientId) && present(sentinelClientSecret)

    fun hasAnthropic(): Boolean = present(anthropicApiKey)

    fun hasMqtt(): Boolean = present(mqttUrl)

    fun hasExpoToken(): Boolean = present(expoAccessToken)

    private fun present(value: String?): Boolean = !value.isNullOrBlank()
}
