package com.fermapp.api.domain

import com.fermapp.api.domain.economics.Money
import com.fermapp.api.domain.geo.Geo
import com.fermapp.api.domain.geo.Geo.Polygon
import com.fermapp.api.domain.geo.Geo.Position
import com.fermapp.api.domain.work.WorkMath
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Parcel geometry, euro formatting and timed progress. */
class GeoAndMoneyTest {

    @Test
    fun `computes area, perimeter and centre`() {
        val metrics = Geo.computeGeoMetrics(square(0.01))
        assertThat(metrics.areaHa).isEqualTo(87.8781)
        assertThat(metrics.center.lat).isEqualTo(44.705)
        assertThat(metrics.center.lng).isEqualTo(26.005)
        assertThat(metrics.perimeterM).isBetween(3800.0, 3900.0)
    }

    @Test
    fun `rejects self-intersecting outlines`() {
        val bowTie = Polygon.of(
            listOf(listOf(Position(26.0, 44.7), Position(26.01, 44.71), Position(26.01, 44.7), Position(26.0, 44.71))),
        )
        assertThat(Geo.validatePolygon(bowTie)).isEqualTo("The parcel outline intersects itself.")
        assertThat(Geo.validatePolygon(square(0.01))).isNull()
    }

    @Test
    fun `formats euro like the app`() {
        assertThat(Money.formatEuro(1250.0)).isEqualTo("€1.250")
        assertThat(Money.formatEuro(12450.5)).isEqualTo("€12.450,50")
        assertThat(Money.formatEuro(-3.456, 2)).isEqualTo("-€3,46")
        assertThat(Money.formatEuro(null)).isEqualTo("-")
        assertThat(Money.toEuro(497.0, "RON")).isEqualTo(100.0)
    }

    @Test
    fun `pauses stop the timer`() {
        val start = Instant.parse("2026-05-01T08:00:00Z")
        val progress = WorkMath.timedProgress(start, 4 * 3_600_000.0, 3_600_000.0, null, start.plusSeconds(3 * 3600))
        assertThat(progress.percent).isEqualTo(50.0)
        assertThat(progress.finished).isFalse()
        assertThat(progress.eta).isEqualTo(start.plusSeconds(5 * 3600))
    }

    private companion object {
        fun square(size: Double): Polygon = Polygon.of(
            listOf(listOf(Position(26.0, 44.7), Position(26 + size, 44.7), Position(26 + size, 44.7 + size), Position(26.0, 44.7 + size))),
        )
    }
}
