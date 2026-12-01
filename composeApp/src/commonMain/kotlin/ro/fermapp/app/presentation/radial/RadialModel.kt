package ro.fermapp.app.presentation.radial

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import ro.fermapp.app.data.MapParcelInfo
import ro.fermapp.app.data.Parcel
import ro.fermapp.app.data.Prefs
import ro.fermapp.app.data.Role
import ro.fermapp.app.data.RunStatus
import ro.fermapp.app.data.Task
import ro.fermapp.app.data.canOperate
import ro.fermapp.app.data.canPlan
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.domain.profile

enum class BadgeTone(val color: Color) { INFO(FarmColors.water), SUCCESS(FarmColors.leaf), WARNING(FarmColors.amber), DANGER(FarmColors.rust) }

/** A small counter or status mark shown on the corner of an action button. */
data class RadialBadge(val label: String, val tone: BadgeTone)

/** Everything the wheel knows about the parcel it was opened on. */
data class ParcelSnapshot(
    val parcel: Parcel,
    val info: MapParcelInfo?,
    /** Tasks of the parcel that are not done yet. */
    val openTasks: List<Task>,
    val overdueTasks: Int,
    val favorite: Boolean,
    val role: Role?,
)

/** The forms a wheel action can open in its bottom sheet. */
enum class RadialSheet { MACHINE, IRRIGATION, TASKS, FIELD_WORK, CROP_STATUS, TILLAGE, NOTE, PHOTO, PLAN }

/**
 * One slice of the parcel wheel. An action either runs directly
 * ([run]) or opens its own bottom sheet ([sheet]). New actions are added with [RadialRegistry.register].
 */
class RadialAction(
    val id: String,
    /** Full name, shown in the hub while the action is focused. */
    val label: String,
    /** Short name printed under the button. */
    val shortLabel: String,
    val icon: (ParcelSnapshot) -> ImageVector,
    val accent: Color,
    /** Lower numbers come first, clockwise from the top. */
    val order: Int,
    val isAvailable: (ParcelSnapshot) -> Boolean = { true },
    val badge: (ParcelSnapshot) -> RadialBadge? = { null },
    /** One line of live status shown in the hub, for example "Irrigating, 42%". */
    val hint: (ParcelSnapshot) -> String? = { null },
    /** Shown in the title of the sheet. Defaults to [label]. */
    val sheetTitle: String? = null,
    val sheet: RadialSheet? = null,
    val run: ((ParcelSnapshot, RadialContext) -> Unit)? = null,
)

/** What a directly run action can do. */
class RadialContext(val toast: (String) -> Unit)

/** Priority parcels, saved on the phone. */
object FavoriteParcels {
    val store = Prefs("favorite-parcels", ListSerializer(String.serializer()), emptyList())

    fun toggle(parcelId: String): Boolean {
        val on = parcelId !in store.value
        store.update { if (on) it + parcelId else it - parcelId }
        return on
    }
}

private fun plural(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"

private fun openCount(s: ParcelSnapshot) = max(s.openTasks.size, s.info?.openTasks ?: 0)

/** The wheel stays readable and every slice stays large enough for a thumb up to this count. */
const val MAX_RADIAL_ACTIONS = 12

/** The default parcel wheel, clockwise from the top. */
object RadialRegistry {
    private val actions = linkedMapOf<String, RadialAction>()

    /** Adds an action to the parcel wheel, or replaces the one with the same id. */
    fun register(action: RadialAction) {
        actions[action.id] = action
    }

    fun find(id: String) = actions[id]

    /** The actions available for this parcel and role, in wheel order. */
    fun available(snapshot: ParcelSnapshot): List<RadialAction> =
        actions.values.filter { it.isAvailable(snapshot) }.sortedBy { it.order }.take(MAX_RADIAL_ACTIONS)

    init {
        listOf(
            RadialAction(
                id = "machine", label = "Add tractor to work", shortLabel = "Tractor", icon = { Icons.Outlined.Agriculture },
                accent = FarmColors.wheat, order = 10, isAvailable = { canOperate(it.role) },
                badge = { s -> s.info?.work?.size?.takeIf { it > 0 }?.let { RadialBadge(it.toString(), BadgeTone.INFO) } },
                hint = { s -> s.info?.work?.size?.takeIf { it > 0 }?.let { "${plural(it, "machine", "machines")} working here" } ?: "No machine assigned" },
                sheet = RadialSheet.MACHINE,
            ),
            RadialAction(
                id = "irrigation", label = "Irrigation", shortLabel = "Irrigation", icon = { Icons.Outlined.WaterDrop },
                accent = FarmColors.water, order = 20,
                badge = { s ->
                    val runs = s.info?.irrigation.orEmpty()
                    when {
                        runs.any { it.status == RunStatus.PAUSED } -> RadialBadge("!", BadgeTone.WARNING)
                        runs.isNotEmpty() -> RadialBadge("${floor(runs[0].progress.percent).toInt()}%", BadgeTone.INFO)
                        else -> null
                    }
                },
                hint = { s ->
                    val run = s.info?.irrigation?.firstOrNull()
                    when {
                        run == null -> "Not irrigating"
                        run.status == RunStatus.PAUSED -> "Irrigation paused"
                        else -> "Irrigating, ${floor(run.progress.percent).toInt()}%"
                    }
                },
                sheet = RadialSheet.IRRIGATION,
            ),
            RadialAction(
                id = "tasks", label = "Parcel to-do", shortLabel = "To-Do", icon = { Icons.Outlined.TaskAlt },
                accent = FarmColors.leaf, order = 30,
                badge = { s ->
                    when {
                        s.overdueTasks > 0 -> RadialBadge(s.overdueTasks.toString(), BadgeTone.DANGER)
                        openCount(s) > 0 -> RadialBadge(openCount(s).toString(), BadgeTone.SUCCESS)
                        else -> null
                    }
                },
                hint = { s ->
                    val open = openCount(s)
                    if (open == 0) "Nothing open" else plural(open, "open task", "open tasks") + if (s.overdueTasks > 0) ", ${s.overdueTasks} overdue" else ""
                },
                sheet = RadialSheet.TASKS,
            ),
            RadialAction(
                id = "field-work", label = "Add field work", shortLabel = "Field work", icon = { Icons.Outlined.Spa },
                accent = FarmColors.amber, order = 40, isAvailable = { canOperate(it.role) || canPlan(it.role) },
                hint = { s ->
                    s.parcel.tillageSystem?.let { system -> "Recommended: " + system.profile.operations.joinToString(", ") { it.label.lowercase() } }
                        ?: "Discing, sowing, spraying..."
                },
                sheet = RadialSheet.FIELD_WORK,
            ),
            RadialAction(
                id = "crop-status", label = "Crop status", shortLabel = "Crop", icon = { Icons.Outlined.DonutLarge },
                accent = FarmColors.leaf, order = 50,
                badge = { s -> if (s.parcel.satellite?.firstOrNull()?.healthClass == "PROBLEM") RadialBadge("!", BadgeTone.DANGER) else null },
                hint = { s ->
                    val crop = s.info?.crop
                    when {
                        crop == null -> "No crop this season"
                        s.info.growthPct != null -> "${crop.name}, ${s.info.growthPct.toInt()}% grown"
                        else -> crop.name
                    }
                },
                sheet = RadialSheet.CROP_STATUS,
            ),
            RadialAction(
                id = "tillage", label = "Tillage technology", shortLabel = "Tillage", icon = { Icons.Outlined.Layers },
                accent = FarmColors.wheat, order = 55,
                badge = { s -> if (s.parcel.tillageSystem == null) RadialBadge("?", BadgeTone.WARNING) else null },
                hint = { s -> s.parcel.tillageSystem?.profile?.let { "${it.name}, soil ${it.soilHealth}/100" } ?: "Not set yet" },
                sheet = RadialSheet.TILLAGE,
            ),
            RadialAction(
                id = "note", label = "Farmer note", shortLabel = "Note", icon = { Icons.Outlined.EditNote },
                accent = FarmColors.chaff, order = 60, hint = { "Quick field observation" }, sheet = RadialSheet.NOTE,
            ),
            RadialAction(
                id = "photo", label = "Add photo", shortLabel = "Photo", icon = { Icons.Outlined.CameraAlt },
                accent = FarmColors.chaff, order = 70, hint = { "Camera or gallery, kept in history" }, sheet = RadialSheet.PHOTO,
            ),
            RadialAction(
                id = "plan", label = "Schedule work", shortLabel = "Plan", icon = { Icons.Outlined.CalendarMonth },
                accent = FarmColors.water, order = 80, isAvailable = { canPlan(it.role) },
                hint = { "Pick a date and who does it" }, sheetTitle = "Schedule work", sheet = RadialSheet.PLAN,
            ),
            RadialAction(
                id = "favorite", label = "Priority parcel", shortLabel = "Favorite",
                icon = { if (it.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline },
                accent = FarmColors.wheat, order = 90,
                hint = { if (it.favorite) "Remove from priority parcels" else "Mark as a priority parcel" },
                run = { s, ctx ->
                    val on = FavoriteParcels.toggle(s.parcel.id)
                    ctx.toast(if (on) "${s.parcel.name} marked as priority." else "${s.parcel.name} removed from priority.")
                },
            ),
        ).forEach(::register)
    }
}

/** Things that need attention: overdue tasks, a paused irrigation and poor crop health. */
fun alertCount(snapshot: ParcelSnapshot): Int {
    val paused = snapshot.info?.irrigation?.count { it.status == RunStatus.PAUSED } ?: 0
    val health = if (snapshot.parcel.satellite?.firstOrNull()?.healthClass == "PROBLEM") 1 else 0
    return snapshot.overdueTasks + paused + health
}

// ---------------------------------------------------------------- geometry

const val FULL_TURN = PI * 2

/** Angle of the centre of a slot. Slot 0 points straight up; positive angles turn clockwise. */
fun slotAngle(index: Int, count: Int): Double = -PI / 2 + index * FULL_TURN / count

/** Index of the slice in the direction of (dx, dy), or -1 inside the dead zone. */
fun sectorAt(dx: Float, dy: Float, count: Int, deadZone: Float): Int {
    if (count <= 0) return -1
    if (dx * dx + dy * dy < deadZone * deadZone) return -1
    val step = FULL_TURN / count
    val fromTop = (((atan2(dy.toDouble(), dx.toDouble()) + PI / 2) % FULL_TURN) + FULL_TURN) % FULL_TURN
    return floor((fromTop + step / 2) / step).toInt() % count
}

/** The signed number of slots between two indexes, along the shorter way round. */
fun shortestSlotDelta(from: Int, to: Int, count: Int): Int {
    if (count <= 0) return 0
    var delta = (((to - from) % count) + count) % count
    if (delta > count / 2.0) delta -= count
    return delta
}

/** Moves the wheel centre just enough for the whole disc to stay on screen. */
fun clampCenter(x: Float, y: Float, radius: Float, width: Float, height: Float, top: Float, margin: Float = 8f): Pair<Float, Float> {
    fun clampAxis(value: Float, low: Float, high: Float) = if (low > high) (low + high) / 2 else min(high, max(low, value))
    return clampAxis(x, radius + margin, width - radius - margin) to clampAxis(y, top + radius + margin, height - radius - margin)
}

/** Sizes, in dp, that keep every button at least 50 dp (thumb friendly) and the wheel on a phone screen. */
data class RadialLayout(val button: Float, val itemRadius: Float, val discRadius: Float, val hubRadius: Float, val dragDeadZone: Float)

fun radialLayout(screenWidth: Float, count: Int): RadialLayout {
    val button = if (count > 10) 50f else 58f
    val itemRadius = min(122f, max(96f, screenWidth / 2 - button - 12))
    return RadialLayout(button, itemRadius, itemRadius + button / 2 + 20, 50f, 34f)
}
