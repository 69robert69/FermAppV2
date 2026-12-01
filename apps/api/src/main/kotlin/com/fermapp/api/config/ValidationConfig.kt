package com.fermapp.api.config

import org.openapitools.jackson.nullable.JsonNullableJakartaValueExtractor
import org.springframework.boot.autoconfigure.validation.ValidationConfigurationCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Lets Jakarta Validation look inside `JsonNullable<T>`: constraints on a PATCH field
 * apply to its value when the field is present and are skipped when it is absent.
 *
 * The extractor is the one jackson-databind-nullable ships. The library also lists it in
 * META-INF/services; registering it here keeps it in place whatever the validator discovers.
 * (Kotlin cannot declare an extractor itself: Hibernate Validator needs `@ExtractedValue` on the
 * wildcard of `JsonNullable<?>`, and Kotlin has no annotated wildcard.)
 */
@Configuration
class ValidationConfig {

    @Bean
    fun jsonNullableExtractor(): ValidationConfigurationCustomizer =
        ValidationConfigurationCustomizer { it.addValueExtractor(JsonNullableJakartaValueExtractor()) }
}
