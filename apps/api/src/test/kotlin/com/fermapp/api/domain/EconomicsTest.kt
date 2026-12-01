package com.fermapp.api.domain

import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.domain.economics.EconomicModels.EconomicCategory
import com.fermapp.api.domain.economics.EconomicModels.SeedLine
import com.fermapp.api.domain.economics.Economics
import com.fermapp.api.domain.model.CropCode
import com.fermapp.api.domain.tillage.Tillage.TillageSystem
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test

/** Real production cost per hectare. */
class EconomicsTest {

    private val mapper = ObjectMapper()

    @Test
    fun `seed cost per hectare and bags`() {
        val cost = Economics.seedCost(SeedLine("s1", "Pioneer", "P0710", null, "SEEDS", 80_000.0, 70_000.0, 180.0, null), 10.0)
        assertThat(cost.costPerHa).isEqualTo(157.5)
        assertThat(cost.bagsNeeded).isEqualTo(8.8)
        assertThat(cost.total).isEqualTo(1575.0)
        assertThat(cost.costPer1000Seeds).isEqualTo(2.25)
        assertThat(cost.costPerKg).isNull()
    }

    @Test
    fun `parse sheet keeps only well-formed lines`() {
        val sheet = Economics.parseSheet(
            mapper.readTree(
                """
                {"seeds":[{"id":"","unit":"KG","bagSize":25,"ratePerHa":220,"pricePerBag":18}, 5],
                 "chemicals":[{"kind":"UNKNOWN"}],"revenue":{"pricePerT":"x"}}
                """.trimIndent(),
            ),
        )
        assertThat(sheet.seeds).hasSize(1)
        assertThat(sheet.seeds[0].id).isEqualTo("line-0")
        assertThat(sheet.chemicals[0].kind.name).isEqualTo("HERBICIDE")
        assertThat(sheet.revenue.pricePerT).isNull()
        assertThat(sheet.fertilizers).isEmpty()
    }

    @Test
    fun `season cost includes projected operations`() {
        val settings = Economics.parseSettings(null)
        val sheet = Economics.parseSheet(null)
        val result = Economics.computeParcelEconomics(10.0, sheet, listOf(), settings, TillageSystem.NO_TILL, CropCode.CORN, listOf())
        assertThat(result.toDate.total).isZero()
        assertThat(result.projected.map { it.type }).containsExactly("SOWING", "HARVESTING")
        assertThat(result.season.byCategory[EconomicCategory.FUEL]).isPositive()
        assertThat(result.season.total).isEqualTo(result.season.byCategory.values.sum(), Offset.offset(0.05))
    }
}
