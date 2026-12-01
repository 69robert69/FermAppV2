package com.fermapp.api.config

import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** `GET /health`: 200 {"status":"ok"} when the database answers, otherwise 503 {"status":"degraded"}. */
@RestController
class HealthController(private val jdbc: JdbcTemplate) {

    @GetMapping("/health")
    fun health(): ResponseEntity<Map<String, String>> =
        try {
            jdbc.queryForObject("SELECT 1", Int::class.java)
            ResponseEntity.ok(mapOf("status" to "ok"))
        } catch (error: RuntimeException) {
            ResponseEntity.status(503).body(mapOf("status" to "degraded"))
        }
}
