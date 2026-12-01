package ro.fermapp.app.presentation.loading.plants

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin
import ro.fermapp.app.presentation.loading.GROUND
import ro.fermapp.app.presentation.loading.Green
import ro.fermapp.app.presentation.loading.PlantFrame
import ro.fermapp.app.presentation.loading.PlantLoader
import ro.fermapp.app.presentation.loading.S1
import ro.fermapp.app.presentation.loading.S2
import ro.fermapp.app.presentation.loading.S3
import ro.fermapp.app.presentation.loading.S4
import ro.fermapp.app.presentation.loading.S5
import ro.fermapp.app.presentation.loading.SEED_Y
import ro.fermapp.app.presentation.loading.STEM_X
import ro.fermapp.app.presentation.loading.circlePath
import ro.fermapp.app.presentation.loading.ellipsePath
import ro.fermapp.app.presentation.loading.f
import ro.fermapp.app.presentation.loading.leafPath
import ro.fermapp.app.presentation.loading.mix
import ro.fermapp.app.presentation.loading.pop
import ro.fermapp.app.presentation.loading.seg
import ro.fermapp.app.presentation.loading.stemPath
import ro.fermapp.app.presentation.loading.stemPoint
import ro.fermapp.app.presentation.loading.trifoliatePath
import ro.fermapp.app.presentation.loading.wind

private const val MAX_H = 74.0

/** Several stems rise from the seed potato and spread into a canopy. */
private class PotatoStem(val lean: Double, val scale: Double, val from: Double, val phase: Double)

private val STEMS = listOf(
    PotatoStem(-22.0, 0.86, S1 + 0.04, 0.6),
    PotatoStem(0.0, 1.0, S1, 0.0),
    PotatoStem(20.0, 0.9, S1 + 0.07, 1.4),
)

/** New tubers on stolons beside the seed potato. */
private class Tuber(val x: Double, val y: Double, val rx: Double, val ry: Double, val angle: Double, val from: Double)

private val TUBERS = listOf(
    Tuber(74.0, 206.0, 9.0, 6.0, 0.2, S4 - 0.04),
    Tuber(128.0, 210.0, 10.0, 6.5, -0.25, S4),
    Tuber(92.0, 226.0, 8.0, 5.4, 0.4, S4 + 0.04),
    Tuber(116.0, 230.0, 7.5, 5.0, -0.1, S4 + 0.07),
)

private fun stemHeight(p: Double, i: Int): Double {
    val stem = STEMS[i]
    return (12 * seg(p, stem.from + 0.06, S3) + 44 * seg(p, S3, S4) + 18 * seg(p, S4, S5)) * stem.scale
}

private fun stemTop(p: Double, t: Double, motion: Double, i: Int, frac: Double): Pair<Double, Double> {
    val h = stemHeight(p, i)
    val stem = STEMS[i]
    return stemPoint(STEM_X, GROUND, h, stem.lean * seg(p, S2, S4), wind(t, motion, h / MAX_H, 2.2, stem.phase), frac)
}

val potatoLoader = PlantLoader(
    id = "potato",
    name = "Potato",
    stages = listOf("Seed Potato Planted", "Emergence", "Canopy Development", "Flowering", "Tuber Development", "Harvest Ready"),
    messages = listOf("Tubers are forming...", "The canopy is closing..."),
    accent = Color(0xFFC79A5B),
) { frame: PlantFrame ->
    val p = frame.progress
    val t = frame.clock
    val motion = frame.motion

    // Stolons reach out and new tubers swell beneath the canopy.
    val stolons = StringBuilder()
    for (tuber in TUBERS) {
        val g = seg(p, tuber.from - 0.06, tuber.from + 0.04)
        if (g <= 0.01) continue
        stolons.append("M$STEM_X ${SEED_Y}Q${f((STEM_X + tuber.x) / 2)} ${f(SEED_Y + 4)} ${f(STEM_X + (tuber.x - STEM_X) * g)} ${f(SEED_Y + (tuber.y - SEED_Y) * g)}")
    }
    path(stolons.toString(), stroke = Color(0xFFCDB98E), width = 0.9, round = true)
    val tubers = StringBuilder()
    for (tuber in TUBERS) {
        val g = pop(p, tuber.from, 1.0)
        tubers.append(ellipsePath(tuber.x, tuber.y, tuber.rx * g, tuber.ry * g, tuber.angle))
    }
    path(tubers.toString(), fill = Color(0xFFC79A5B), stroke = Color(0xFF8C6534), width = 0.6)

    // The seed potato, planted at the start, gives its energy and shrinks by harvest.
    val seedY = SEED_Y + 4 - 24 * (1 - seg(p, 0.0, S1 * 0.6))
    val size = pop(p, 0.0, S1 * 0.45) * (1 - 0.35 * seg(p, S4, 1.0))
    path(ellipsePath(STEM_X, seedY, 9 * size, 6.5 * size, -0.15), fill = Color(0xFFB98A50), stroke = Color(0xFF7E5A2E), width = 0.6)
    path(
        circlePath(STEM_X - 4, seedY - 1, 0.7) + circlePath(STEM_X + 3, seedY + 2, 0.6) + circlePath(STEM_X + 5, seedY - 2.5, 0.5),
        fill = Color(0xFF6E4E28),
        alpha = seg(p, 0.04, 0.1) * (1 - seg(p, S4, 1.0)),
    )

    // Sprouts push up from the eyes during emergence.
    val sprouts = StringBuilder()
    STEMS.forEachIndexed { i, stem ->
        val g = seg(p, stem.from, S2 + 0.04)
        if (g <= 0.01) return@forEachIndexed
        val top = SEED_Y - 2 - (SEED_Y - GROUND) * g
        sprouts.append("M${STEM_X + (i - 1) * 3} ${SEED_Y - 2}Q${f(STEM_X + (i - 1) * 5)} ${f((SEED_Y + top) / 2)} ${f(STEM_X + (i - 1) * 4)} ${f(top)}")
    }
    path(sprouts.toString(), stroke = Color(0xFFE3D6A6), width = 1.6, round = true, alpha = 1 - seg(p, S2 + 0.04, S2 + 0.1))

    val stems = StringBuilder()
    STEMS.forEachIndexed { i, stem ->
        val h = stemHeight(p, i)
        if (h < 0.5) return@forEachIndexed
        stems.append(stemPath(STEM_X, GROUND + 2, h + 2, stem.lean * seg(p, S2, S4), wind(t, motion, h / MAX_H, 2.2, stem.phase)))
    }
    path(stems.toString(), stroke = mix(Green.mid, Color(0xFF9A9A4A), seg(p, S5, 1.0)), width = 1.8, round = true)

    // Compound leaves build the canopy, then yellow towards harvest.
    val canopy = StringBuilder()
    for (i in STEMS.indices) {
        val h = stemHeight(p, i)
        for (k in 0 until 4) {
            val frac = 0.32 + k * 0.2
            if (h * frac < 6) continue
            val g = pop(p, S2 + 0.02 + k * 0.05 + i * 0.02, S4 + k * 0.02)
            if (g <= 0.01) continue
            val (x, y) = stemTop(p, t, motion, i, frac)
            val side = if ((i + k) % 2 == 0) 1 else -1
            val flutter = sin(t * 1.3 + k) * 0.06 * motion
            val angle = if (side > 0) -0.4 - flutter else PI + 0.4 + flutter
            canopy.append(trifoliatePath(x, y, angle, 11 * g))
            canopy.append(leafPath(x, y, angle + side * 0.9, 6 * g, 2.6 * g))
        }
    }
    path(canopy.toString(), fill = mix(Green.light, Color(0xFFC9B65A), seg(p, S5 + 0.02, 1.0)), stroke = Green.dark, width = 0.35)

    val flowerGrow = pop(p, S3 + 0.03, S4)
    val centerGrow = pop(p, S3 + 0.05, S4)
    val flowers = StringBuilder()
    val centers = StringBuilder()
    for (i in STEMS.indices) {
        val (x, y) = stemTop(p, t, motion, i, 1.0)
        for (k in 0 until 5) {
            val a = k / 5.0 * PI * 2 - PI / 2
            flowers.append(leafPath(x, y - 3, a, 3.6 * flowerGrow, 1.6 * flowerGrow))
        }
        centers.append(circlePath(x, y - 3, 1.2 * centerGrow))
    }
    val fade = 1 - seg(p, S5, 1.0)
    path(flowers.toString(), fill = Color(0xFFEDE6F4), stroke = Color(0xFFB9A7CF), width = 0.3, alpha = fade)
    path(centers.toString(), fill = Color(0xFFE8C33A), alpha = fade)
}
