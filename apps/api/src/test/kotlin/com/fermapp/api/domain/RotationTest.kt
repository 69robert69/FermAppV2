package com.fermapp.api.domain

import com.fermapp.api.domain.crops.Crops
import com.fermapp.api.domain.model.CropCode
import com.fermapp.api.domain.rotation.Rotation
import com.fermapp.api.domain.rotation.Rotation.CropHistoryEntry
import com.fermapp.api.domain.rotation.Rotation.RotationVerdict
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The crop rotation rules, with the same expectations as the TypeScript domain tests. */
class RotationTest {

    @Test
    fun `corn after soybean is recommended`() {
        val result = Rotation.evaluateRotation(
            CropCode.CORN, 2026, listOf(CropHistoryEntry(CropCode.SOY, 2025), CropHistoryEntry(CropCode.WHEAT, 2024)),
        )
        assertThat(result.score).isEqualTo(90)
        assertThat(result.verdict).isEqualTo(RotationVerdict.RECOMMENDED)
        assertThat(result.explanation).isEqualTo("Corn uses the nitrogen left in the soil by soybean.")
    }

    @Test
    fun `sunflower too soon is capped below acceptable`() {
        val result = Rotation.evaluateRotation(CropCode.SUNFLOWER, 2026, listOf(CropHistoryEntry(CropCode.SUNFLOWER, 2024)))
        assertThat(result.verdict).isEqualTo(RotationVerdict.NOT_RECOMMENDED)
        assertThat(result.score).isLessThan(Rotation.THRESHOLD_ACCEPTABLE)
        assertThat(result.factors[0].code).isEqualTo("MIN_BREAK")
        assertThat(result.label).isEqualTo("❌ Not recommended")
    }

    @Test
    fun `empty history is indicative`() {
        val result = Rotation.evaluateRotation(CropCode.WHEAT, 2026, listOf())
        assertThat(result.score).isEqualTo(70)
        assertThat(result.factors.map { it.code }).containsExactly("NO_HISTORY")
    }

    @Test
    fun `ranking is sorted by score`() {
        val ranked = Rotation.rankRotationOptions(2027, listOf(CropHistoryEntry(CropCode.CORN, 2026)), Crops.CROP_CODES)
        assertThat(ranked).hasSize(Crops.CROP_CODES.size)
        assertThat(ranked).isSortedAccordingTo { a, b -> b.score.compareTo(a.score) }
    }
}
