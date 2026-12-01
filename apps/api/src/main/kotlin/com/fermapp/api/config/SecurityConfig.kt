package com.fermapp.api.config

import com.fermapp.api.security.JwtAuthenticationFilter
import com.fermapp.api.security.JwtService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.header.writers.StaticHeadersWriter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

/**
 * Stateless security. The JWT filter authenticates the request; which roles may call an
 * endpoint is declared per handler with `@Access` and enforced by the AccessInterceptor,
 * so the error bodies stay exactly the API's own. The response headers reproduce helmet's
 * defaults (without a Content-Security-Policy, as before).
 */
@Configuration
class SecurityConfig {

    @Bean
    fun securityFilterChain(http: HttpSecurity, jwtService: JwtService, properties: AppProperties): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout { it.disable() }
            .requestCache { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .cors { it.configurationSource(corsConfigurationSource(properties)) }
            .authorizeHttpRequests { it.anyRequest().permitAll() }
            .addFilterBefore(JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter::class.java)
            .headers { headers ->
                headers
                    .defaultsDisabled()
                    .contentTypeOptions { }
                    .frameOptions { it.sameOrigin() }
                    .addHeaderWriter(StaticHeadersWriter("Strict-Transport-Security", "max-age=31536000; includeSubDomains"))
                    .addHeaderWriter(StaticHeadersWriter("Cross-Origin-Opener-Policy", "same-origin"))
                    .addHeaderWriter(StaticHeadersWriter("Cross-Origin-Resource-Policy", "same-origin"))
                    .addHeaderWriter(StaticHeadersWriter("Origin-Agent-Cluster", "?1"))
                    .addHeaderWriter(StaticHeadersWriter("Referrer-Policy", "no-referrer"))
                    .addHeaderWriter(StaticHeadersWriter("X-DNS-Prefetch-Control", "off"))
                    .addHeaderWriter(StaticHeadersWriter("X-Download-Options", "noopen"))
                    .addHeaderWriter(StaticHeadersWriter("X-Permitted-Cross-Domain-Policies", "none"))
                    .addHeaderWriter(StaticHeadersWriter("X-XSS-Protection", "0"))
            }
        return http.build()
    }

    private fun corsConfigurationSource(properties: AppProperties): CorsConfigurationSource {
        val configuration = CorsConfiguration()
        configuration.allowedOrigins = properties.corsOriginList()
        configuration.allowedMethods = listOf("GET", "HEAD", "PUT", "PATCH", "POST", "DELETE")
        configuration.allowedHeaders = listOf("*")
        configuration.exposedHeaders = listOf("Content-Disposition", "Idempotency-Replayed", "RateLimit", "RateLimit-Policy")
        val source = UrlBasedCorsConfigurationSource()
        source.registerCorsConfiguration("/**", configuration)
        return source
    }
}
