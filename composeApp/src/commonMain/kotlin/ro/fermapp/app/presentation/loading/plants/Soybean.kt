package ro.fermapp.app.presentation.loading.plants

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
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
import ro.fermapp.app.presentation.loading.circlePath
import ro.fermapp.app.presentation.loading.ellipsePath
import ro.fermapp.app.presentation.loading.f
import ro.fermapp.app.presentation.loading.mix
import ro.fermapp.app.presentation.loading.pop
import ro.fermapp.app.presentation.loading.roots
import ro.fermapp.app.presentation.loading.seed
import ro.fermapp.app.presentation.loading.seg
import ro.fermapp.app.presentation.loading.sprout
import ro.fermapp.app.presentation.loading.stemPath
import ro.fermapp.app.presentation.loading.stemPoint
import ro.fermapp.app.presentation.loading.trifoliatePath
import ro.fermapp.app.presentation.loading.wind

private const val MAX_H = 96.0

private fun height(p: Double) = 16 * seg(p, S2, S3) + 58 * seg(p, S3, S4) + 22 * seg(p, S4, S5 + 0.04)

/** Nodes up the stem, alternating sides: a trifoliate leaf, later a flower and a pod. */
private class Node(val h: Double, val side: Int, val size: Double, val from: Double, val to: Double)

private val NODES = listOf(
    Node(28.0, -1, 15.0, S3 + 0.02, S4 - 0.02),
    Node(42.0, 1, 17.0, S3 + 0.06, S4),
    Node(56.0, -1, 17.0, S3 + 0.1, S4 + 0.04),
    Node(70.0, 1, 15.0, S4 - 0.02, S5 - 0.04),
    Node(84.0, -1, 12.0, S4 + 0.04, S5),
)

private fun at(p: Double, t: Double, motion: Double, frac: Double): Pair<Double, Double> {
    val h = height(p)
    return stemPoint(STEM_X, GROUND, h, 0.0, wind(t, motion, h / MAX_H, 2.4), frac)
}

private fun leaves(p: Double, t: Double, motion: Double): String {
    val h = height(p)
    val d = StringBuilder()
    NODES.forEachIndexed { i, node ->
        if (h < node.h + 1) return@forEachIndexed
        val g = pop(p, node.from, node.to)
        if (g <= 0.01) return@forEachIndexed
        val (x, y) = at(p, t, motion, node.h / h)
        val flutter = sin(t * 1.4 + i) * 0.07 * motion
        // The petiole holds the leaflets out and slightly up.
        val angle = if (node.side < 0) PI + 0.55 + flutter else -0.55 - flutter
        val px = x + cos(angle) * 9 * g
        val py = y + sin(angle) * 9 * g
        d.append("M${f(x)} ${f(y)}L${f(px)} ${f(py)}")
        d.append(trifoliatePath(px, py, angle, node.size * 0.55 * g))
    }
    return d.toString()
}

val soybeanLoader = PlantLoader(
    id = "soybean",
    name = "Soybean",
    stages = listOf("Seed", "Germination", "Cotyledons", "Vegetative Growth", "Flowering", "Mature Plant"),
    messages = listOf("Cotyledons are opening...", "Pods are filling..."),
    accent = Color(0xFFA9C25A),
) { frame: PlantFrame ->
    val p = frame.progress
    val t = frame.clock
    val motion = frame.motion
    val h = height(p)
    roots(frame, RootKind.TAP)
    seed(frame, 4.4, 3.4, Color(0xFFD9C38B))
    sprout(frame)
    path(stemPath(STEM_X, GROUND + 2, h + 2, 0.0, wind(t, motion, h / MAX_H, 2.4)), stroke = Green.mid, width = 1.8 + 1.4 * seg(p, S2, S5), round = true)

    // Two round cotyledons open at the top of the young stem, then stay low on it.
    val cotyledons = pop(p, S2 + 0.04, S3)
    if (cotyledons > 0.01 && h >= 4) {
        val (x, y) = at(p, t, motion, min(1.0, 15 / h))
        val spread = 0.35 + 0.6 * cotyledons
        path(
            ellipsePath(x - 5 * spread, y - 1, 5 * cotyledons, 3.4 * cotyledons, 0.3) + ellipsePath(x + 5 * spread, y - 1, 5 * cotyledons, 3.4 * cotyledons, -0.3),
            fill = Color(0xFF9CC46A),
            stroke = Green.dark,
            width = 0.4,
            alpha = 1 - 0.5 * seg(p, S5, 1.0),
        )
    }
    path(leaves(p, t, motion), fill = mix(Green.light, Color(0xFFC8C25C), seg(p, S5 + 0.04, 1.0)), stroke = Green.dark, width = 0.4)

    // Pods hang in clusters at the nodes and turn tan as they mature.
    val podGrow = pop(p, S5, 1.0)
    if (podGrow > 0.01) {
        val pods = StringBuilder()
        NODES.forEachIndexed { i, node ->
            if (h < node.h + 1) return@forEachIndexed
            val (x, y) = at(p, t, motion, node.h / h)
            for (k in 0 until 2) {
                val a = PI / 2 + (node.side * 0.5 + (if (k == 1) -0.35 else 0.35)) + sin(t + i) * 0.05 * motion
                pods.append(ellipsePath(x - node.side * 1.5 + cos(a) * 5 * podGrow, y + sin(a) * 5 * podGrow, 5.4 * podGrow, 1.6 * podGrow, a))
            }
        }
        path(pods.toString(), fill = mix(Color(0xFF8DB55A), Color(0xFFB79A5A), seg(p, S5 + 0.05, 1.0)), stroke = Color(0xFF6E6A3A), width = 0.35)
    }

    val flowerGrow = pop(p, S4 + 0.02, S5)
    val flowers = StringBuilder()
    for (node in NODES) {
        if (h < node.h + 1) continue
        val (x, y) = at(p, t, motion, node.h / h)
        flowers.append(circlePath(x - node.side * 2.6, y - 1.5, 1.9 * flowerGrow) + circlePath(x - node.side * 1.2, y - 3.6, 1.5 * flowerGrow))
    }
    path(flowers.toString(), fill = Color(0xFF9B6FC4), alpha = 1 - seg(p, S5 + 0.04, S5 + 0.12))
}
