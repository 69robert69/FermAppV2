package ro.fermapp.app.loading

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import ro.fermapp.app.theme.FarmColors

/** Scene geometry shared by every plant, in viewBox units (features/loading/Stage.tsx). */
const val VB_W = 200.0
const val VB_H = 240.0
const val GROUND = 176.0
const val STEM_X = 100.0
const val SEED_Y = 192.0

/** Stage boundaries, as shares of the progress. */
const val S1 = 1.0 / 6
const val S2 = 2.0 / 6
const val S3 = 3.0 / 6
const val S4 = 4.0 / 6
const val S5 = 5.0 / 6

object Soil {
    val top = Color(0xFF4A3A26)
    val mid = Color(0xFF33281A)
    val bottom = Color(0xFF1C160E)
    val rim = Color(0xFF6E5636)
    val pebble = Color(0xFF5C4A32)
    val dark = Color(0xFF2A2117)
}

object Green {
    val light = Color(0xFFA3CF70)
    val mid = Color(0xFF7DAE4E)
    val dark = Color(0xFF4F7A32)
    val deep = Color(0xFF3C5F26)
    val rib = Color(0xFF3F6327)
}

/** What a plant reads to draw one frame. */
class PlantFrame(
    /** Displayed loading progress, 0 to 1. Growth follows it exactly. */
    val progress: Double,
    /** Seconds since the loader appeared, for wind and ambient motion. */
    val clock: Double,
    /** 1 normally, 0 when motion should be reduced. */
    val motion: Double,
)

/**
 * A plant that grows while the app loads. The shell owns the progress, the stage names, the
 * messages, the bar and the fade; a plant only draws itself inside the shared 200 x 240 scene
 * (soil surface at y = 176). To add a plant, create a file in `plants/` and add it to [PLANTS].
 */
class PlantLoader(
    val id: String,
    val name: String,
    /** Six stages, entered at 0%, 17%, 33%, 50%, 67% and 83%. */
    val stages: List<String>,
    /** Messages about this plant, mixed with the general farm messages. */
    val messages: List<String>,
    /** Highlight colour of the plant name and the end of the progress bar. */
    val accent: Color,
    val draw: Pen.(PlantFrame) -> Unit,
)

/** Where each of the six stages starts, as a share of the progress. */
val STAGE_STARTS = listOf(0.0, S1, S2, S3, S4, S5)

/** Draws SVG path strings in the current scene coordinates, like the animated Paths of Stage.tsx. */
class Pen(val scope: DrawScope) {
    fun path(
        d: String,
        fill: Color? = null,
        stroke: Color? = null,
        width: Double = 1.0,
        alpha: Double = 1.0,
        round: Boolean = false,
        dash: FloatArray? = null,
        dashOffset: Double = 0.0,
    ) {
        if (d.isEmpty() || alpha <= 0.001) return
        val path = PathParser().parsePathString(d).toPath()
        val a = alpha.toFloat().coerceIn(0f, 1f)
        if (fill != null) scope.drawPath(path, fill, alpha = a)
        if (stroke != null) {
            val effect = dash?.let { PathEffect.dashPathEffect(it, dashOffset.toFloat()) }
            scope.drawPath(path, stroke, alpha = a, style = Stroke(width.toFloat(), cap = if (round) StrokeCap.Round else StrokeCap.Butt, pathEffect = effect))
        }
    }
}

// ---------------------------------------------------------------------------
// Full-screen backdrop: minimal, with a soft warm light that grows with progress.

private class Mote(val x: Double, val y: Double, val r: Double, val speed: Double, val sway: Double, val phase: Double)

private val MOTES = List(12) { i ->
    Mote(hash(i + 3), hash(i + 31), 0.9 + hash(i + 57) * 1.4, 5 + hash(i + 77) * 8, 5 + hash(i + 97) * 9, hash(i + 113) * PI * 2)
}

private val MOTE_COLOR = Color(0xFFF0E6C0)

fun DrawScope.drawBackdrop(progress: Double, clock: Double, motion: Double, accent: Color) {
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(listOf(Color(0xFF202418), FarmColors.loam)))
    // The warm light is a radial gradient stretched to the screen, as with objectBoundingBox in SVG.
    val center = Offset(w / 2, h * 0.3f)
    val glow = (0.35 + 0.65 * seg(progress, 0.0, 0.9)).toFloat()
    withTransform({ scale(1f, h / w, center) }) {
        drawCircle(
            Brush.radialGradient(
                0f to accent.copy(alpha = 0.2f * glow),
                0.5f to accent.copy(alpha = 0.05f * glow),
                1f to accent.copy(alpha = 0f),
                center = center,
                radius = w * 0.6f,
            ),
            radius = w * 0.6f,
            center = center,
        )
    }
    // Motes drift up through the light; sizes and speeds are in dp, as in the original.
    val t = clock * motion
    val dp = density.toDouble()
    val heightDp = h / dp
    val widthDp = w / dp
    val span = heightDp + 20
    val alpha = (0.12 + 0.2 * progress).toFloat()
    for (mote in MOTES) {
        val y = heightDp - ((mote.y * span + t * mote.speed) % span)
        val x = mote.x * widthDp + sin(t * 0.55 + mote.phase) * mote.sway
        drawCircle(MOTE_COLOR, radius = (mote.r * dp).toFloat(), center = Offset((x * dp).toFloat(), (y * dp).toFloat()), alpha = alpha)
    }
}

// ---------------------------------------------------------------------------
// The scene: a soft sun disc, the soil cut-away and the surface, with the plant on top.

private val PEBBLES = listOf(
    doubleArrayOf(28.0, 198.0, 3.6, 2.2),
    doubleArrayOf(54.0, 220.0, 2.4, 1.5),
    doubleArrayOf(150.0, 206.0, 3.2, 2.0),
    doubleArrayOf(174.0, 226.0, 2.2, 1.4),
    doubleArrayOf(128.0, 232.0, 2.8, 1.7),
    doubleArrayOf(72.0, 236.0, 2.0, 1.3),
)

private val SURFACE = "M0 ${GROUND + 2} Q${VB_W / 2} ${GROUND - 5} $VB_W ${GROUND + 2}"

/** Draws the scene behind the plant; the caller has scaled the canvas to viewBox units. */
fun Pen.sceneBack(progress: Double, accent: Color) {
    val sun = (0.25 + 0.75 * seg(progress, 0.1, 0.95)).toFloat()
    val sunCenter = Offset(STEM_X.toFloat(), 92f)
    scope.drawCircle(
        Brush.radialGradient(
            0f to accent.copy(alpha = 0.42f * sun),
            0.6f to accent.copy(alpha = 0.1f * sun),
            1f to accent.copy(alpha = 0f),
            center = sunCenter,
            radius = 86f,
        ),
        radius = 86f,
        center = sunCenter,
    )
    // Soil cut-away with a rounded surface and a few pebbles. The gradient spans the soil's box.
    val soil = PathParser().parsePathString("$SURFACE L$VB_W $VB_H L0 $VB_H Z").toPath()
    scope.drawPath(
        soil,
        Brush.verticalGradient(0f to Soil.top, 0.45f to Soil.mid, 1f to Soil.bottom, startY = (GROUND - 1.5).toFloat(), endY = VB_H.toFloat()),
    )
    path(SURFACE, stroke = Soil.rim, width = 1.4)
    PEBBLES.forEachIndexed { index, (x, y, rx, ry) ->
        path(ellipsePath(x, y, rx, ry), fill = if (index % 2 == 1) Soil.dark else Soil.pebble)
    }
    // Contact shadow under the plant.
    path(ellipsePath(STEM_X, GROUND - 0.5, 22.0, 2.6), fill = Color.Black, alpha = 0.22)
}

/** Edges melt into the background, so the scene has no hard frame. */
fun Pen.sceneFront() {
    val loam = FarmColors.loam
    scope.drawRect(
        Brush.horizontalGradient(
            0f to loam,
            0.16f to loam.copy(alpha = 0f),
            0.84f to loam.copy(alpha = 0f),
            1f to loam,
            startX = 0f,
            endX = VB_W.toFloat(),
        ),
        size = androidx.compose.ui.geometry.Size(VB_W.toFloat(), VB_H.toFloat()),
    )
}

// ---------------------------------------------------------------------------
// Shared growth pieces.

/** The seed drops into the soil, swells, and fades once the plant no longer needs it. */
fun Pen.seed(frame: PlantFrame, rx: Double, ry: Double, color: Color, stripe: Color? = null, fadeAt: Double = S3) {
    val p = frame.progress
    val drop = seg(p, 0.0, S1 * 0.55)
    val swell = 1 + 0.18 * seg(p, S1 * 0.5, S1)
    val y = SEED_Y - 26 * (1 - drop)
    val fade = 1 - seg(p, fadeAt, fadeAt + 0.08)
    val grow = pop(p, 0.0, S1 * 0.4)
    path(ellipsePath(STEM_X, y, rx * swell * grow, ry * swell * grow, -0.3), fill = color, alpha = fade)
    if (stripe != null) {
        val lines = "M${f(STEM_X - rx * 0.55)} ${f(y - ry * 0.2)}L${f(STEM_X + rx * 0.55)} ${f(y - ry * 0.55)}" +
            "M${f(STEM_X - rx * 0.5)} ${f(y + ry * 0.35)}L${f(STEM_X + rx * 0.5)} ${f(y)}"
        path(lines, stroke = stripe, width = 0.8, round = true, alpha = fade * seg(p, 0.02, 0.08))
    }
    // A small puff of soil where the seed lands.
    val k = seg(p, S1 * 0.5, S1 * 0.85)
    val puff = StringBuilder()
    for (i in 0 until 5) {
        val a = PI + i / 4.0 * PI
        puff.append(circlePath(STEM_X + cos(a) * (4 + 9 * k), GROUND - 1 + sin(a) * (3 + 5 * k), 1.1 * (1 - k)))
    }
    path(puff.toString(), fill = Soil.rim, alpha = 1 - k)
}

private class RootLine(val d: String, val from: Double, val to: Double, val width: Double)

enum class RootKind { TAP, FIBROUS }

private val ROOT_SETS = mapOf(
    RootKind.TAP to listOf(
        RootLine("M100 194 C99 204 102 212 99 224", S1, S2, 1.5),
        RootLine("M100 198 C95 202 91 207 87 213", S1 + 0.05, S2 + 0.05, 1.0),
        RootLine("M100 199 C105 203 109 208 113 213", S1 + 0.07, S2 + 0.07, 1.0),
        RootLine("M99 210 C94 214 92 218 88 225", S3, S4, 0.8),
        RootLine("M100 212 C106 216 109 220 113 227", S3 + 0.03, S4 + 0.03, 0.8),
        RootLine("M99 223 C97 228 99 232 97 238", S3 + 0.05, S4 + 0.05, 1.1),
    ),
    RootKind.FIBROUS to listOf(
        RootLine("M100 194 C96 204 92 212 86 222", S1, S2, 1.0),
        RootLine("M100 194 C101 205 99 214 101 226", S1 + 0.03, S2 + 0.03, 1.1),
        RootLine("M100 194 C104 204 109 212 114 221", S1 + 0.05, S2 + 0.05, 1.0),
        RootLine("M100 195 C93 200 86 206 79 210", S3, S4, 0.8),
        RootLine("M100 195 C107 200 114 206 121 211", S3 + 0.02, S4 + 0.02, 0.8),
        RootLine("M100 196 C97 210 94 222 92 234", S3 + 0.04, S4 + 0.04, 0.8),
        RootLine("M100 196 C103 210 106 222 108 234", S3 + 0.06, S4 + 0.06, 0.8),
    ),
)
private const val ROOT_LENGTH = 46f
private val ROOT_COLOR = Color(0xFFCDB98E)

/** Roots grow down from the seed as the plant develops. */
fun Pen.roots(frame: PlantFrame, kind: RootKind = RootKind.TAP) {
    for (root in ROOT_SETS.getValue(kind)) {
        val offset = ROOT_LENGTH * (1 - seg(frame.progress, root.from, root.to))
        if (offset >= ROOT_LENGTH) continue
        path(root.d, stroke = ROOT_COLOR, width = root.width, round = true, alpha = 0.85, dash = floatArrayOf(ROOT_LENGTH, ROOT_LENGTH), dashOffset = offset)
    }
}

/** The germinating shoot: a pale hook pushing up from the seed to the surface. */
fun Pen.sprout(frame: PlantFrame, color: Color = Color(0xFFD7E3A0)) {
    val p = frame.progress
    val g = seg(p, S1 + 0.02, S2)
    if (g <= 0.01) return
    val top = SEED_Y - 4 - (SEED_Y - GROUND + 2) * g
    val hook = 3.5 * (1 - seg(p, S2 - 0.04, S2 + 0.02))
    val sway = wind(frame.clock, frame.motion, g, 0.6)
    val d = "M$STEM_X ${SEED_Y - 3}Q${f(STEM_X + 2)} ${f((SEED_Y + top) / 2)} ${f(STEM_X + sway)} ${f(top)}" +
        "q${f(-hook)} ${f(-hook * 0.4)} ${f(-hook)} ${f(hook * 0.8)}"
    path(d, stroke = color, width = 2.0, round = true, alpha = 1 - seg(p, S2 + 0.02, S2 + 0.08))
}
