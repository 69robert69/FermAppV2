package ro.fermapp.app.presentation.loading.plants

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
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
import ro.fermapp.app.presentation.loading.leafPath
import ro.fermapp.app.presentation.loading.mix
import ro.fermapp.app.presentation.loading.roots
import ro.fermapp.app.presentation.loading.seed
import ro.fermapp.app.presentation.loading.seg
import ro.fermapp.app.presentation.loading.sprout
import ro.fermapp.app.presentation.loading.stemPath
import ro.fermapp.app.presentation.loading.stemPoint
import ro.fermapp.app.presentation.loading.wind

private const val MAX_H = 124.0
private val RIPE = Color(0xFFD9B43A)

/**
 * The main shoot and its tillers: each starts as a short leafy shoot, then elongates into a
 * stem carrying a head. Tillers appear during tillering.
 */
private class Shoot(val lean: Double, val scale: Double, val from: Double, val phase: Double)

private val SHOOTS = listOf(
    Shoot(0.0, 1.0, S2, 0.0),
    Shoot(-14.0, 0.9, S3, 1.1),
    Shoot(14.0, 0.92, S3 + 0.03, 2.3),
    Shoot(-26.0, 0.78, S3 + 0.07, 3.1),
    Shoot(26.0, 0.8, S3 + 0.1, 4.2),
)

/** Leafy shoot first, then stem elongation lifts every shoot together. */
private fun shootHeight(p: Double, i: Int): Double {
    val shoot = SHOOTS[i]
    return (18 * seg(p, shoot.from, shoot.from + 0.12) + 96 * seg(p, S4, S5 + 0.04) + 10 * seg(p, S5, 1.0)) * shoot.scale
}

private fun sway(t: Double, motion: Double, i: Int, h: Double) = wind(t, motion, h / MAX_H, 4.0, SHOOTS[i].phase * 0.25)

private fun stems(p: Double, t: Double, motion: Double): String {
    val d = StringBuilder()
    for (i in SHOOTS.indices) {
        val h = shootHeight(p, i)
        if (h < 0.5) continue
        val shoot = SHOOTS[i]
        d.append(stemPath(STEM_X, GROUND + 2, h + 2, shoot.lean * seg(p, shoot.from, shoot.from + 0.12), sway(t, motion, i, h)))
    }
    return d.toString()
}

private fun blades(p: Double, t: Double, motion: Double): String {
    val d = StringBuilder()
    for (i in SHOOTS.indices) {
        val shoot = SHOOTS[i]
        val g = seg(p, shoot.from + 0.02, shoot.from + 0.14)
        if (g <= 0.01) continue
        val h = shootHeight(p, i)
        val lean = shoot.lean * seg(p, shoot.from, shoot.from + 0.12)
        val s = sway(t, motion, i, h)
        // Two narrow blades per shoot, one low and one higher up the stem.
        for (k in 0 until 2) {
            val frac = if (k == 0) min(0.9, 10 / max(h, 1.0)) else 0.42
            if (k == 1 && h < 30) continue
            val (x, y) = stemPoint(STEM_X, GROUND, h, lean, s, frac)
            val side = if ((i + k) % 2 == 0) 1 else -1
            val len = (if (k == 0) 20.0 else 26.0) * g * shoot.scale
            val flutter = sin(t * 1.6 + i) * 0.05 * motion
            val angle = if (side > 0) -0.55 - flutter else PI + 0.55 + flutter
            d.append(leafPath(x, y, angle, len, len * 0.07, len * 0.32, 0.4))
        }
    }
    return d.toString()
}

/** Heads build up grain by grain, then their awns grow. */
private fun heads(p: Double, t: Double, motion: Double, awns: Boolean): String {
    val g = seg(p, S5 - 0.02, 1.0)
    if (g <= 0.01) return ""
    val d = StringBuilder()
    for (i in SHOOTS.indices) {
        val h = shootHeight(p, i)
        val lean = SHOOTS[i].lean
        val s = sway(t, motion, i, h)
        val (x, y) = stemPoint(STEM_X, GROUND, h, lean, s, 1.0)
        val dirX = (lean + s) / max(h, 1.0)
        // Math.round in the original rounds halves up; roundToInt does too for positive values.
        val grains = (7 * g * SHOOTS[i].scale).roundToInt()
        for (k in 0 until grains) {
            val gy = y - 2 - k * 2.6
            val gx = x + dirX * (k * 2.6)
            for (side in intArrayOf(-1, 1)) {
                val cx = gx + side * 1.25
                if (awns) d.append("M${f(cx)} ${f(gy - 1)}l${f(side * 1.6)} ${f(-6 * g)}") else d.append(ellipsePath(cx, gy, 1.3, 1.9, side * 0.4))
            }
        }
    }
    return d.toString()
}

val wheatLoader = PlantLoader(
    id = "wheat",
    name = "Wheat",
    stages = listOf("Seed", "Germination", "Emergence", "Tillering", "Stem Elongation", "Mature Head"),
    messages = listOf("Tillers are spreading...", "Heads are filling..."),
    accent = RIPE,
) { frame: PlantFrame ->
    val p = frame.progress
    val t = frame.clock
    val motion = frame.motion
    roots(frame, RootKind.FIBROUS)
    seed(frame, 4.2, 2.4, Color(0xFFC9A266))
    sprout(frame)
    path(stems(p, t, motion), stroke = mix(Green.mid, RIPE, seg(p, S5, 1.0)), width = 1.5, round = true)
    path(blades(p, t, motion), fill = mix(Green.light, Color(0xFFC9C46A), seg(p, S5 + 0.04, 1.0)), stroke = Green.dark, width = 0.3)
    path(heads(p, t, motion, true), stroke = Color(0xFFE6CF7E), width = 0.45, round = true)
    path(heads(p, t, motion, false), fill = mix(Color(0xFFB7CF7A), RIPE, seg(p, S5 + 0.03, 1.0)), stroke = Color(0xFF9C7F2A), width = 0.3)
}
