package ro.fermapp.app.presentation.loading

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import ro.fermapp.app.presentation.loading.plants.alfalfaLoader
import ro.fermapp.app.presentation.loading.plants.cornLoader
import ro.fermapp.app.presentation.loading.plants.potatoLoader
import ro.fermapp.app.presentation.loading.plants.soybeanLoader
import ro.fermapp.app.presentation.loading.plants.sunflowerLoader
import ro.fermapp.app.presentation.loading.plants.wheatLoader
import ro.fermapp.app.platform.SecureStore
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.app.presentation.theme.Space

/** Every plant that can grow on the loading screen. Add a new one here. */
val PLANTS: List<PlantLoader> = listOf(cornLoader, sunflowerLoader, wheatLoader, soybeanLoader, potatoLoader, alfalfaLoader)

private const val LAST_KEY = "fermapp.loader.last"

/** A random plant, never the one shown at the previous launch when another is available. */
fun pickPlant(plants: List<PlantLoader> = PLANTS, previous: String? = runCatching { SecureStore.get(LAST_KEY) }.getOrNull()): PlantLoader {
    val pool = if (plants.size > 1) plants.filter { it.id != previous } else plants
    return pool.randomOrNull() ?: plants.first()
}

/** A full growth cycle when loading is instant: short enough to never feel slow. */
private const val CYCLE_S = 4.4

/** While a loading step is still running, growth creeps on slowly instead of freezing. */
private const val CREEP_RATE = 0.22
private const val HOLD_MS = 450L
private const val FADE_MS = 550
private const val MESSAGE_MS = 1100L
private val EASE_IN_OUT_CUBIC = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val EASE_OUT_CUBIC = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

/** Farm messages shown in turn while the app loads. */
val LOADING_MESSAGES = listOf(
    "Loading farm data...",
    "Synchronizing fields...",
    "Checking machinery...",
    "Updating field operations...",
    "Preparing recommendations...",
)
private const val FINAL_MESSAGE = "Loading dashboard..."

/**
 * The loading screen: a plant grows with the real loading
 * progress, with its name, growth stage, rotating messages, a progress bar and a fade-out.
 * It covers the app, which composes underneath, and calls [onFinish] once it has faded.
 */
@Composable
fun AppLoader(progress: Double, onFinish: () -> Unit) {
    // Chosen once per launch, so the plant never changes mid-animation.
    val plant = remember { pickPlant() }
    LaunchedEffect(plant.id) { runCatching { SecureStore.set(LAST_KEY, plant.id) } }
    LoaderShell(plant, progress, onFinish)
}

@Composable
fun LoaderShell(plant: PlantLoader, realProgress: Double, onFinish: () -> Unit) {
    val real by rememberUpdatedState(realProgress)
    val finish by rememberUpdatedState(onFinish)
    var progress by remember { mutableDoubleStateOf(0.0) }
    var clock by remember { mutableDoubleStateOf(0.0) }
    val fade = remember { Animatable(1f) }
    val motion = 1.0

    // Growth never runs ahead of the real progress; while a step is still running it creeps on.
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = min((now - last) / 1e9, 0.05)
                last = now
                clock += dt
                val target = real
                val p = progress
                if (p < target) {
                    progress = min(target, p + dt / CYCLE_S)
                } else if (target < 1) {
                    val ceiling = min(0.95, target + (1 - target) * 0.45)
                    if (p < ceiling) progress = min(ceiling, p + dt * CREEP_RATE / CYCLE_S)
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { progress >= 1 }.first { it }
        delay(HOLD_MS)
        fade.animateTo(0f, tween(FADE_MS, easing = EASE_IN_OUT_CUBIC))
        finish()
    }

    val percent by remember { derivedStateOf { floor(progress * 100 + 1e-6).toInt() } }

    // Plant messages and farm messages alternate; the last moments always say what comes next.
    val messages = remember(plant) {
        buildList {
            for (i in 0 until max(plant.messages.size, LOADING_MESSAGES.size)) {
                LOADING_MESSAGES.getOrNull(i)?.let(::add)
                plant.messages.getOrNull(i)?.let(::add)
            }
        }
    }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MESSAGE_MS)
            tick += 1
        }
    }
    val message = if (percent >= 90) FINAL_MESSAGE else messages[tick % messages.size]

    var stage = 0
    STAGE_STARTS.forEachIndexed { i, start -> if (percent >= kotlin.math.round(start * 100).toInt()) stage = i }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .background(FarmColors.loam)
            // The app underneath stays untouchable while the loader covers it.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .semantics {
                contentDescription = "Loading FermApp. ${plant.name}, stage ${stage + 1}: ${plant.stages[stage]}"
                progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f)
            },
    ) {
        Canvas(Modifier.fillMaxSize()) { drawBackdrop(progress, clock, motion, plant.accent) }
        BoxWithConstraints(Modifier.fillMaxSize().padding(WindowInsets.safeDrawing.asPaddingValues())) {
            // The scene fits the screen on phones, tablets and desktop windows alike.
            val sceneWidth = min(min(maxWidth - Space.lg * 2, 340.dp), maxHeight * 0.46f * (VB_W / VB_H).toFloat())
            val barWidth = min(maxWidth - Space.xxl * 2, 360.dp)
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(Space.lg)
                    .graphicsLayer {
                        val scale = 1f + 0.05f * (1f - fade.value)
                        scaleX = scale
                        scaleY = scale
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.lg, Alignment.CenterVertically),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("FERMAPP", color = FarmColors.straw, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
                    Text(plant.name, color = plant.accent, fontSize = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
                }

                // The scene takes the room the texts and the bar leave, so short windows still show everything.
                Canvas(
                    Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = sceneWidth)
                        .aspectRatio((VB_W / VB_H).toFloat(), matchHeightConstraintsFirst = true),
                ) {
                    val frame = PlantFrame(progress, clock, motion)
                    withTransform({ scale(size.width / VB_W.toFloat(), size.width / VB_W.toFloat(), androidx.compose.ui.geometry.Offset.Zero) }) {
                        val pen = Pen(this)
                        pen.sceneBack(progress, plant.accent)
                        plant.draw(pen, frame)
                        pen.sceneFront()
                    }
                }

                Column(Modifier.width(barWidth), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    AnimatedContent(
                        targetState = stage,
                        transitionSpec = {
                            (fadeIn(tween(360, easing = EASE_OUT_CUBIC)) + slideInVertically(tween(360, easing = EASE_OUT_CUBIC)) { -it / 2 }) togetherWith
                                (fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 2 })
                        },
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                        label = "stage",
                    ) { shown ->
                        Text(
                            "Stage ${shown + 1}: ${plant.stages[shown]}",
                            color = if (shown == STAGE_STARTS.size - 1) plant.accent else FarmColors.chaff,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    AnimatedContent(
                        targetState = message,
                        transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(200)) },
                        modifier = Modifier.fillMaxWidth().height(20.dp),
                        label = "message",
                    ) { shown ->
                        Text(
                            shown,
                            color = FarmColors.straw,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(Space.sm - Space.xs))
                    ProgressTrack(progress, plant.accent)
                    Text(
                        buildAnnotatedString {
                            append(percent.toString())
                            withStyle(SpanStyle(fontSize = 15.sp, color = FarmColors.straw)) { append("%") }
                        },
                        color = FarmColors.chaff,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = Space.xs),
                    )
                }
            }
        }
    }
}

/** The progress bar: leaf green that warms into the plant's accent at the end, with a soft shine. */
@Composable
private fun ProgressTrack(progress: Double, accent: Color) {
    val color = mix(FarmColors.leaf, accent, (progress - 0.6) / 0.4)
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(FarmColors.ridge),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.toFloat().coerceIn(0f, 1f))
                .clip(RoundedCornerShape(3.dp))
                .background(color),
        ) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.45f).background(Color.White.copy(alpha = 0.22f)))
        }
    }
}
