package ro.fermapp.app.presentation.radial

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import ro.fermapp.app.navigation.Navigator
import ro.fermapp.app.navigation.Routes
import ro.fermapp.app.navigation.Tab
import ro.fermapp.app.data.Api
import ro.fermapp.app.data.Machine
import ro.fermapp.app.data.Parcel
import ro.fermapp.app.data.ParcelIntelligence
import ro.fermapp.app.data.SendResult
import ro.fermapp.app.data.Task
import ro.fermapp.app.data.TaskPriority
import ro.fermapp.app.data.TaskStatus
import ro.fermapp.app.data.Toast
import ro.fermapp.app.data.body
import ro.fermapp.app.data.canManage
import ro.fermapp.app.data.canOperate
import ro.fermapp.app.data.canPlan
import ro.fermapp.app.data.errorMessage
import ro.fermapp.app.data.intelligenceKey
import ro.fermapp.app.data.rememberActions
import ro.fermapp.app.data.rememberApi
import ro.fermapp.app.data.rememberAuth
import ro.fermapp.app.data.rememberMachines
import ro.fermapp.app.data.rememberMapOverview
import ro.fermapp.app.data.rememberParcels
import ro.fermapp.app.data.rememberTasks
import ro.fermapp.app.data.rememberTeam
import ro.fermapp.app.data.rememberWork
import ro.fermapp.app.presentation.features.CatalogPrefs
import ro.fermapp.app.presentation.features.CompatibilityNotice
import ro.fermapp.app.presentation.features.TillageBadge
import ro.fermapp.app.presentation.features.TillageSection
import ro.fermapp.app.presentation.features.machineFuelLPerH
import ro.fermapp.app.platform.rememberFilePicker
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.app.presentation.theme.Space
import ro.fermapp.app.presentation.components.Choice
import ro.fermapp.app.presentation.components.ChoiceOption
import ro.fermapp.app.presentation.components.Field
import ro.fermapp.app.presentation.components.ProgressTrack
import ro.fermapp.app.presentation.components.RunCard
import ro.fermapp.app.presentation.components.TASK_TYPES
import ro.fermapp.app.presentation.components.TextVariant
import ro.fermapp.app.presentation.components.Txt
import ro.fermapp.app.presentation.components.MACHINE_TYPES
import ro.fermapp.app.presentation.components.PRIORITIES
import ro.fermapp.app.presentation.components.WORK_TYPES
import ro.fermapp.app.presentation.components.localZone
import ro.fermapp.app.presentation.components.number
import ro.fermapp.app.presentation.components.parseRoDate
import ro.fermapp.app.presentation.components.shortDate
import ro.fermapp.app.presentation.components.toRoDate
import ro.fermapp.domain.HealthClass
import ro.fermapp.domain.IMPLEMENT_CATALOG
import ro.fermapp.domain.ImplementEntry
import ro.fermapp.domain.TillageMachine
import ro.fermapp.domain.checkMachineCompatibility
import ro.fermapp.domain.checkTaskCompatibility
import ro.fermapp.domain.checkWorkCompatibility
import ro.fermapp.domain.profile

/** What every sheet receives. */
class SheetScope(
    val parcel: Parcel,
    val params: Map<String, String>,
    val close: () -> Unit,
    val navigator: Navigator,
    val openSheet: (actionId: String, params: Map<String, String>) -> Unit,
    val openParcel: (Parcel) -> Unit,
)

private val PRIORITY_COLOR = mapOf(
    TaskPriority.LOW to FarmColors.straw,
    TaskPriority.MEDIUM to FarmColors.water,
    TaskPriority.HIGH to FarmColors.amber,
    TaskPriority.URGENT to FarmColors.rust,
)
private val taskTypeOptions = TASK_TYPES.map { (value, label) -> ChoiceOption(value, label) }
private val priorityOptions = TaskPriority.entries.map { ChoiceOption(it, PRIORITIES[it.name] ?: it.name) }
private val toast: (String) -> Unit = Toast::show

/** One bottom sheet for every wheel action that needs a form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadialSheetHost(controller: RadialController, parcels: List<Parcel>, navigator: Navigator, openParcel: (Parcel) -> Unit) {
    val request = controller.sheet ?: return
    val parcel = parcels.firstOrNull { it.id == request.parcelId } ?: return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        scope.launch { state.hide() }.invokeOnCompletion { controller.closeSheet() }
    }
    ModalBottomSheet(
        onDismissRequest = { controller.closeSheet() },
        sheetState = state,
        containerColor = FarmColors.loam,
        modifier = Modifier.widthIn(max = 640.dp),
    ) {
        val action = request.action
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Space.lg, end = Space.lg, bottom = Space.xxl).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(FarmColors.furrow).border(1.dp, action.accent.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(action.icon(ParcelSnapshot(parcel, null, emptyList(), 0, false, null)), null, tint = action.accent, modifier = Modifier.size(20.dp)) }
                Column(Modifier.weight(1f)) {
                    Txt(action.sheetTitle ?: action.label, TextVariant.Title, maxLines = 1)
                    Txt("${parcel.name}, ${parcel.code}", TextVariant.Small, maxLines = 1)
                }
                IconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close", tint = FarmColors.straw) }
            }
            val sheetScope = SheetScope(parcel, request.params, close, navigator, { id, params -> controller.openSheet(id, parcel.id, params) }, openParcel)
            androidx.compose.runtime.key(request.token) {
                when (action.sheet) {
                    RadialSheet.MACHINE -> MachineSheet(sheetScope)
                    RadialSheet.IRRIGATION -> IrrigationSheet(sheetScope)
                    RadialSheet.TASKS -> TasksSheet(sheetScope)
                    RadialSheet.FIELD_WORK -> FieldWorkSheet(sheetScope)
                    RadialSheet.CROP_STATUS -> CropStatusSheet(sheetScope)
                    RadialSheet.TILLAGE -> TillageSheet(sheetScope)
                    RadialSheet.NOTE -> NoteSheet(sheetScope)
                    RadialSheet.PHOTO -> PhotoSheet(sheetScope)
                    RadialSheet.PLAN -> PlanSheet(sheetScope)
                    null -> Unit
                }
            }
        }
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
private fun SheetButtons(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), content = content)
}

@Composable
private fun Body(content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.md), content = content)
}

@Composable
private fun Note(text: String, color: androidx.compose.ui.graphics.Color? = null) = Txt(text, TextVariant.Small, color = color)

private fun inDays(days: Int): Instant = Clock.System.now() + days.days

/** Quick date chips plus a typed date, kept as DD.MM.YYYY like the rest of the app. */
@Composable
private fun DuePicker(value: String, onChange: (String) -> Unit, label: String = "Date (DD.MM.YYYY)") {
    val presets = listOf("Today" to 0, "Tomorrow" to 1, "In 3 days" to 3, "Next week" to 7).map { (name, days) -> ChoiceOption(toRoDate(inDays(days)), name) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Choice(presets, presets.firstOrNull { it.value == value }?.value, onChange)
        Field(value, onChange, label)
        if (value.isNotEmpty() && parseRoDate(value) == null) Note("Use the DD.MM.YYYY format.", FarmColors.rust)
    }
}

@Composable
private fun PickRow(selected: Boolean, enabled: Boolean = true, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) FarmColors.wheat.copy(alpha = 0.1f) else FarmColors.furrow)
            .border(1.dp, if (selected) FarmColors.wheat else FarmColors.line, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        content = content,
    )
}

@Composable
private fun Tag(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.widthIn(max = 140.dp).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.18f)).padding(horizontal = Space.sm, vertical = 2.dp)) {
        Text(text, color = color, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun Machine.tillage() = TillageMachine(type, tillageSystems?.map { it.name }, name)

// ---------------------------------------------------------------- tractor

/** The widest implement the tractor can pull, from the indicative catalog. */
fun implementSetup(implement: ImplementEntry, powerHp: Double?): Triple<Double, Double, Double> {
    val sorted = implement.widthsM.sorted()
    val pullable = if (powerHp != null && powerHp > 0) sorted.filter { it * implement.hpPerMeter <= powerHp } else emptyList()
    val width = pullable.lastOrNull() ?: sorted[(sorted.size - 1) / 2]
    return Triple(width, implement.speedKmh, implement.efficiencyPct)
}

private val TRACTOR_OPERATIONS = WORK_TYPES.map { (value, label) -> ChoiceOption(value, label) }

@Composable
private fun MachineSheet(s: SheetScope) {
    val machines = rememberMachines().data.orEmpty()
    val overview = rememberMapOverview().data.orEmpty()
    val parcels = rememberParcels().data.orEmpty()
    var machineId by remember { mutableStateOf<String?>(null) }
    var type by remember { mutableStateOf("DISCING") }
    var confirm by remember { mutableStateOf<List<String>?>(null) }
    val actions = rememberActions()
    // A machine already running an operation cannot be sent to a second parcel; a run at 100% frees it.
    val busy = remember(overview, parcels) {
        val names = parcels.associate { it.id to it.name }
        buildMap {
            overview.forEach { item ->
                item.work.forEach { work ->
                    val machine = work.machine
                    if (machine != null && ro.fermapp.app.presentation.components.isRunActive(work)) put(machine.id, names[item.parcelId] ?: "another parcel")
                }
            }
        }
    }
    val list = machines.sortedWith(compareBy<Machine>({ it.id in busy }, { it.type != "TRACTOR" }))
    val machine = list.firstOrNull { it.id == machineId }
    val implement = IMPLEMENT_CATALOG.firstOrNull { it.operation.name == type }
    val setup = implement?.let { implementSetup(it, machine?.powerHp) }
    val tillage = s.parcel.tillageSystem
    val workCheck = checkWorkCompatibility(tillage, type)
    val machineCheck = checkMachineCompatibility(machine?.tillage(), tillage)
    fun start() = actions.run("work", "dashboard", "map-overview", intelligenceKey(s.parcel.id), "machines", onSuccess = s.close) {
        val (width, speed, efficiency) = setup ?: return@run
        val result = Api.post(
            "/work",
            body(
                "parcelId" to s.parcel.id, "machineId" to machineId, "type" to type,
                "workingWidthM" to width, "speedKmh" to speed, "efficiencyPct" to efficiency,
                "fuelLPerH" to machineFuelLPerH(machine, type), "fuelPricePerL" to CatalogPrefs.fuelPrice.value,
            ),
        )
        toast(
            if (result is SendResult.Queued) "Saved. The operation starts when the connection returns."
            else "${machine?.name ?: "Machine"} started ${WORK_TYPES[type]?.lowercase()} on ${s.parcel.name}.",
        )
    }
    Body {
        tillage?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TillageBadge(it, small = true)
                Note("Machines are checked against ${it.profile.name}.")
            }
        }
        if (list.isEmpty()) Note("No machines yet. Add them from Work, Machines.")
        for (item in list) {
            val where = busy[item.id]
            PickRow(item.id == machineId, enabled = where == null, onClick = { machineId = item.id }) {
                Icon(Icons.Outlined.Agriculture, null, tint = if (item.id == machineId) FarmColors.wheat else FarmColors.straw, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Txt(item.name, TextVariant.Subtitle, maxLines = 1)
                    Note(listOfNotNull(MACHINE_TYPES[item.type] ?: item.type, item.powerHp?.let { "${number(it, 0)} HP" }, item.operator?.fullName).joinToString(", "))
                }
                when {
                    where != null -> Tag("In work, $where", FarmColors.amber)
                    tillage != null && !checkMachineCompatibility(item.tillage(), tillage).compatible -> Tag("Not for ${tillage.profile.badge}", FarmColors.amber)
                    else -> Tag("Free", FarmColors.leaf)
                }
            }
        }
        Choice(TRACTOR_OPERATIONS, type, { type = it }, "Operation")
        CompatibilityNotice(workCheck)
        CompatibilityNotice(machineCheck)
        if (setup != null && implement != null) {
            Note("${implement.name}, ${number(setup.first)} m at ${number(setup.second, 0)} km/h. Adjust the settings in Work if needed.")
        } else {
            Note("No standard implement for ${WORK_TYPES[type]?.lowercase()}. Set width and speed in Work.")
        }
        SheetButtons {
            OutlinedButton(onClick = { s.close(); s.navigator.openTab(Tab.WORK, s.parcel.id, machineId, type) }, Modifier.weight(1f)) { Text("Adjust in Work") }
            Button(
                onClick = {
                    val problems = listOfNotNull(workCheck.message, machineCheck.message)
                    if (problems.isEmpty()) start() else confirm = problems
                },
                enabled = machineId != null && setup != null,
                modifier = Modifier.weight(1f),
            ) { Text("Start now") }
        }
    }
    confirm?.let { problems ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Not recommended") },
            text = { Text(problems.joinToString("\n\n")) },
            confirmButton = { TextButton(onClick = { confirm = null; start() }) { Text("Start anyway") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- irrigation

@Composable
private fun IrrigationSheet(s: SheetScope) {
    val role = rememberAuth().session?.role
    val runs = rememberMapOverview().data?.firstOrNull { it.parcelId == s.parcel.id }?.irrigation.orEmpty()
    val actions = rememberActions()
    var busy by remember { mutableStateOf(false) }
    Body {
        if (runs.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Icon(Icons.Outlined.WaterDrop, null, tint = FarmColors.straw, modifier = Modifier.size(20.dp))
                Txt("Not irrigating right now.")
            }
        } else {
            for (run in runs) {
                RunCard(
                    run,
                    run.label ?: "Irrigation",
                    if (run.status == ro.fermapp.app.data.RunStatus.PAUSED) "Paused" else "Running, ${run.doseMm?.let { "${number(it)} mm" } ?: "no dose set"}",
                    FarmColors.water,
                    canControl = canOperate(role),
                    busy = busy,
                ) { action ->
                    busy = true
                    actions.run("irrigation", "dashboard", "map-overview", intelligenceKey(s.parcel.id), onSuccess = { busy = false }) {
                        try {
                            Api.post("/irrigation/${run.id}/${action.name.lowercase()}")
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        }
        SheetButtons {
            if (canPlan(role)) {
                OutlinedButton(onClick = { s.openSheet("plan", mapOf("type" to "MOISTURE_CHECK", "title" to "Irrigation, ${s.parcel.name}")) }, Modifier.weight(1f)) { Text("Schedule") }
            }
            if (canOperate(role)) {
                Button(
                    onClick = { s.close(); s.navigator.openTab(Tab.IRRIGATION, s.parcel.id) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = FarmColors.water, contentColor = FarmColors.loam),
                ) { Text(if (runs.isNotEmpty()) "New run" else "Start irrigation") }
            }
        }
    }
}

// ---------------------------------------------------------------- to do

private val STATUS_ORDER = mapOf(TaskStatus.IN_PROGRESS to 0, TaskStatus.TODO to 1, TaskStatus.DONE to 2)

@Composable
private fun TasksSheet(s: SheetScope) {
    val auth = rememberAuth()
    val role = auth.session?.role
    val userId = auth.session?.user?.id
    val tasks = rememberTasks().data
    var type by remember { mutableStateOf<String?>(null) }
    var due by remember { mutableStateOf(toRoDate(inDays(1))) }
    val actions = rememberActions()
    val keys = arrayOf("tasks", "dashboard", "map-overview", intelligenceKey(s.parcel.id))
    fun mayMove(task: Task) = role != ro.fermapp.app.data.Role.OPERATOR || task.assignee?.id == userId
    val now = Clock.System.now()
    Body {
        if (tasks == null) {
            Note("Loading tasks…")
        } else {
            val mine = tasks.filter { it.parcel?.id == s.parcel.id }
            val open = mine.filter { it.status != TaskStatus.DONE }.sortedWith(compareBy({ STATUS_ORDER[it.status] }, { it.dueDate }))
            val done = mine.filter { it.status == TaskStatus.DONE }.takeLast(3)
            if (open.isEmpty()) Note("Nothing open on this parcel.")
            for (task in open + done) {
                val finished = task.status == TaskStatus.DONE
                val overdue = !finished && runCatching { Instant.parse(task.dueDate) < now }.getOrDefault(false)
                val editable = mayMove(task)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(8.dp)).background(FarmColors.furrow),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 4.dp, height = 56.dp).background(PRIORITY_COLOR.getValue(task.priority)))
                    IconButton(
                        onClick = { actions.run(*keys) { Api.post("/tasks/${task.id}/status", body("status" to if (finished) "TODO" else "DONE")) } },
                        enabled = editable,
                    ) {
                        Icon(
                            if (finished) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            task.title,
                            tint = if (finished) FarmColors.leaf else FarmColors.straw,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Column(Modifier.weight(1f).padding(vertical = Space.sm)) {
                        Text(
                            task.title,
                            color = if (finished) FarmColors.straw else FarmColors.chaff,
                            textDecoration = if (finished) TextDecoration.LineThrough else null,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Note(
                            listOfNotNull("${if (overdue) "Overdue" else "Due"} ${shortDate(task.dueDate)}", task.assignee?.fullName, if (task.status == TaskStatus.IN_PROGRESS) "In progress" else null).joinToString(", "),
                            if (overdue) FarmColors.rust else null,
                        )
                    }
                    if (task.status == TaskStatus.TODO && editable) {
                        TextButton(onClick = { actions.run(*keys) { Api.post("/tasks/${task.id}/status", body("status" to "IN_PROGRESS")) } }) {
                            Text("Start", color = FarmColors.wheat)
                        }
                    }
                }
            }
        }
        if (canPlan(role)) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Txt("Add a task", TextVariant.Subtitle)
                Choice(taskTypeOptions, type, { type = it })
                CompatibilityNotice(checkTaskCompatibility(s.parcel.tillageSystem, type))
                DuePicker(due, { due = it }, "Deadline (DD.MM.YYYY)")
                Button(
                    onClick = {
                        actions.run(*keys, onSuccess = { type = null; toast("Task added.") }) {
                            Api.post("/tasks", body("type" to type, "priority" to "MEDIUM", "dueDate" to parseRoDate(due)?.toString(), "parcelId" to s.parcel.id))
                        }
                    },
                    enabled = type != null && parseRoDate(due) != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Add task") }
            }
        }
        TextButton(onClick = { s.close(); s.navigator.openTab(Tab.TODO, s.parcel.id) }, Modifier.fillMaxWidth()) { Text("Open all tasks") }
    }
}

// ---------------------------------------------------------------- field work

class FieldWork(val work: String, val label: String, val detail: String?, val task: String)

val FIELD_WORKS = listOf(
    FieldWork("DISCING", "Discing", null, "SOIL_PREP"),
    FieldWork("PLOWING", "Ploughing", null, "SOIL_PREP"),
    FieldWork("SUBSOILING", "Land preparation", "Subsoiling", "SOIL_PREP"),
    FieldWork("SOWING", "Sowing", null, "SOWING"),
    FieldWork("FERTILIZING", "Fertilizing", null, "FERTILIZATION"),
    FieldWork("SPRAYING", "Herbicide", "Spraying", "HERBICIDE"),
    FieldWork("HARVESTING", "Harvesting", null, "HARVEST"),
)

@Composable
private fun FieldWorkSheet(s: SheetScope) {
    val role = rememberAuth().session?.role
    var selected by remember { mutableStateOf<FieldWork?>(null) }
    val tillage = s.parcel.tillageSystem
    val recommended = tillage?.profile?.operations?.map { it.workType.name }?.toSet().orEmpty()
    Body {
        tillage?.let { system ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TillageBadge(system, small = true)
                Note("Recommended for ${system.profile.name}: ${system.profile.operations.joinToString(", ") { it.label }}")
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm), maxItemsInEachRow = 3) {
            for (item in FIELD_WORKS) {
                val on = selected?.work == item.work
                val discouraged = !checkWorkCompatibility(tillage, item.work).compatible
                Box(
                    Modifier.weight(1f).heightIn(min = 84.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) FarmColors.wheat.copy(alpha = 0.1f) else FarmColors.furrow)
                        .border(1.dp, if (on) FarmColors.wheat else FarmColors.line, RoundedCornerShape(10.dp))
                        .clickable { selected = item }.padding(Space.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Outlined.Spa, null, tint = if (on) FarmColors.wheat else FarmColors.chaff, modifier = Modifier.size(26.dp))
                        Text(item.label, color = FarmColors.chaff, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.detail?.let { Text(it, color = FarmColors.straw, fontSize = 10.5.sp, maxLines = 1) }
                    }
                    when {
                        discouraged -> Icon(Icons.Outlined.WarningAmber, "Not recommended", tint = FarmColors.amber, modifier = Modifier.align(Alignment.TopEnd).size(14.dp))
                        item.work in recommended -> Icon(Icons.Outlined.Verified, "Recommended", tint = FarmColors.leaf, modifier = Modifier.align(Alignment.TopEnd).size(14.dp))
                    }
                }
            }
        }
        selected?.let { CompatibilityNotice(checkWorkCompatibility(tillage, it.work)) }
        SheetButtons {
            if (canPlan(role)) {
                OutlinedButton(
                    onClick = { selected?.let { s.openSheet("plan", mapOf("type" to it.task, "title" to it.label)) } },
                    enabled = selected != null,
                    modifier = Modifier.weight(1f),
                ) { Text("Schedule") }
            }
            if (canOperate(role)) {
                Button(
                    onClick = { selected?.let { s.close(); s.navigator.openTab(Tab.WORK, s.parcel.id, type = it.work) } },
                    enabled = selected != null,
                    modifier = Modifier.weight(1f),
                ) { Text("Start now") }
            }
        }
    }
}

// ---------------------------------------------------------------- crop status

private val CROP_STATUS = mapOf("NOT_SOWN" to "Not sown", "GROWING" to "Growing", "READY" to "Ready to harvest", "HARVESTED" to "Harvested")

@Composable
private fun RowScope.Indicator(label: String, value: String, color: androidx.compose.ui.graphics.Color = FarmColors.chaff) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(FarmColors.furrow).padding(Space.md), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Txt(label, TextVariant.Small)
        Txt(value, TextVariant.Subtitle, color = color, maxLines = 2)
    }
}

@Composable
private fun CropStatusSheet(s: SheetScope) {
    val data = rememberApi<ParcelIntelligence>(intelligenceKey(s.parcel.id), "/parcels/${s.parcel.id}/intelligence").data
    val last = rememberWork().data.orEmpty().filter { it.parcel.id == s.parcel.id }.maxByOrNull { it.startedAt }
    Body {
        if (data == null) {
            Note("Loading the crop data…")
            return@Body
        }
        val crop = data.crop
        val humidity = data.weather?.current?.humidityPct ?: data.weather?.today?.humidityPct
        val ndvi = data.satellite.latest
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Icon(Icons.Outlined.Spa, null, tint = FarmColors.leaf, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Txt(crop?.let { "${it.name} ${it.year}" } ?: "No crop this season", TextVariant.Subtitle)
                crop?.let { Note((CROP_STATUS[it.status] ?: it.status) + (it.sowingDate?.let { date -> ", sown ${shortDate(date)}" } ?: "")) }
            }
        }
        if (crop != null && crop.status == "GROWING") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                ProgressTrack(crop.percent.toDouble(), FarmColors.leaf)
                Note(
                    "Day ${crop.vegetationDay} of ${crop.totalDays}, ${crop.percent}% of the season" +
                        (crop.estimatedHarvestDate?.let { ", harvest around ${shortDate(it)}" } ?: ""),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Indicator("Humidity", humidity?.let { "${it.roundToInt()}%" } ?: "-", FarmColors.water)
            Indicator(
                "NDVI",
                ndvi?.let { number(it.ndvi, 2) } ?: "-",
                when (ndvi?.health?.healthClass) {
                    HealthClass.PROBLEM -> FarmColors.rust
                    HealthClass.MODERATE -> FarmColors.amber
                    else -> FarmColors.leaf
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Indicator("Stage", crop?.let { CROP_STATUS[it.status] ?: it.status } ?: "-")
            Indicator("Last operation", last?.let { "${WORK_TYPES[it.type] ?: it.type}, ${shortDate(it.startedAt)}" } ?: "None yet", FarmColors.wheat)
        }
        Button(onClick = { s.close(); s.openParcel(s.parcel) }, Modifier.fillMaxWidth()) { Text("Open the parcel sheet") }
    }
}

// ---------------------------------------------------------------- note

@Composable
private fun NoteSheet(s: SheetScope) {
    var text by remember { mutableStateOf("") }
    val actions = rememberActions()
    Body {
        Field(text, { text = it }, "What did you see in the field?", singleLine = false)
        Button(
            onClick = {
                actions.run(intelligenceKey(s.parcel.id), onSuccess = { toast("Observation saved."); s.close() }) {
                    Api.post("/parcels/${s.parcel.id}/observations", body("text" to text.trim()))
                }
            },
            enabled = text.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save observation") }
    }
}

// ---------------------------------------------------------------- photo

@Composable
private fun PhotoSheet(s: SheetScope) {
    var notes by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pick = rememberFilePicker(listOf("image/*")) { file ->
        uploading = true
        scope.launch {
            try {
                Api.upload("/parcels/${s.parcel.id}/photos", file.name, file.bytes, file.mimeType, if (notes.isNotBlank()) mapOf("notes" to notes.trim()) else emptyMap())
                ro.fermapp.app.data.Queries.invalidate(intelligenceKey(s.parcel.id))
                toast("Photo added to the parcel history.")
                s.close()
            } catch (error: Throwable) {
                toast("The photo was not uploaded: ${errorMessage(error)}")
            } finally {
                uploading = false
            }
        }
    }
    Body {
        Field(notes, { notes = it }, "Note for the photo (optional)", singleLine = false)
        Button(onClick = pick, enabled = !uploading, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Image, null, modifier = Modifier.size(18.dp))
            Text(if (uploading) "  Uploading…" else "  Choose a photo")
        }
        Note("The system picker also offers the camera on most phones.")
    }
}

// ---------------------------------------------------------------- tillage

@Composable
private fun TillageSheet(s: SheetScope) {
    val role = rememberAuth().session?.role
    val year = Clock.System.now().toLocalDateTime(localZone).year
    val crop = s.parcel.seasons?.firstOrNull { it.year == year }?.crop
    Body {
        TillageSection(s.parcel, canManage(role), crop)
        TextButton(onClick = { s.close(); s.navigator.open(Routes.TillageAnalysis) }, Modifier.fillMaxWidth()) { Text("Farm tillage analysis") }
    }
}

// ---------------------------------------------------------------- planning

@Composable
private fun PlanSheet(s: SheetScope) {
    val team = rememberTeam().data.orEmpty()
    var type by remember { mutableStateOf(s.params["type"]) }
    var title by remember { mutableStateOf(s.params["title"] ?: "") }
    var due by remember { mutableStateOf(toRoDate(inDays(1))) }
    var priority by remember { mutableStateOf(TaskPriority.MEDIUM) }
    var assigneeId by remember { mutableStateOf<String?>(null) }
    val actions = rememberActions()
    Body {
        Choice(taskTypeOptions, type, { type = it }, "Job")
        CompatibilityNotice(checkTaskCompatibility(s.parcel.tillageSystem, type))
        Field(title, { title = it }, "Title (optional)")
        DuePicker(due, { due = it })
        Choice(priorityOptions, priority, { priority = it }, "Priority")
        Choice(team.map { ChoiceOption(it.userId, it.fullName) }, assigneeId, { assigneeId = it }, "Responsible")
        Button(
            onClick = {
                actions.run("tasks", "dashboard", "map-overview", intelligenceKey(s.parcel.id), onSuccess = { toast("Scheduled for $due."); s.close() }) {
                    Api.post(
                        "/tasks",
                        body(
                            "type" to type, "title" to title.trim().ifEmpty { null }, "priority" to priority.name,
                            "dueDate" to parseRoDate(due)?.toString(), "parcelId" to s.parcel.id, "assigneeId" to assigneeId,
                        ),
                    )
                }
            },
            enabled = type != null && parseRoDate(due) != null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Schedule") }
    }
}

