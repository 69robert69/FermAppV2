package com.fermapp.api.config

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import org.springframework.boot.SpringApplication
import org.springframework.boot.env.EnvironmentPostProcessor
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

/**
 * The TypeScript server read DATABASE_URL in the libpq form
 * `postgresql://user:password@host:port/database?schema=public`. JDBC needs the URL,
 * the user and the password separately, so the same variable keeps working unchanged.
 * JDBC_DATABASE_URL, when set, takes precedence.
 */
class DatabaseUrlEnvironmentPostProcessor : EnvironmentPostProcessor {

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        val values = HashMap<String, Any>()
        val jdbc = environment.getProperty("JDBC_DATABASE_URL")
        val raw = environment.getProperty("DATABASE_URL")
        if (jdbc.isNullOrBlank() && !raw.isNullOrBlank()) {
            values.putAll(convert(raw.trim { it <= ' ' }))
        }
        // Redis is optional: an empty REDIS_URL must not reach Spring Data Redis, which rejects it.
        val redis = environment.getProperty("REDIS_URL")
        if (!redis.isNullOrBlank()) {
            values["spring.data.redis.url"] = redis.trim { it <= ' ' }
        }
        if (values.isNotEmpty()) {
            environment.propertySources.addFirst(MapPropertySource("fermappDatabaseUrl", values))
        }
    }

    companion object {
        private val SCHEME = Regex("^postgres(ql)?://")
        private val SCHEMA_PARAMETER = Regex("(^|&)schema=")

        @JvmStatic
        fun convert(raw: String): Map<String, Any> {
            val values = HashMap<String, Any>()
            if (raw.startsWith("jdbc:")) {
                values["spring.datasource.url"] = raw
                return values
            }
            val uri = URI.create(raw.replaceFirst(SCHEME, "http://"))
            val port = if (uri.port > 0) uri.port else 5432
            val url = StringBuilder("jdbc:postgresql://").append(uri.host).append(':').append(port).append(uri.path)
            val query = uri.rawQuery
            if (!query.isNullOrBlank()) {
                // The "schema" parameter used by Prisma is "currentSchema" in the PostgreSQL JDBC driver.
                url.append('?').append(query.replace(SCHEMA_PARAMETER, "$1currentSchema="))
            }
            values["spring.datasource.url"] = url.toString()
            val userInfo = uri.rawUserInfo
            if (userInfo != null) {
                val parts = userInfo.split(":", limit = 2)
                values["spring.datasource.username"] = URLDecoder.decode(parts[0], StandardCharsets.UTF_8)
                if (parts.size > 1) {
                    values["spring.datasource.password"] = URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                }
            }
            return values
        }
    }
}
