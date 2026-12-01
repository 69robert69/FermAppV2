package ro.fermapp.app.presentation.radial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ro.fermapp.app.data.Parcel
import ro.fermapp.app.platform.MapPressHandler
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.app.presentation.components.ha
import ro.fermapp.domain.Position

/** Where the wheel opened, in dp from the top left of the map. */
data class RadialMenuState(val parcelId: String, val originX: Float, val originY: Float, val token: Int)

/** The sheet a wheel action opened, with free-form values such as a preset task type. */
data class RadialSheetRequest(val action: RadialAction, val parcelId: String, val params: Map<String, String> = emptyMap(), val token: Int)

/**
 * The parcel wheel's state and its long-press handling on the map. A long press on a parcel opens the wheel where the finger is; dragging focuses a
 * slice and releasing over it runs it, or the slices can be tapped.
 */
@Stable
class RadialController(private val parcelAt: (Position) -> Parcel?) : MapPressHandler {
    var menu by mutableStateOf<RadialMenuState?>(null)
        private set
    var closing by mutableStateOf(false)
        private set
    /** The focused slice, or -1. */
    var hovered by mutableIntStateOf(-1)
    var sheet by mutableStateOf<RadialSheetRequest?>(null)
        private set

    /** The current actions and layout, kept up to date by the overlay. */
    internal var actions: List<RadialAction> = emptyList()
    internal var snapshot: ParcelSnapshot? = null
    internal var layout: RadialLayout = radialLayout(360f, 10)
    internal var haptic: (HapticFeedbackType) -> Unit = {}
    internal var toast: (String) -> Unit = {}
    private var tokens = 0
    private var lastOpenAt = 0L

    val isOpen: Boolean get() = menu != null

    override fun onLongPress(position: Position, x: Float, y: Float) {
        val now = Clock.System.now().toEpochMilliseconds()
        if (menu != null || now - lastOpenAt < DUPLICATE_OPEN_MS) return
        val parcel = parcelAt(position) ?: return
        lastOpenAt = now
        tokens += 1
        hovered = -1
        closing = false
        menu = RadialMenuState(parcel.id, x, y, tokens)
        haptic(HapticFeedbackType.LongPress)
    }

    override fun onDrag(x: Float, y: Float) {
        val current = menu ?: return
        val next = sectorAt(x - current.originX, y - current.originY, actions.size, layout.dragDeadZone)
        if (next != hovered) {
            hovered = next
            if (next >= 0) haptic(HapticFeedbackType.TextHandleMove)
        }
    }

    /** Releasing over a slice runs it, like a game wheel; releasing in the middle keeps the wheel open. */
    override fun onRelease() {
        val index = hovered
        hovered = -1
        if (index >= 0 && menu != null) select(index)
    }

    fun select(index: Int) {
        val action = actions.getOrNull(index) ?: return
        val current = snapshot ?: return
        haptic(HapticFeedbackType.LongPress)
        close()
        if (action.sheet != null) openSheet(action, current.parcel.id) else action.run?.invoke(current, RadialContext(toast))
    }

    fun openSheet(action: RadialAction, parcelId: String, params: Map<String, String> = emptyMap()) {
        tokens += 1
        sheet = RadialSheetRequest(action, parcelId, params, tokens)
    }

    /** Opens another action's sheet from inside a sheet, for example "Schedule" from irrigation. */
    fun openSheet(actionId: String, parcelId: String, params: Map<String, String> = emptyMap()) {
        RadialRegistry.find(actionId)?.let { openSheet(it, parcelId, params) }
    }

    fun closeSheet() {
        sheet = null
    }

    /** Starts the exit animation; the overlay calls [finishClose] when it has played. */
    fun close() {
        if (menu != null) closing = true
    }

    internal fun finishClose() {
        menu = null
        closing = false
        hovered = -1
    }

    private companion object {
        /** A second trigger of the same press must not reopen the wheel. */
        const val DUPLICATE_OPEN_MS = 900L
    }
}

private val SPRING = spring<Float>(dampingRatio = 0.65f, stiffness = 307f)
private val EASE_OUT_CUBIC = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
private const val STAGGER_MS = 22L
private const val EXIT_MS = 150

/** The wheel over the map: glass disc, staggered buttons and a focus wedge that follows the finger. */
@Composable
fun ParcelRadialMenu(controller: RadialController, snapshot: ParcelSnapshot?, topInset: Float = 0f) {
    val haptics = LocalHapticFeedback.current
    controller.haptic = { haptics.performHapticFeedback(it) }
    val actions = remember(snapshot) { snapshot?.let(RadialRegistry::available).orEmpty() }
    controller.actions = actions
    controller.snapshot = snapshot
    val menu = controller.menu
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val height = maxHeight.value
        val layout = radialLayout(width, actions.size)
        controller.layout = layout
        if (menu != null && snapshot != null && actions.isNotEmpty()) {
            val (cx, cy) = clampCenter(menu.originX, menu.originY, layout.discRadius, width, height, topInset)
            androidx.compose.runtime.key(menu.token) {
                Wheel(controller, snapshot, actions, layout, cx, cy, menu.originX, menu.originY)
            }
        }
    }
}

@Composable
private fun Wheel(
    controller: RadialController,
    snapshot: ParcelSnapshot,
    actions: List<RadialAction>,
    layout: RadialLayout,
    cx: Float,
    cy: Float,
    originX: Float,
    originY: Float,
) {
    val progress = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    val wedgeTurn = remember { Animatable(0f) }
    val wedgeOpacity = remember { Animatable(0f) }
    var previous by remember { mutableIntStateOf(-1) }
    val count = actions.size
    val radius = layout.discRadius
    val hovered = controller.hovered

    LaunchedEffect(Unit) {
        launch { progress.animateTo(1f, SPRING) }
        launch { pulse.animateTo(1f, tween(650, easing = EASE_OUT_CUBIC)) }
    }
    LaunchedEffect(controller.closing) {
        if (!controller.closing) return@LaunchedEffect
        progress.animateTo(0f, tween(EXIT_MS))
        controller.finishClose()
    }
    // The wedge turns the short way round to the focused slice.
    LaunchedEffect(hovered) {
        val last = previous
        previous = hovered
        if (hovered >= 0) {
            if (last >= 0) {
                val target = wedgeTurn.targetValue + shortestSlotDelta(last, hovered, count)
                launch { wedgeTurn.animateTo(target, SPRING) }
            } else {
                wedgeTurn.snapTo(hovered.toFloat())
            }
            wedgeOpacity.animateTo(1f, tween(90))
        } else {
            wedgeOpacity.animateTo(0f, tween(120))
        }
    }

    val focused = actions.getOrNull(hovered)
    val noRipple = remember { MutableInteractionSource() }

    // A spotlight darkens the map around the wheel and keeps the parcel readable; a tap closes the wheel.
    Canvas(
        Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }
            .clickable(interactionSource = noRipple, indication = null) { controller.close() }
            .semantics { contentDescription = "Close parcel actions" },
    ) {
        val far = max(size.width, size.height) * 0.75f
        val center = Offset(cx.dp.toPx(), cy.dp.toPx())
        val near = min(0.9f, radius.dp.toPx() * 1.15f / max(size.width, size.height))
        drawRect(
            Brush.radialGradient(
                0f to Color(0x0D0B0D08),
                near to Color(0x590B0D08),
                1f to Color(0xB80B0D08),
                center = center,
                radius = far,
            ),
        )
    }

    // A ring pulses out of the point that was pressed.
    Box(
        Modifier.offset { IntOffset((originX - 60).dp.roundToPx(), (originY - 60).dp.roundToPx()) }.size(120.dp)
            .graphicsLayer {
                alpha = 0.55f * (1 - pulse.value)
                val scale = 0.5f + pulse.value * 1.1f
                scaleX = scale
                scaleY = scale
            }
            .border(2.dp, FarmColors.wheat, CircleShape),
    )

    Box(
        Modifier.offset { IntOffset((cx - radius).dp.roundToPx(), (cy - radius).dp.roundToPx()) }.size((radius * 2).dp)
            .graphicsLayer {
                // The disc grows out of the point that was pressed, then settles on its clamped centre.
                alpha = min(1f, progress.value * 1.4f)
                translationX = (originX - cx).dp.toPx() * (1 - progress.value)
                translationY = (originY - cy).dp.toPx() * (1 - progress.value)
                val scale = 0.35f + 0.65f * progress.value
                scaleX = scale
                scaleY = scale
            },
    ) {
        GlassDisc(radius, layout.hubRadius)
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = wedgeOpacity.value }) {
            val accent = focused?.accent ?: FarmColors.wheat
            rotate(wedgeTurn.value * 360f / max(count, 1)) {
                val path = wedgePath(size.width / 2, (layout.hubRadius + 6).dp.toPx(), (radius - 4).dp.toPx(), count)
                drawPath(path, accent.copy(alpha = 0.2f))
                drawPath(path, accent.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx()))
            }
        }
        actions.forEachIndexed { index, action ->
            RadialItem(action, snapshot, index, count, radius, layout, hovered == index) { controller.select(index) }
        }
        Hub(layout.hubRadius, radius, snapshot, focused) { controller.close() }
    }
}

/** The slice centred on the top, between two radii, around (c, c). */
private fun wedgePath(c: Float, inner: Float, outer: Float, count: Int, gap: Float = 0.035f): Path {
    val step = (FULL_TURN / max(count, 1)).toFloat()
    val top = (-PI / 2).toFloat()
    val start = top - step / 2 + gap
    val end = top + step / 2 - gap
    val sweep = degrees(end - start)
    return Path().apply {
        moveTo(c + outer * cos(start), c + outer * sin(start))
        arcTo(Rect(c - outer, c - outer, c + outer, c + outer), degrees(start), sweep, false)
        lineTo(c + inner * cos(end), c + inner * sin(end))
        arcTo(Rect(c - inner, c - inner, c + inner, c + inner), degrees(end), -sweep, false)
        close()
    }
}

private fun degrees(radians: Float): Float = (radians * 180.0 / PI).toFloat()

@Composable
private fun GlassDisc(radius: Float, hubRadius: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.width / 2
        val center = Offset(r, r)
        val px = 1.dp.toPx()
        drawCircle(
            Brush.verticalGradient(0f to Color(0xCC3A4030), 0.55f to Color(0xD61E2218), 1f to Color(0xE612150D)),
            radius = r - px,
            center = center,
        )
        drawCircle(FarmColors.chaff.copy(alpha = 0.16f), radius = r - px, center = center, style = Stroke(px))
        drawCircle(Brush.verticalGradient(0f to Color(0x29FFFFFF), 0.45f to Color(0x00FFFFFF)), radius = r - 3 * px, center = center)
        drawCircle(FarmColors.chaff.copy(alpha = 0.05f), radius = r - 10 * px, center = center, style = Stroke(px))
        drawCircle(
            FarmColors.wheat.copy(alpha = 0.22f),
            radius = (hubRadius + 4).dp.toPx(),
            center = center,
            style = Stroke(px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * px, 5 * px))),
        )
        drawCircle(
            Brush.radialGradient(0f to Color(0xFA2F3526), 1f to Color(0xFA14170F), center = Offset(r, r - hubRadius.dp.toPx() * 0.2f), radius = hubRadius.dp.toPx() * 1.2f),
            radius = hubRadius.dp.toPx(),
            center = center,
        )
        drawCircle(FarmColors.chaff.copy(alpha = 0.18f), radius = hubRadius.dp.toPx(), center = center, style = Stroke(px))
    }
}

@Composable
private fun RadialItem(
    action: RadialAction,
    snapshot: ParcelSnapshot,
    index: Int,
    count: Int,
    center: Float,
    layout: RadialLayout,
    focused: Boolean,
    onPress: () -> Unit,
) {
    val appear = remember { Animatable(0f) }
    val focus = remember { Animatable(0f) }
    val angle = slotAngle(index, count)
    val dx = (cos(angle) * layout.itemRadius).toFloat()
    val dy = (sin(angle) * layout.itemRadius).toFloat()
    val badge = action.badge(snapshot)
    val button = layout.button
    LaunchedEffect(Unit) {
        delay(30 + index * STAGGER_MS)
        appear.animateTo(1f, SPRING)
    }
    LaunchedEffect(focused) {
        if (focused) {
            focus.animateTo(1.12f, tween(90))
            focus.animateTo(1f, SPRING)
        } else {
            focus.animateTo(0f, tween(140))
        }
    }
    Box(
        Modifier.offset { IntOffset((center - button / 2).dp.roundToPx(), (center - button / 2).dp.roundToPx()) }
            .graphicsLayer {
                alpha = appear.value
                translationX = dx.dp.toPx() * appear.value
                translationY = dy.dp.toPx() * appear.value
                val scale = (0.3f + 0.7f * appear.value) * (1 + 0.16f * focus.value)
                scaleX = scale
                scaleY = scale
            },
    ) {
        Box(
            Modifier.offset((-7).dp, (-7).dp).size((button + 14).dp)
                .graphicsLayer { alpha = min(1f, focus.value) }
                .border(2.dp, action.accent, CircleShape).background(Color.White.copy(alpha = 0.04f), CircleShape),
        )
        Box(
            Modifier.size(button.dp).clip(CircleShape).background(Color(0xC710130C)).border(1.dp, action.accent.copy(alpha = 0.4f), CircleShape)
                .clickable(onClick = onPress)
                .semantics { contentDescription = action.label + (badge?.let { ", ${it.label}" } ?: "") },
            contentAlignment = Alignment.Center,
        ) {
            Icon(action.icon(snapshot), null, tint = action.accent, modifier = Modifier.size((button * 0.44f).dp))
        }
        badge?.let {
            Box(
                Modifier.align(Alignment.TopEnd).offset(6.dp, (-4).dp).size(width = max(20f, 10f + it.label.length * 7f).dp, height = 20.dp)
                    .clip(RoundedCornerShape(10.dp)).background(it.tone.color).border(2.dp, FarmColors.loam, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(it.label, color = FarmColors.loam, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 12.sp) }
        }
        Text(
            action.shortLabel,
            color = FarmColors.chaff,
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(84.dp).offset(x = ((button - 84) / 2).dp, y = (button + 3).dp),
        )
    }
}

@Composable
private fun Hub(radius: Float, center: Float, snapshot: ParcelSnapshot, focused: RadialAction?, onClose: () -> Unit) {
    val alerts = alertCount(snapshot)
    val parcel = snapshot.parcel
    Box(
        Modifier.offset { IntOffset((center - radius).dp.roundToPx(), (center - radius).dp.roundToPx()) }.size((radius * 2).dp)
            .clip(CircleShape).clickable(onClick = onClose).semantics { contentDescription = "Close actions for parcel ${parcel.name}" }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (focused != null) {
                Text(focused.label, color = focused.accent, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
                focused.hint(snapshot)?.let { Text(it, color = FarmColors.straw, fontSize = 10.5.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            } else {
                Text(parcel.name, color = FarmColors.chaff, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ha(parcel.areaHa), color = FarmColors.straw, fontSize = 10.5.sp, lineHeight = 13.sp, maxLines = 1)
                snapshot.info?.crop?.let { Text(it.name, color = FarmColors.straw, fontSize = 10.5.sp, lineHeight = 13.sp, maxLines = 1) }
                if (snapshot.favorite) Icon(Icons.Outlined.Star, null, tint = FarmColors.wheat, modifier = Modifier.size(12.dp))
            }
        }
    }
    if (alerts > 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(
                Modifier.offset(y = (-radius - 0).dp).clip(RoundedCornerShape(9.dp)).background(FarmColors.rust)
                    .border(2.dp, FarmColors.loam, RoundedCornerShape(9.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(Icons.Outlined.Warning, null, tint = FarmColors.loam, modifier = Modifier.size(10.dp))
                Text(alerts.toString(), color = FarmColors.loam, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 12.sp)
            }
        }
    }
}

