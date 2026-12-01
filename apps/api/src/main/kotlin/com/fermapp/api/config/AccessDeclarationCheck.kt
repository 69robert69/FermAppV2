package com.fermapp.api.config

import com.fermapp.api.security.AccessInterceptor
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * Fails closed: the application refuses to start if an /api/v1 endpoint does not declare
 * who may call it. In the TypeScript router the roles were a required field of every route.
 */
@Component
class AccessDeclarationCheck(
    @param:Qualifier("requestMappingHandlerMapping") private val mapping: RequestMappingHandlerMapping,
) {

    @EventListener(ApplicationReadyEvent::class)
    fun verify() {
        val missing = mutableListOf<String>()
        mapping.handlerMethods.forEach { (info, method) ->
            val api = info.patternValues.any { it.startsWith("/api/v1") }
            if (api && AccessInterceptor.accessOf(method) == null) {
                missing.add("$info -> $method")
            }
        }
        check(missing.isEmpty()) { "Endpoints without @Access: $missing" }
    }
}
