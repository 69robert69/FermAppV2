package ro.fermapp.app.presentation.loading.plants

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import ro.fermapp.app.presentation.loading.GROUND
import ro.fermapp.app.presentation.loading.Green
import ro.fermapp.app.presentation.loading.PlantFrame
import ro.fermapp.app.presentation.loading.PlantLoader
import ro.fermapp.app.presentation.loading.RootKind
import ro.fermapp.app.presentation.loading.S2
import ro.fermapp.app.presentation.loading.S3
import ro.fermapp.app.presentation.loading.S4
import ro.fermapp.app.presentation.loading.S5
import ro.fermapp.app.presentation.loading.STEM_X
import ro.fermapp.app.presentation.loading.ellipsePath
import ro.fermapp.app.presentation.loading.f
import ro.fermapp.app.presentation.loading.pop
import ro.fermapp.app.presentation.loading.roots
import ro.fermapp.app.presentation.loading.seed
import ro.fermapp.app.presentation.loading.seg
import ro.fermapp.app.presentation.loading.sprout
import ro.fermapp.app.presentation.loading.stemPath
import ro.fermapp.app.presentation.loading.stemPoint
import ro.fermapp.app.presentation.loading.trifoliatePath
import ro.fermapp.app.presentation.loading.wind

private const val MAX_H = 104.0
private const val CUT_Y = GROUND - 22

/** A crown of stems that thickens into a dense stand. */
private class AlfalfaStem(val lean: Double, val scale: Double, val from: Double, val phase: Double)

private val STEMS = listOf(
    AlfalfaStem(0.0, 1.0, S2, 0.0),
    AlfalfaStem(-12.0, 0.92, S3, 0.8),
    AlfalfaStem(12.0, 0.95, S3 + 0.03, 1.6),
    AlfalfaStem(-24.0, 0.8, S3 + 0.07, 2.4),
    AlfalfaStem(24.0, 0.84, S3 + 0.1, 3.1),
    AlfalfaStem(-6.0, 0.86, S4, 3.9),
    AlfalfaStem(7.0, 0.88, S4 + 0.03, 4.6),
)

private fun stemHeight(p: Double, i: Int): Double {
    val stem = STEMS[i]
    return (14 * seg(p, stem.from, stem.from + 0.1) + 74 * seg(p, max(stem.from, S3), S5) + 16 * seg(p, S5, 1.0)) * stem.scale
}

private fun lean(p: Double, i: Int) = STEMS[i].lean * seg(p, STEMS[i].from, STEMS[i].from + 0.1)

private fun point(p: Double, t: Double, motion: Double, i: Int, frac: Double): Pair<Double, Double> {
    val h = stemHeight(p, i)
    return stemPoint(STEM_X, GROUND, h, lean(p, i), wind(t, motion, h / MAX_H, 3.0, STEMS[i].phase * 0.3), frac)
}

val alfalfaLoader = PlantLoader(
    id = "alfalfa",
    name = "Alfalfa",
    stages = listOf("Seed", "Germination", "Emergence", "Vegetative Growth", "Mature Crop", "Ready for Cutting"),
    messages = listOf("The stand is thickening...", "First flowers are opening..."),
    accent = Color(0xFF9C7FD0),
) { frame: PlantFrame ->
    val p = frame.progress
    val t = frame.clock
    val motion = frame.motion
    roots(frame, RootKind.TAP)
    seed(frame, 3.2, 2.2, Color(0xFFC2A24E))
    sprout(frame)

    val stems = StringBuilder()
    for (i in STEMS.indices) {
        val h = stemHeight(p, i)
        if (h < 0.5) continue
        stems.append(stemPath(STEM_X, GROUND + 2, h + 2, lean(p, i), wind(t, motion, h / MAX_H, 3.0, STEMS[i].phase * 0.3)))
    }
    path(stems.toString(), stroke = Green.mid, width = 1.3, round = true)

    // Small trifoliate leaves all along every stem.
    val leaves = StringBuilder()
    for (i in STEMS.indices) {
        val h = stemHeight(p, i)
        val count = min(5, floor(h / 16).toInt())
        for (k in 0 until count) {
            val frac = (k + 0.7) / (count + 0.4)
            val g = pop(p, STEMS[i].from + 0.04 + k * 0.04, STEMS[i].from + 0.16 + k * 0.05)
            if (g <= 0.01) continue
            val (x, y) = point(p, t, motion, i, frac)
            val side = if ((i + k) % 2 == 0) 1 else -1
            val flutter = sin(t * 1.8 + i + k) * 0.08 * motion
            leaves.append(trifoliatePath(x, y, if (side > 0) -0.6 - flutter else PI + 0.6 + flutter, 6.2 * g))
        }
    }
    path(leaves.toString(), fill = Green.light, stroke = Green.dark, width = 0.3)

    // Purple racemes open at the stem tips when the crop is ready.
    val flowerGrow = pop(p, S5 - 0.02, 1.0)
    if (flowerGrow > 0.01) {
        val flowers = StringBuilder()
        for (i in STEMS.indices) {
            val (x, y) = point(p, t, motion, i, 1.0)
            for (k in 0 until 6) {
                val a = -PI / 2 + (k - 2.5) * 0.45
                flowers.append(ellipsePath(x + cos(a) * 2.6 * flowerGrow, y - 2 + sin(a) * 3 * flowerGrow, 1.3 * flowerGrow, 2 * flowerGrow, a + PI / 2))
            }
        }
        path(flowers.toString(), fill = Color(0xFF8E6BC2), stroke = Color(0xFF6A4B98), width = 0.25)
    }

    // A dashed line marks the cutting height once the crop is ready.
    val cut = seg(p, S5 + 0.06, 1.0)
    if (cut > 0.01) {
        path(
            "M${f(STEM_X - 44 * cut)} ${CUT_Y}L${f(STEM_X + 44 * cut)} $CUT_Y",
            stroke = Color(0xFFF0ECDB),
            width = 0.8,
            alpha = 0.85 * cut,
            dash = floatArrayOf(3f, 3f),
        )
    }
}
