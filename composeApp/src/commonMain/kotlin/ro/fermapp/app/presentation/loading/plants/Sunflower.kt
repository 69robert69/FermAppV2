package ro.fermapp.app.presentation.loading.plants

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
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
import ro.fermapp.app.presentation.loading.circlePath
import ro.fermapp.app.presentation.loading.leafPath
import ro.fermapp.app.presentation.loading.pop
import ro.fermapp.app.presentation.loading.ribPath
import ro.fermapp.app.presentation.loading.roots
import ro.fermapp.app.presentation.loading.seed
import ro.fermapp.app.presentation.loading.seg
import ro.fermapp.app.presentation.loading.sprout
import ro.fermapp.app.presentation.loading.stemPath
import ro.fermapp.app.presentation.loading.stemPoint
import ro.fermapp.app.presentation.loading.wind

private const val MAX_H = 118.0
private const val PETALS = 18

private fun height(p: Double) = 40 * seg(p, S2, S3) + 50 * seg(p, S3, S4) + 28 * seg(p, S4, S5)

/** Broad heart-shaped leaves in pairs up the stem. */
private class SunflowerLeaf(val h: Double, val len: Double, val from: Double, val to: Double)

private val LEAVES = listOf(
    SunflowerLeaf(12.0, 13.0, S2 + 0.04, S3 + 0.02),
    SunflowerLeaf(30.0, 22.0, S3 + 0.02, S4 - 0.02),
    SunflowerLeaf(52.0, 26.0, S3 + 0.08, S4 + 0.03),
    SunflowerLeaf(74.0, 22.0, S4 - 0.02, S5),
    SunflowerLeaf(94.0, 16.0, S4 + 0.06, S5 + 0.04),
)

private fun headAt(p: Double, t: Double, motion: Double): Pair<Double, Double> {
    val h = height(p)
    return stemPoint(STEM_X, GROUND, h, 0.0, wind(t, motion, h / MAX_H, 2.6), 1.0)
}

private fun leaves(p: Double, t: Double, motion: Double, ribs: Boolean): String {
    val h = height(p)
    val sway = wind(t, motion, h / MAX_H, 2.6)
    val d = StringBuilder()
    LEAVES.forEachIndexed { i, leaf ->
        if (h < leaf.h + 2) return@forEachIndexed
        val g = pop(p, leaf.from, leaf.to)
        if (g <= 0.01) return@forEachIndexed
        val (x, y) = stemPoint(STEM_X, GROUND, h, 0.0, sway, leaf.h / h)
        val flutter = sin(t * 1.5 + i * 1.3) * 0.06 * motion
        for (side in intArrayOf(-1, 1)) {
            val angle = if (side < 0) PI + 0.35 + flutter else -0.35 - flutter
            val len = leaf.len * g * (if (side < 0) 1.0 else 0.92)
            d.append(if (ribs) ribPath(x, y, angle, len, len * 0.2) else leafPath(x, y, angle, len, len * 0.42, len * 0.2, 0.36))
        }
    }
    return d.toString()
}

val sunflowerLoader = PlantLoader(
    id = "sunflower",
    name = "Sunflower",
    stages = listOf("Seed", "Germination", "Stem Growth", "Leaf Development", "Bud Formation", "Fully Open Flower"),
    messages = listOf("Turning towards the sun...", "The bud is forming..."),
    accent = Color(0xFFF4C534),
) { frame: PlantFrame ->
    val p = frame.progress
    val t = frame.clock
    val motion = frame.motion
    val h = height(p)
    roots(frame, RootKind.TAP)
    seed(frame, 5.4, 2.8, Color(0xFF2F2A22), stripe = Color(0xFFC9BFA4))
    sprout(frame)
    path(stemPath(STEM_X, GROUND + 2, h + 2, 0.0, wind(t, motion, h / MAX_H, 2.6)), stroke = Green.mid, width = 2 + 2.6 * seg(p, S2, S5), round = true)
    path(leaves(p, t, motion, false), fill = Green.light, stroke = Green.dark, width = 0.4)
    path(leaves(p, t, motion, true), stroke = Green.rib, width = 0.5, alpha = 0.55)

    val (x, y) = headAt(p, t, motion)
    // The bud swells, then its green bracts part as the petals push out.
    val budGrow = pop(p, S4 + 0.02, S5)
    val bud = StringBuilder(circlePath(x, y, 6.5 * budGrow))
    for (k in 0 until 10) {
        val a = k / 10.0 * PI * 2
        bud.append(leafPath(x + cos(a) * 5 * budGrow, y + sin(a) * 5 * budGrow, a, 5.5 * budGrow, 1.8 * budGrow))
    }
    path(bud.toString(), fill = Color(0xFF6E9A45), stroke = Green.deep, width = 0.4)

    val open = pop(p, S5, 1.0)
    if (open > 0.01) {
        val petals = StringBuilder()
        for (layer in 0 until 2) {
            for (k in 0 until PETALS) {
                val a = (k + layer * 0.5) / PETALS * PI * 2 + sin(t * 0.8) * 0.02 * motion
                val len = (if (layer == 1) 13.0 else 15.0) * open
                petals.append(leafPath(x + cos(a) * 8, y + sin(a) * 8, a, len, len * 0.24, 0.0, 0.5))
            }
        }
        path(petals.toString(), fill = Color(0xFFF4C534), stroke = Color(0xFFD9961C), width = 0.4)
    }
    path(circlePath(x, y, 9.5 * seg(p, S5 + 0.02, 1.0)), fill = Color(0xFF5B3A19))

    val seedsGrow = seg(p, S5 + 0.06, 1.0)
    if (seedsGrow > 0.01) {
        val seeds = StringBuilder()
        for (k in 0 until 40) {
            val r = 8.4 * sqrt((k + 0.5) / 40) * seedsGrow
            val a = k * 2.39996
            seeds.append(circlePath(x + r * cos(a), y + r * sin(a), 0.5))
        }
        path(seeds.toString(), fill = Color(0xFFB07E35), alpha = seedsGrow)
    }
}
