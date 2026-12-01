package com.fermapp.api.config

import com.fermapp.api.domain.model.Role
import com.fermapp.api.security.AccessGroup
import com.fermapp.api.security.AccessInterceptor
import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.OperationCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * OpenAPI document at /api/docs.json and Swagger UI at /api/docs, as before. Each operation
 * states who may call it, from its `@Access` annotation.
 */
@Configuration
class OpenApiConfig {

    @Bean
    fun fermappOpenApi(): OpenAPI = OpenAPI()
        .info(
            Info().title("FermApp API").version("1.0.0")
                .description("Farm management API. Successful responses have the form `{ \"data\": ... }`."),
        )
        .components(
            Components().addSecuritySchemes(
                "bearerAuth",
                SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"),
            ),
        )

    @Bean
    fun accessDescription(): OperationCustomizer = OperationCustomizer { operation, handler ->
        val access = AccessInterceptor.accessOf(handler)
        if (access == null || access.value == AccessGroup.PUBLIC) {
            operation.description = "Public"
        } else {
            operation.description = "Roles: " + access.value.roles.joinToString(", ") { ROLE_NAMES.getValue(it) }
            operation.addSecurityItem(SecurityRequirement().addList("bearerAuth"))
        }
        operation
    }

    private companion object {
        val ROLE_NAMES = mapOf(
            Role.ADMIN to "Administrator",
            Role.FARM_MANAGER to "Farm Manager",
            Role.OPERATOR to "Machine Operator",
            Role.AGRONOMIST to "Agronomist Consultant",
        )
    }
}
