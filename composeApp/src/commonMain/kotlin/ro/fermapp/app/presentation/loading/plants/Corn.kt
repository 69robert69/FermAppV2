package ro.fermapp.app.presentation.loading.plants

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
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
import ro.fermapp.app.presentation.loading.pop
import ro.fermapp.app.presentation.loading.ribPath
import ro.fermapp.app.presentation.loading.roots
import ro.fermapp.app.presentation.loading.seed
import ro.fermapp.app.presentation.loading.seg
import ro.fermapp.app.presentation.loading.sprout
import ro.fermapp.app.presentation.loading.stemPath
import ro.fermapp.app.presentation.loading.stemPoint
import ro.fermapp.app.presentation.loading.wind

private const val MAX_H = 132.0

/** Stem height: a short shoot at emergence, then fast growth through the vegetative stage. */
private fun height(p: Double) = 16 * seg(p, S2, S3) + 52 * seg(p, S3, S4) + 54 * seg(p, S4, S5) + 10 * seg(p, S5, 1.0)

/** A leaf at a fixed height on the stem: side, length, angle and when it unfolds. */
private class CornLeaf(val h: Double, val side: Int, val len: Double, val angle: Double, val from: Double, val to: Double, val droop: Double)

private val LEAVES = listOf(
    CornLeaf(10.0, -1, 16.0, 0.75, S2 + 0.03, S3 + 0.02, 3.0),
    CornLeaf(13.0, 1, 17.0, 0.7, S2 + 0.06, S3 + 0.04, 3.0),
    CornLeaf(24.0, -1, 34.0, 0.42, S3, S4 - 0.04, 12.0),
    CornLeaf(36.0, 1, 38.0, 0.38, S3 + 0.05, S4, 13.0),
    CornLeaf(52.0, -1, 46.0, 0.34, S4 - 0.06, S4 + 0.08, 17.0),
    CornLeaf(68.0, 1, 48.0, 0.32, S4, S5 - 0.02, 18.0),
    CornLeaf(86.0, -1, 44.0, 0.36, S4 + 0.06, S5 + 0.02, 16.0),
    CornLeaf(102.0, 1, 38.0, 0.42, S5 - 0.06, S5 + 0.06, 13.0),
    CornLeaf(116.0, -1, 28.0, 0.5, S5 - 0.02, S5 + 0.1, 9.0),
)

private fun build(p: Double, t: Double, motion: Double, ribs: Boolean): String {
    val h = height(p)
    val sway = wind(t, motion, h / MAX_H, 3.2)
    val d = StringBuilder()
    LEAVES.forEachIndexed { i, leaf ->
        if (h < leaf.h + 2) return@forEachIndexed
        val grow = pop(p, leaf.from, leaf.to)
        if (grow <= 0.01) return@forEachIndexed
        val (x, y) = stemPoint(STEM_X, GROUND, h, 0.0, sway, leaf.h / h)
        val flutter = sin(t * 1.7 + i) * 0.05 * motion
        val angle = if (leaf.side < 0) PI + leaf.angle + flutter else -leaf.angle - flutter
        val len = leaf.len * grow
        d.append(if (ribs) ribPath(x, y, angle, len, leaf.droop * grow) else leafPath(x, y, angle, len, len * 0.11, leaf.droop * grow, 0.38))
    }
    return d.toString()
}

val cornLoader = PlantLoader(
    id = "corn",
    name = "Corn",
    stages = listOf("Seed", "Germination", "Emergence", "First Leaves", "Vegetative Growth", "Mature Plant"),
    messages = listOf("Preparing farm data...", "Corn is emerging...", "Growing..."),
    accent = Color(0xFFE2B23D),
) { frame: PlantFrame ->
    val p = frame.progress
    val t = frame.clock
    val motion = frame.motion
    val h = height(p)
    roots(frame, RootKind.FIBROUS)
    seed(frame, 4.6, 3.6, Color(0xFFE8B83A))
    sprout(frame)
    path(stemPath(STEM_X, GROUND + 2, h + 2, 0.0, wind(t, motion, h / MAX_H, 3.2)), stroke = Green.mid, width = 2.4 + 3.2 * seg(p, S2, S5), round = true)
    path(build(p, t, motion, false), fill = Green.light, stroke = Green.dark, width = 0.4)
    path(build(p, t, motion, true), stroke = Green.rib, width = 0.5, alpha = 0.55)

    // The ear: a husked cob leaning out of the stem, with silk at its tip.
    val earGrow = pop(p, S5 - 0.03, S5 + 0.12)
    if (h >= 60 && earGrow > 0.01) {
        val (x, y) = stemPoint(STEM_X, GROUND, h, 0.0, wind(t, motion, 60 / MAX_H, 3.2), 60 / h)
        path(ellipsePath(x + 5.5 * earGrow, y - 7 * earGrow, 3.4 * earGrow, 9.5 * earGrow, 0.42), fill = Color(0xFF9DBF5E), stroke = Green.dark, width = 0.5)
    }
    val silkGrow = seg(p, S5 + 0.04, 1.0)
    if (h >= 60 && silkGrow > 0.01) {
        val (x, y) = stemPoint(STEM_X, GROUND, h, 0.0, wind(t, motion, 60 / MAX_H, 3.2), 60 / h)
        val tipX = x + 9
        val tipY = y - 15.5
        val d = StringBuilder()
        for (k in 0 until 4) d.append("M${f(tipX)} ${f(tipY)}q${f(2.0 + k)} ${f(-3 - k * 0.5)} ${f((3 + k * 1.4) * silkGrow)} ${f((-1.0 + k) * silkGrow)}")
        path(d.toString(), stroke = Color(0xFFC28B4B), width = 0.7, round = true, alpha = silkGrow)
    }

    // Tassel: golden branches at the top in the mature stage.
    val tasselGrow = seg(p, S5 - 0.02, 1.0)
    val (tx, ty) = stemPoint(STEM_X, GROUND, h, 0.0, wind(t, motion, 1.0, 3.2), 1.0)
    val tassel = StringBuilder()
    for (k in -2..2) {
        val len = (11 - abs(k) * 1.5) * tasselGrow
        val a = -PI / 2 + k * 0.32 + sin(t * 2 + k) * 0.06 * motion
        tassel.append(
            "M${f(tx)} ${f(ty)}Q${f(tx + cos(a) * len * 0.6)} ${f(ty + sin(a) * len * 0.6 - 1)} " +
                "${f(tx + cos(a) * len)} ${f(ty + sin(a) * len + 2 * abs(k) * tasselGrow)}",
        )
    }
    path(tassel.toString(), stroke = Color(0xFFD9B14A), width = 1.1, round = true, alpha = tasselGrow)
}
