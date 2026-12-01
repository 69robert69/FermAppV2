package ro.fermapp.app.data.copilot

import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ro.fermapp.app.data.Api
import ro.fermapp.app.data.Auth
import ro.fermapp.app.data.IrrigationRun
import ro.fermapp.app.data.Machine
import ro.fermapp.app.data.Parcel
import ro.fermapp.app.data.Queries
import ro.fermapp.app.data.Role
import ro.fermapp.app.data.SendResult
import ro.fermapp.app.data.Task
import ro.fermapp.app.data.TeamMember
import ro.fermapp.app.data.WorkSession
import ro.fermapp.app.data.body
import ro.fermapp.app.presentation.features.loadForecast
import ro.fermapp.app.presentation.screens.FarmEconomicsResponse
import ro.fermapp.app.presentation.components.localZone
import ro.fermapp.domain.CropCode
import ro.fermapp.domain.EconomicCategory
import ro.fermapp.domain.copilot.ChangeKind
import ro.fermapp.domain.copilot.CopilotDay
import ro.fermapp.domain.copilot.CopilotEconomics
import ro.fermapp.domain.copilot.CopilotHour
import ro.fermapp.domain.copilot.CopilotMachine
import ro.fermapp.domain.copilot.CopilotMember
import ro.fermapp.domain.copilot.CopilotParcel
import ro.fermapp.domain.copilot.CopilotPriority
import ro.fermapp.domain.copilot.CopilotRun
import ro.fermapp.domain.copilot.CopilotSeason
import ro.fermapp.domain.copilot.CopilotSoil
import ro.fermapp.domain.copilot.CopilotTask
import ro.fermapp.domain.copilot.CopilotTaskStatus
import ro.fermapp.domain.copilot.CopilotWeather
import ro.fermapp.domain.copilot.FarmSnapshot
import ro.fermapp.domain.copilot.MemberRole
import ro.fermapp.domain.copilot.Observation
import ro.fermapp.domain.copilot.RunKind
import ro.fermapp.domain.copilot.RunStatus
import ro.fermapp.domain.copilot.TaskChange
import ro.fermapp.domain.copilot.TaskProposal
import ro.fermapp.domain.copilot.TaskSource

@Serializable
private data class SeasonDto(
    val year: Int,
    val crop: CropCode,
    val sowingDate: String? = null,
    val harvestDate: String? = null,
    val yieldT: Double? = null,
    val expectedYieldTHa: Double? = null,
    val expectedPricePerT: Double? = null,
    val actualPricePerT: Double? = null,
)

@Serializable
private data class SoilDto(
    val status: String? = null,
    val ph: Double? = null,
    val organicMatterPct: Double? = null,
    val clayPct: Double? = null,
    val sandPct: Double? = null,
    val waterHoldingMmPerM: Double? = null,
    val texture: String? = null,
    val label: String? = null,
)

@Serializable
private data class ObservationDto(val text: String, val createdAt: String)

/**
 * The copilot's view of the farm and its task actions, over the FermApp API.
 */
object CopilotRepository {
    /** Keys of the screens a task change affects. */
    private val TASK_KEYS = arrayOf("tasks", "dashboard", "map-overview", "intelligence")

    /**
     * The server stores 14 task types; the copilot plans with finer ones. Each maps to the closest
     * server type, and the task title keeps the exact operation.
     */
    private val SERVER_TYPES = mapOf(
        "PLOWING" to "SOIL_PREP", "DISKING" to "SOIL_PREP", "SUBSOILING" to "SOIL_PREP", "CHISELING" to "SOIL_PREP",
        "STRIP_TILL" to "SOIL_PREP", "SOIL_SAMPLING" to "SOIL_PREP",
        "NITROGEN" to "FERTILIZATION", "FOLIAR_FEEDING" to "FERTILIZATION",
        "IRRIGATION_START" to "MOISTURE_CHECK", "IRRIGATION_STOP" to "MOISTURE_CHECK", "IRRIGATION_CHECK" to "MOISTURE_CHECK",
        "CROP_SCOUTING" to "PEST_CHECK", "FIELD_INSPECTION" to "PEST_CHECK", "WEED_MONITORING" to "PEST_CHECK",
        "GRAIN_TRANSPORT" to "HARVEST",
    )
    private val SERVER_TYPE_NAMES = setOf(
        "FERTILIZATION", "HERBICIDE", "FUNGICIDE", "INSECTICIDE", "PEST_CHECK", "DISEASE_CHECK", "MOISTURE_CHECK",
        "LEAF_ANALYSIS", "HARVEST", "SOIL_PREP", "SEED_PURCHASE", "SOWING", "EMERGENCE_CHECK", "HARVEST_PREP",
    )

    fun serverType(type: String): String = if (type in SERVER_TYPE_NAMES) type else SERVER_TYPES[type] ?: "PEST_CHECK"

    /** Due dates are stored as instants; the copilot reasons in local calendar days. */
    fun localDay(value: String): String = runCatching { Instant.parse(value).toLocalDateTime(localZone).date.toString() }.getOrElse { value.take(10) }

    /** Local noon of a calendar day, so the stored instant stays on that day in every nearby time zone. */
    fun dueInstant(day: String): String = LocalDate.parse(day).atTime(LocalTime(12, 0)).toInstant(localZone).toString()

    fun canSeeFinance(role: Role?) = role != Role.OPERATOR

    /** The local wall-clock time written like toISOString(), with seconds and milliseconds always present. */
    private fun localWallClockIso(): String {
        val t = Clock.System.now().toLocalDateTime(localZone)
        fun two(n: Int) = n.toString().padStart(2, '0')
        return "${t.date}T${two(t.hour)}:${two(t.minute)}:${two(t.second)}.${(t.nanosecond / 1_000_000).toString().padStart(3, '0')}Z"
    }

    // ------------------------------------------------------------------ snapshot

    /** Gathers fields, operations, machinery, weather, economics, soil, yields and to-dos into one context. */
    suspend fun buildSnapshot(): FarmSnapshot = coroutineScope {
        val session = Auth.current.session ?: error("Not signed in.")
        val finance = canSeeFinance(session.role)
        val year = Clock.System.now().toLocalDateTime(localZone).year
        val parcelsAsync = async { Api.get<List<Parcel>>("/parcels").filter { it.archivedAt == null } }
        val tasksAsync = async { Api.get<List<Task>>("/tasks") }
        val workAsync = async { runCatching { Api.get<List<WorkSession>>("/work") }.getOrDefault(emptyList()) }
        val irrigationAsync = async { runCatching { Api.get<List<IrrigationRun>>("/irrigation") }.getOrDefault(emptyList()) }
        val machinesAsync = async { runCatching { Api.get<List<Machine>>("/machines") }.getOrDefault(emptyList()) }
        val teamAsync = async { runCatching { Api.get<List<TeamMember>>("/team") }.getOrDefault(emptyList()) }
        val economicsAsync = async { if (finance) economicsByParcel(year) else emptyMap() }

        val parcels = parcelsAsync.await()
        val weatherAsync = async { farmWeather(parcels) }
        val parcelData = parcels.map { parcel ->
            async {
                val seasons = runCatching { Api.get<List<SeasonDto>>("/parcels/${parcel.id}/seasons") }.getOrDefault(emptyList())
                val soil = runCatching { Api.get<SoilDto>("/parcels/${parcel.id}/soil") }.getOrNull()
                val notes = runCatching { Api.get<List<ObservationDto>>("/parcels/${parcel.id}/observations") }.getOrDefault(emptyList())
                Triple(seasons, soil, notes)
            }
        }.awaitAll()
        val economics = economicsAsync.await()

        FarmSnapshot(
            // Local wall-clock time written as ISO, so the copilot's "today" is the phone's calendar day.
            now = localWallClockIso(),
            farmName = session.farm.name,
            canSeeFinance = finance,
            weather = weatherAsync.await(),
            parcels = parcels.mapIndexed { index, parcel ->
                val (seasons, soil, notes) = parcelData[index]
                CopilotParcel(
                    id = parcel.id,
                    name = parcel.name,
                    code = parcel.code,
                    areaHa = parcel.areaHa,
                    tillage = parcel.tillageSystem,
                    irrigatedHa = parcel.irrigatedAreaHa,
                    notes = parcel.notes,
                    seasons = seasons.sortedByDescending { it.year }.map {
                        CopilotSeason(
                            year = it.year,
                            crop = it.crop,
                            sowingDate = it.sowingDate?.let(::localDay),
                            harvestDate = it.harvestDate?.let(::localDay),
                            yieldT = it.yieldT,
                            expectedYieldTHa = it.expectedYieldTHa,
                            expectedPricePerT = it.expectedPricePerT,
                            actualPricePerT = it.actualPricePerT,
                        )
                    },
                    soil = soil?.takeIf { it.status == "READY" }?.let {
                        CopilotSoil(it.ph, it.organicMatterPct, it.clayPct, it.sandPct, it.waterHoldingMmPerM, it.texture, it.label)
                    },
                    economics = economics[parcel.id],
                    observations = notes.sortedByDescending { it.createdAt }.take(10).map { Observation(localDay(it.createdAt), it.text) },
                )
            },
            tasks = tasksAsync.await().map { task ->
                CopilotTask(
                    id = task.id,
                    parcelId = task.parcel?.id,
                    title = task.title,
                    type = task.type,
                    priority = CopilotPriority.valueOf(task.priority.name),
                    status = CopilotTaskStatus.valueOf(task.status.name),
                    dueDate = localDay(task.dueDate),
                    assigneeId = task.assignee?.id,
                    machineId = task.machine?.id,
                    source = when {
                        task.source == "AI" -> TaskSource.AI
                        task.source == "PLAN" || task.planStepKey != null -> TaskSource.PLAN
                        else -> TaskSource.USER
                    },
                )
            },
            runs = workAsync.await().map { run ->
                CopilotRun(
                    id = run.id, kind = RunKind.WORK, parcelId = run.parcel.id, type = run.type, status = RunStatus.valueOf(run.status.name),
                    startDate = run.startedAt, machineId = run.machine?.id, operatorId = run.operator.id, areaHa = run.areaHa,
                )
            } + irrigationAsync.await().map { run ->
                CopilotRun(
                    id = run.id, kind = RunKind.IRRIGATION, parcelId = run.parcel.id, type = run.systemType.name,
                    status = RunStatus.valueOf(run.status.name), startDate = run.startedAt, areaHa = 0.0, doseMm = run.doseMm,
                )
            },
            machines = machinesAsync.await().map { CopilotMachine(it.id, it.name, it.type, it.powerHp) },
            members = teamAsync.await().map { CopilotMember(it.userId, it.fullName, MemberRole.valueOf(it.role.name)) },
        )
    }

    /** Forecast at the area-weighted centre of the farm, from the phone's own weather source. */
    private suspend fun farmWeather(parcels: List<Parcel>): CopilotWeather? {
        val area = parcels.sumOf { it.areaHa }
        if (parcels.isEmpty() || area <= 0) return null
        val lat = parcels.sumOf { it.centerLat * it.areaHa } / area
        val lng = parcels.sumOf { it.centerLng * it.areaHa } / area
        val forecast = runCatching { loadForecast(lat, lng) }.getOrNull() ?: return null
        val now = Clock.System.now().toLocalDateTime(localZone).toString().take(13)
        val hours = forecast.hours.filter { it.time.take(13) >= now }
        val today = hours.firstOrNull()?.time?.take(10) ?: now.take(10)
        val byDate = forecast.hours.groupBy { it.time.take(10) }
        val days = forecast.days.filter { it.date >= today }.take(10).map { day ->
            val dayHours = byDate[day.date].orEmpty()
            CopilotDay(
                date = day.date,
                tMinC = day.tMinC,
                tMaxC = day.tMaxC,
                precipitationMm = day.precipitationMm,
                rainProbabilityPct = dayHours.mapNotNull { it.precipitationProbabilityPct }.maxOrNull() ?: 0.0,
                windMaxKmh = dayHours.maxOfOrNull { it.windKmh },
                et0Mm = dayHours.mapNotNull { it.et0Mm }.takeIf { it.isNotEmpty() }?.sum()?.let { (it * 10).roundToInt() / 10.0 },
            )
        }
        return CopilotWeather(
            days = days,
            hours = hours.take(120).map { CopilotHour(it.time, it.temperatureC, it.humidityPct, it.precipitationMm, it.precipitationProbabilityPct, it.windKmh, it.weatherCode) },
            // The phone has no rain archive; the copilot treats it as unknown.
            past30RainMm = null,
        )
    }

    private suspend fun economicsByParcel(year: Int): Map<String, CopilotEconomics> {
        val farm = runCatching { Api.get<FarmEconomicsResponse>("/economics/farm", mapOf("year" to year)) }.getOrNull() ?: return emptyMap()
        val result = mutableMapOf<String, CopilotEconomics>()
        for (item in farm.parcels) {
            val season = item.result.season
            if (season.total <= 0 && item.result.expected == null && item.result.actual == null) continue
            result[item.parcelId] = CopilotEconomics(
                year = year,
                costPerHa = season.perHa,
                totalCost = season.total,
                costShares = EconomicCategory.entries
                    .filter { season.total > 0 && (season.byCategory[it] ?: 0.0) > 0 }
                    .associate { it.label to ((season.byCategory[it] ?: 0.0) / season.total * 100).roundToInt().toDouble() },
                expectedProfitPerHa = item.result.expected?.profitPerHa,
                actualProfitPerHa = item.result.actual?.profitPerHa,
                revenuePerHa = item.result.actual?.revenuePerHa ?: item.result.expected?.revenuePerHa,
            )
        }
        return result
    }

    // ------------------------------------------------------------------ actions

    private fun created(result: SendResult<*>): String {
        val value = (result as? SendResult.Done<*>)?.value as? kotlinx.serialization.json.JsonElement
            ?: error("This action needs an internet connection.")
        return value.jsonObject.getValue("id").jsonPrimitive.content
    }

    private suspend fun createTask(fields: TaskFields): String = created(
        Api.post(
            "/tasks",
            body(
                "type" to fields.type, "title" to fields.title, "description" to fields.description, "priority" to fields.priority,
                "dueDate" to fields.dueDate, "parcelId" to fields.parcelId, "assigneeId" to fields.assigneeId,
            ),
            offline = false,
        ),
    )

    suspend fun createTaskFromProposal(proposal: TaskProposal, auto: Boolean): CopilotAction {
        val taskId = createTask(
            TaskFields(
                type = serverType(proposal.type),
                title = proposal.title,
                description = proposal.reason,
                priority = proposal.priority.name,
                dueDate = dueInstant(proposal.dueDate),
                parcelId = proposal.parcelId,
                assigneeId = proposal.assigneeId,
            ),
        )
        Queries.invalidate(*TASK_KEYS)
        return CopilotAction(newId(), nowIso(), ActionKind.CREATE, taskId, proposal.title, proposal.parcelId, auto, null, "Created for ${proposal.dueDate}")
    }

    suspend fun applyTaskChange(change: TaskChange, auto: Boolean): CopilotAction {
        val task = Api.get<List<Task>>("/tasks").firstOrNull { it.id == change.taskId } ?: error("The task no longer exists.")
        fun action(kind: ActionKind, before: TaskFields, summary: String) =
            CopilotAction(newId(), nowIso(), kind, task.id, task.title, task.parcel?.id, auto, before, summary)
        val result = when {
            change.kind == ChangeKind.CANCEL -> {
                Api.delete("/tasks/${task.id}", offline = false)
                action(
                    ActionKind.CANCEL,
                    TaskFields(task.type, task.title, task.description, task.priority.name, task.dueDate, task.parcel?.id, task.assignee?.id),
                    "Cancelled",
                )
            }
            change.kind == ChangeKind.PRIORITY && change.toPriority != null -> {
                Api.patch("/tasks/${task.id}", body("priority" to change.toPriority!!.name), offline = false)
                action(ActionKind.PRIORITY, TaskFields(priority = task.priority.name), "Priority ${task.priority.name.lowercase()} → ${change.toPriority!!.name.lowercase()}")
            }
            else -> {
                val toDate = change.toDate ?: error("The change has no new date.")
                Api.patch("/tasks/${task.id}", body("dueDate" to dueInstant(toDate)), offline = false)
                action(ActionKind.RESCHEDULE, TaskFields(dueDate = task.dueDate), "Moved ${localDay(task.dueDate)} → $toDate")
            }
        }
        Queries.invalidate(*TASK_KEYS)
        return result
    }

    /** Reverses an action: deletes a created task, restores a date or priority, or brings a cancelled task back. */
    suspend fun undo(action: CopilotAction): String? {
        var restored: String? = null
        when {
            action.kind == ActionKind.CREATE -> Api.delete("/tasks/${action.taskId}", offline = false)
            action.kind == ActionKind.CANCEL && action.before != null -> restored = createTask(action.before)
            action.before != null -> Api.patch(
                "/tasks/${action.taskId}",
                body("priority" to action.before.priority, "dueDate" to action.before.dueDate),
                offline = false,
            )
        }
        Queries.invalidate(*TASK_KEYS)
        return restored
    }

}
