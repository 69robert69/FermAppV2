package com.fermapp.api.common

import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.common.json.JsonFormats
import com.fermapp.api.domain.geo.Geo.Polygon
import com.fermapp.api.domain.geo.Geo.Position
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The JSON stays identical to what the Node.js server produced. */
class JsonFormatsTest {

    private val mapper = ObjectMapper().registerModule(JsonFormats.module())

    @Test
    fun `instants have milliseconds and Z`() {
        assertThat(mapper.writeValueAsString(Instant.parse("2026-11-26T09:00:00Z"))).isEqualTo("\"2026-11-26T09:00:00.000Z\"")
    }

    @Test
    fun `integral doubles print as integers`() {
        assertThat(mapper.writeValueAsString(mapOf("a" to 6.0))).isEqualTo("{\"a\":6}")
        assertThat(mapper.writeValueAsString(mapOf("a" to 2.5))).isEqualTo("{\"a\":2.5}")
        assertThat(mapper.writeValueAsString(doubleArrayOf(350.0, 7.5))).isEqualTo("[350,7.5]")
    }

    @Test
    fun `dates are read like zod coerce`() {
        assertThat(mapper.readValue("\"2026-04-05\"", Instant::class.java)).isEqualTo(Instant.parse("2026-04-05T00:00:00Z"))
        assertThat(mapper.readValue("\"2026-04-05T10:00:00+03:00\"", Instant::class.java))
            .isEqualTo(Instant.parse("2026-04-05T07:00:00Z"))
        assertThat(mapper.readValue("1700000000000", Instant::class.java)).isEqualTo(Instant.ofEpochMilli(1_700_000_000_000L))
    }

    @Test
    fun `polygons are GeoJSON`() {
        val polygon = Polygon.of(listOf(listOf(Position(26.0, 44.7), Position(26.01, 44.7))))
        val json = mapper.writeValueAsString(polygon)
        assertThat(json).isEqualTo("{\"type\":\"Polygon\",\"coordinates\":[[[26,44.7],[26.01,44.7]]]}")
        assertThat(mapper.readValue(json, Polygon::class.java)).isEqualTo(polygon)
    }
}
