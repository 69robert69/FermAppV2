package com.fermapp.api.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.common.json.JsonFormats
import com.fermapp.api.common.web.BodySizeLimitFilter
import com.fermapp.api.common.web.GlobalRateLimitFilter
import com.fermapp.api.common.web.IdempotencyFilter
import com.fermapp.api.common.web.IdempotencyInterceptor
import com.fermapp.api.common.web.IdempotencyService
import com.fermapp.api.common.web.RateLimiter
import com.fermapp.api.common.web.RouteRateLimitInterceptor
import com.fermapp.api.security.AccessInterceptor
import com.fermapp.api.security.AuthContextArgumentResolver
import java.time.Instant
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.convert.converter.Converter
import org.springframework.format.FormatterRegistry
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * The request pipeline, in the order of the Express app: global rate limit, body size limit,
 * then for each route its own rate limit, authentication and roles, and idempotency.
 */
@Configuration
class WebConfig(
    private val routeRateLimit: RouteRateLimitInterceptor,
    private val access: AccessInterceptor,
    private val idempotency: IdempotencyInterceptor,
    private val authResolver: AuthContextArgumentResolver,
) : WebMvcConfigurer {

    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(routeRateLimit).addPathPatterns("/api/v1/**").order(1)
        registry.addInterceptor(access).addPathPatterns("/api/v1/**").order(2)
        registry.addInterceptor(idempotency).addPathPatterns("/api/v1/**").order(3)
    }

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(authResolver)
    }

    /** Query dates are read like `z.coerce.date()`: ISO dates, ISO date-times and epoch milliseconds. */
    override fun addFormatters(registry: FormatterRegistry) {
        registry.addConverter(String::class.java, Instant::class.java, Converter { value ->
            JsonFormats.LenientInstantDeserializer.parse(value.trim { it <= ' ' })
                ?: throw IllegalArgumentException("Invalid date")
        })
    }

    @Bean
    fun globalRateLimitFilter(limiter: RateLimiter): FilterRegistrationBean<GlobalRateLimitFilter> =
        FilterRegistrationBean(GlobalRateLimitFilter(limiter)).apply {
            order = Ordered.HIGHEST_PRECEDENCE + 10
            addUrlPatterns("/api/v1/*")
        }

    @Bean
    fun bodySizeLimitFilter(mapper: ObjectMapper): FilterRegistrationBean<BodySizeLimitFilter> =
        FilterRegistrationBean(BodySizeLimitFilter(mapper)).apply {
            order = Ordered.HIGHEST_PRECEDENCE + 20
        }

    @Bean
    fun idempotencyFilter(service: IdempotencyService, mapper: ObjectMapper): FilterRegistrationBean<IdempotencyFilter> =
        FilterRegistrationBean(IdempotencyFilter(service, mapper)).apply {
            order = Ordered.HIGHEST_PRECEDENCE + 30
            addUrlPatterns("/api/v1/*")
        }
}
