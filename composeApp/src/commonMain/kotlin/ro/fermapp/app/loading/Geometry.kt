package ro.fermapp.app.loading

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Geometry for the growing plants (features/loading/worklets.ts). The functions build SVG path
 * strings in the 200 x 240 scene; [Pen] draws them each frame, so growth and wind follow the
 * progress and the clock exactly.
 */

fun clamp01(value: Double) = if (value < 0) 0.0 else if (value > 1) 1.0 else value

/** Ease-in-out cubic over a progress window. */
fun seg(p: Double, from: Double, to: Double): Double {
    val x = clamp01((p - from) / (to - from))
    return if (x < 0.5) 4 * x * x * x else 1 - (-2 * x + 2).pow(3) / 2
}

/** Springy ease-out with a small overshoot, for leaves unfolding and petals opening. */
fun pop(p: Double, from: Double, to: Double): Double {
    val x = clamp01((p - from) / (to - from))
    val c = 1.4
    return if (x == 0.0) 0.0 else 1 + (c + 1) * (x - 1).pow(3) + c * (x - 1).pow(2)
}

/** Rounds a coordinate so generated path strings stay short (Math.round rounds halves up). */
fun f(value: Double): Double = floor(value * 100 + 0.5) / 100

/**
 * Sideways wind offset at a point of the plant. `frac` is how high the point sits (0 at the
 * soil, 1 at the top): the base never moves, the top sways most.
 */
fun wind(t: Double, motion: Double, frac: Double, amp: Double, phase: Double = 0.0): Double {
    val k = frac * frac * motion
    return (sin(t * 1.15 + phase) * amp + sin(t * 2.6 + phase * 1.7) * amp * 0.22) * k
}

/** A stem as a stroke path, gently curved and bent by the wind at its top. */
fun stemPath(x: Double, base: Double, height: Double, lean: Double, sway: Double): String {
    if (height <= 0.2) return ""
    val top = base - height
    return "M${f(x)} ${f(base)}Q${f(x + lean * 0.4 + sway * 0.35)} ${f(base - height * 0.55)} ${f(x + lean + sway)} ${f(top)}"
}

/** The point at `frac` of the stem drawn by [stemPath], to hang leaves and flowers on. */
fun stemPoint(x: Double, base: Double, height: Double, lean: Double, sway: Double, frac: Double): Pair<Double, Double> {
    val t = frac
    val cx = x + lean * 0.4 + sway * 0.35
    val cy = base - height * 0.55
    val ex = x + lean + sway
    val ey = base - height
    val u = 1 - t
    return (u * u * x + 2 * u * t * cx + t * t * ex) to (u * u * base + 2 * u * t * cy + t * t * ey)
}

/**
 * A leaf from its base along `angle` (radians, 0 = right, -PI/2 = up). `droop` pulls the tip
 * down, for long arching blades of corn and wheat.
 */
fun leafPath(x: Double, y: Double, angle: Double, length: Double, width: Double, droop: Double = 0.0, belly: Double = 0.42): String {
    if (length <= 0.3) return ""
    val ca = cos(angle)
    val sa = sin(angle)
    val tx = x + ca * length
    val ty = y + sa * length + droop
    val mx = x + ca * length * belly
    val my = y + sa * length * belly + droop * 0.25
    val nx = -sa * width
    val ny = ca * width
    return "M${f(x)} ${f(y)}Q${f(mx + nx)} ${f(my + ny)} ${f(tx)} ${f(ty)}Q${f(mx - nx)} ${f(my - ny)} ${f(x)} ${f(y)}Z"
}

/** The midrib of [leafPath], drawn as a thin stroke. */
fun ribPath(x: Double, y: Double, angle: Double, length: Double, droop: Double = 0.0, belly: Double = 0.42): String {
    if (length <= 0.3) return ""
    val tx = x + cos(angle) * length
    val ty = y + sin(angle) * length + droop
    val mx = x + cos(angle) * length * belly
    val my = y + sin(angle) * length * belly + droop * 0.25
    return "M${f(x)} ${f(y)}Q${f(mx)} ${f(my)} ${f(tx * 0.92 + x * 0.08)} ${f(ty * 0.92 + y * 0.08)}"
}

fun circlePath(x: Double, y: Double, r: Double): String {
    if (r <= 0.05) return ""
    return "M${f(x - r)} ${f(y)}a${f(r)} ${f(r)} 0 1 0 ${f(2 * r)} 0a${f(r)} ${f(r)} 0 1 0 ${f(-2 * r)} 0"
}

/** A rotated ellipse as a closed path. */
fun ellipsePath(cx: Double, cy: Double, rx: Double, ry: Double, angle: Double = 0.0): String {
    if (rx <= 0.05 || ry <= 0.05) return ""
    val steps = 14
    val ca = cos(angle)
    val sa = sin(angle)
    val d = StringBuilder()
    for (k in 0..steps) {
        val a = k.toDouble() / steps * PI * 2
        val px = cos(a) * rx
        val py = sin(a) * ry
        d.append(if (k == 0) 'M' else 'L').append(f(cx + px * ca - py * sa)).append(' ').append(f(cy + px * sa + py * ca))
    }
    return d.append('Z').toString()
}

/** Three leaflets on a short stalk: soybean, potato and alfalfa leaves. */
fun trifoliatePath(x: Double, y: Double, angle: Double, size: Double): String {
    if (size <= 0.3) return ""
    val stalk = size * 0.55
    val bx = x + cos(angle) * stalk
    val by = y + sin(angle) * stalk
    return leafPath(bx, by, angle, size, size * 0.38) +
        leafPath(bx, by, angle - 0.85, size * 0.82, size * 0.32) +
        leafPath(bx, by, angle + 0.85, size * 0.82, size * 0.32)
}

/** Linear blend of two colours in RGB, as Reanimated's interpolateColor does by default. */
fun mix(from: Color, to: Color, t: Double): Color {
    val k = clamp01(t).toFloat()
    return Color(
        red = from.red + (to.red - from.red) * k,
        green = from.green + (to.green - from.green) * k,
        blue = from.blue + (to.blue - from.blue) * k,
        alpha = from.alpha + (to.alpha - from.alpha) * k,
    )
}

/** Deterministic pseudo-random value in [0, 1), used when building static scene data. */
fun hash(n: Int): Double {
    val x = sin(n * 12.9898) * 43758.5453
    return x - floor(x)
}
