package ro.fermapp.app.presentation.copilot

import ro.fermapp.app.di.AppContainer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.ArrowCircleRight
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.Euro
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Satellite
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import ro.fermapp.app.data.copilot.AnswerSource
import ro.fermapp.app.data.copilot.AutomationMode
import ro.fermapp.app.data.copilot.ChatMessage
import ro.fermapp.app.data.copilot.ChatRole
import ro.fermapp.app.data.copilot.Gemini
import ro.fermapp.app.data.copilot.ItemState
import ro.fermapp.app.data.copilot.ItemStatus
import ro.fermapp.app.data.rememberMachines
import ro.fermapp.app.data.rememberParcels
import ro.fermapp.app.data.rememberTeam
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.app.presentation.theme.Space
import ro.fermapp.app.presentation.components.Field
import ro.fermapp.app.presentation.components.IconAction
import ro.fermapp.app.presentation.components.OfflineBanner
import ro.fermapp.app.presentation.components.TextVariant
import ro.fermapp.app.presentation.components.Txt
import ro.fermapp.app.presentation.components.shortDate
import ro.fermapp.domain.copilot.CATEGORY_LABELS
import ro.fermapp.domain.copilot.ChangeKind
import ro.fermapp.domain.copilot.Confidence
import ro.fermapp.domain.copilot.CopilotInsight
import ro.fermapp.domain.copilot.CopilotPriority
import ro.fermapp.domain.copilot.InsightKind
import ro.fermapp.domain.copilot.Severity
import ro.fermapp.domain.copilot.TaskChange
import ro.fermapp.domain.copilot.TaskProposal

private val PRIORITY_COLOR = mapOf(
    CopilotPriority.LOW to FarmColors.straw,
    CopilotPriority.MEDIUM to FarmColors.water,
    CopilotPriority.HIGH to FarmColors.amber,
    CopilotPriority.URGENT to FarmColors.rust,
)
private val SEVERITY_COLOR = mapOf(Severity.INFO to FarmColors.water, Severity.WARNING to FarmColors.amber, Severity.CRITICAL to FarmColors.rust)
private val INSIGHT_ICON = mapOf(
    InsightKind.OVERDUE to Icons.Outlined.Schedule,
    InsightKind.UPCOMING to Icons.Outlined.CalendarMonth,
    InsightKind.WEATHER to Icons.Outlined.Cloud,
    InsightKind.MACHINERY to Icons.Outlined.Agriculture,
    InsightKind.FERTILIZATION to Icons.Outlined.Spa,
    InsightKind.HARVEST to Icons.Outlined.Spa,
    InsightKind.IRRIGATION to Icons.Outlined.WaterDrop,
    InsightKind.PROFIT to Icons.Outlined.Euro,
    InsightKind.DATA to Icons.Outlined.Storage,
    InsightKind.SATELLITE to Icons.Outlined.Satellite,
)
private val CONFIDENCE = mapOf(Confidence.HIGH to "High confidence", Confidence.MEDIUM to "Medium confidence", Confidence.LOW to "Low confidence")

private val FARM_QUESTIONS = listOf(
    "Which field should I prioritize?",
    "What operations are scheduled this week?",
    "Which field has the highest ROI?",
    "How many fields have overdue operations?",
)
private val FIELD_QUESTIONS = listOf(
    "What should I plant here next year?",
    "When should I fertilize?",
    "Should I irrigate this week?",
    "What yield can I expect?",
    "When should I harvest?",
)

/** Names for ids in suggestions: parcels, operators and machines. */
private class Names(val parcel: (String?) -> String?, val member: (String?) -> String?, val machine: (String?) -> String?)

@Composable
private fun rememberNames(): Names {
    val parcels = rememberParcels().data
    val team = rememberTeam().data
    val machines = rememberMachines().data
    return Names(
        parcel = { id -> id?.let { parcels?.firstOrNull { p -> p.id == it }?.name } },
        member = { id -> id?.let { team?.firstOrNull { m -> m.userId == it }?.fullName } },
        machine = { id -> id?.let { machines?.firstOrNull { m -> m.id == it }?.name } },
    )
}

/**
 * The copilot: answers from the farm data on the phone,
 * turns advice into tasks and changes them, with every action logged and reversible.
 */
@Composable
fun CopilotScreen(viewModel: CopilotViewModel = viewModel { AppContainer.copilotViewModel() }) {
    val state by viewModel.state.collectAsState()
    val thinking by viewModel.thinking.collectAsState()
    val names = rememberNames()
    var draft by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    val focus = names.parcel(state.memory.parcelId)

    LaunchedEffect(state.messages.size, thinking) {
        if (state.messages.isNotEmpty()) list.animateScrollToItem(list.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1)
    }

    fun send(text: String) {
        if (text.isBlank() || thinking) return
        draft = ""
        viewModel.ask(text)
    }

    val suggestions = if (focus != null) FIELD_QUESTIONS.map { it.replace("here", "on $focus") } else FARM_QUESTIONS
    val subtitle = listOfNotNull(if (focus != null) "Talking about $focus" else "Whole farm", viewModel.effectiveMode.label, if (Gemini.configured) "Gemini" else null)

    Column(Modifier.fillMaxSize().background(FarmColors.loam).imePadding()) {
        OfflineBanner()
        Row(Modifier.padding(start = Space.lg, end = Space.sm, top = Space.lg, bottom = Space.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("Copilot", TextVariant.Display)
                Txt(subtitle.joinToString(" · "), TextVariant.Small)
            }
            if (state.messages.isNotEmpty()) IconAction(Icons.Outlined.DeleteSweep, "Start a new conversation", { viewModel.clear() })
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Space.lg, end = Space.lg, bottom = Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            if (state.messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                        Txt(
                            "Ask about any field, crop, task, machine, the weather or money. I read the farm’s data first, and I can turn advice into tasks" +
                                (if (state.mode == AutomationMode.AUTO) " automatically" else "") + ".",
                            color = FarmColors.straw,
                        )
                        Insights(viewModel) { send(it) }
                    }
                }
            }
            items(state.messages, key = { it.id }) { message ->
                if (message.role == ChatRole.USER) {
                    Row(Modifier.fillMaxWidth().padding(start = Space.xxl), horizontalArrangement = Arrangement.End) {
                        Box(Modifier.weight(1f, fill = false).clip(RoundedCornerShape(10.dp)).background(FarmColors.wheat).padding(Space.md)) {
                            Txt(message.text.orEmpty(), color = FarmColors.wheatInk)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FarmColors.furrow).padding(Space.md)) {
                        if (message.answer != null) AnswerView(message, names, viewModel) else Txt(message.text.orEmpty())
                    }
                }
            }
            if (thinking) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        CircularProgressIndicator(color = FarmColors.wheat, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Txt("Reading fields, tasks, machines, weather and costs…", TextVariant.Small)
                    }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    for (suggestion in suggestions) {
                        Box(
                            Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, FarmColors.line, RoundedCornerShape(18.dp))
                                .clickable { send(suggestion) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) { Txt(suggestion, TextVariant.Small, color = FarmColors.chaff) }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().background(FarmColors.furrow).padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            Field(draft, { draft = it.take(2000) }, "Ask the copilot", Modifier.weight(1f))
            IconAction(Icons.AutoMirrored.Outlined.Send, "Send question", { send(draft) }, tint = FarmColors.wheat)
        }
    }
}


@Composable
private fun SectionList(icon: ImageVector, title: String, items: List<String>, color: Color = FarmColors.straw) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
            Txt(title, TextVariant.Small, color = color)
        }
        for (item in items) {
            Row(Modifier.padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt("•", TextVariant.Small, color = FarmColors.straw)
                Txt(item, TextVariant.Small, color = FarmColors.chaff, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, busy: Boolean = false, quiet: Boolean = false, onClick: () -> Unit) {
    val content = if (quiet) FarmColors.wheat else FarmColors.wheatInk
    Row(
        Modifier.padding(top = Space.xs).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
            .then(if (quiet) Modifier.border(BorderStroke(1.dp, FarmColors.line), RoundedCornerShape(20.dp)) else Modifier.background(FarmColors.wheat))
            .clickable(enabled = !busy, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (busy) CircularProgressIndicator(color = content, modifier = Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(icon, null, tint = content, modifier = Modifier.size(16.dp))
        Txt(label, TextVariant.Small, color = content)
    }
}

@Composable
private fun ItemStatusRow(item: ItemState, onUndo: () -> Unit) {
    if (item.state == ItemStatus.FAILED) {
        Txt(item.error.orEmpty(), TextVariant.Small, color = FarmColors.rust)
        return
    }
    val done = item.state == ItemStatus.DONE
    val color = if (done) FarmColors.leaf else FarmColors.straw
    Row(Modifier.padding(top = Space.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.Undo, null, tint = color, modifier = Modifier.size(16.dp))
        Txt(if (done) "Done" else "Undone", TextVariant.Small, color = color, modifier = Modifier.weight(1f))
        if (done && item.actionId != null) Txt("Undo", TextVariant.Small, color = FarmColors.wheat, modifier = Modifier.clickable(onClick = onUndo).padding(4.dp))
    }
}

/** A card with a coloured stripe on the left, like the cards of the original screen. */
@Composable
private fun StripeCard(stripe: Color, background: Color = FarmColors.ridge, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(8.dp)).background(background)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(stripe))
        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun ProposalCard(proposal: TaskProposal, message: ChatMessage, names: Names, viewModel: CopilotViewModel, nested: Boolean = false) {
    val mode = viewModel.effectiveMode
    val item = message.items[proposal.key]
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val who = listOfNotNull(names.member(proposal.assigneeId), names.machine(proposal.machineId)).joinToString(" · ")
    val created = item?.state == ItemStatus.DONE
    val pendingFollowUps = proposal.followUps.filter { message.items[it.key]?.state != ItemStatus.DONE }
    fun run(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            block()
            busy = false
        }
    }
    StripeCard(PRIORITY_COLOR.getValue(proposal.priority), if (nested) FarmColors.furrow else FarmColors.ridge) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.SmartToy, null, tint = FarmColors.wheat, modifier = Modifier.size(16.dp))
            Txt("${if (nested) "Follow-up" else "Suggested task"} · ${CATEGORY_LABELS.getValue(proposal.category)}", TextVariant.Small, color = FarmColors.wheat)
        }
        Txt(proposal.title, TextVariant.Subtitle)
        Txt(
            listOfNotNull(
                names.parcel(proposal.parcelId),
                "Due ${shortDate(proposal.dueDate)}",
                "window ${shortDate(proposal.window.start)}–${shortDate(proposal.window.end)}",
                "${proposal.priority.name.lowercase()} priority",
            ).joinToString(" · "),
            TextVariant.Small,
        )
        if (who.isNotEmpty()) Txt(who, TextVariant.Small)
        Txt(proposal.reason, TextVariant.Small, color = FarmColors.chaff)
        when {
            item != null -> ItemStatusRow(item) { item.actionId?.let(viewModel::undo) }
            mode == AutomationMode.RECOMMEND -> Txt("Recommendation only: add it from the To-Do tab, or change the automation in Settings.", TextVariant.Small, color = FarmColors.straw)
            else -> ActionButton("Create task", Icons.Outlined.AddCircleOutline, busy) { run { viewModel.createProposal(message.id, proposal) } }
        }
        if (created && proposal.followUps.isNotEmpty()) {
            Column(Modifier.padding(top = Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                val first = proposal.title.substringBefore(" – ").lowercase()
                val next = proposal.followUps.joinToString(" and ") { it.title.substringBefore(" – ").lowercase() }
                Txt("After $first, I recommend $next.", TextVariant.Small, color = FarmColors.chaff)
                if (pendingFollowUps.isNotEmpty() && mode != AutomationMode.RECOMMEND) {
                    ActionButton("Create follow-up tasks", Icons.Outlined.PlaylistAdd, busy, quiet = true) {
                        run { for (followUp in pendingFollowUps) viewModel.createProposal(message.id, followUp) }
                    }
                }
                for (followUp in proposal.followUps) {
                    if (message.items[followUp.key] != null) ProposalCard(followUp, message, names, viewModel, nested = true)
                }
            }
        }
    }
}

@Composable
private fun ChangeCard(change: TaskChange, message: ChatMessage, names: Names, viewModel: CopilotViewModel) {
    val mode = viewModel.effectiveMode
    val item = message.items[change.key]
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val what = when (change.kind) {
        ChangeKind.CANCEL -> "Cancel task"
        ChangeKind.PRIORITY -> "Priority ${change.fromPriority.name.lowercase()} → ${change.toPriority?.name?.lowercase()}"
        ChangeKind.RESCHEDULE -> "Move ${shortDate(change.fromDate)} → ${change.toDate?.let(::shortDate)}"
    }
    val icon = when (change.kind) {
        ChangeKind.CANCEL -> Icons.Outlined.HighlightOff
        ChangeKind.PRIORITY -> Icons.Outlined.Flag
        ChangeKind.RESCHEDULE -> Icons.Outlined.EditCalendar
    }
    StripeCard(if (change.kind == ChangeKind.CANCEL) FarmColors.rust else FarmColors.water) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, tint = FarmColors.wheat, modifier = Modifier.size(16.dp))
            Txt(what, TextVariant.Small, color = FarmColors.wheat)
        }
        Txt(change.title, TextVariant.Subtitle)
        val parcel = names.parcel(change.parcelId)
        if (parcel != null && !change.title.contains(parcel)) Txt(parcel, TextVariant.Small)
        Txt(change.reason, TextVariant.Small, color = FarmColors.chaff)
        when {
            item != null -> ItemStatusRow(item) { item.actionId?.let(viewModel::undo) }
            mode == AutomationMode.RECOMMEND -> Txt("Recommendation only: change it in the To-Do tab.", TextVariant.Small, color = FarmColors.straw)
            else -> ActionButton("Apply", Icons.Outlined.Check, busy) {
                busy = true
                scope.launch {
                    viewModel.applyChange(message.id, change)
                    busy = false
                }
            }
        }
    }
}

@Composable
private fun AnswerView(message: ChatMessage, names: Names, viewModel: CopilotViewModel) {
    val answer = message.answer ?: return
    val actions by viewModel.state.collectAsState()
    val autoApplied = message.items.values.any { item -> item.state == ItemStatus.DONE && actions.actions.any { it.auto && it.id == item.actionId } }
    Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
        Txt(answer.direct, color = FarmColors.chaff)
        SectionList(Icons.Outlined.Lightbulb, "REASONING", answer.reasoning)
        SectionList(Icons.Outlined.WarningAmber, "RISKS", answer.risks, FarmColors.amber)
        SectionList(Icons.Outlined.SwapHoriz, "ALTERNATIVES", answer.alternatives)
        SectionList(Icons.Outlined.Euro, "ECONOMIC IMPACT", answer.economics, FarmColors.leaf)
        SectionList(Icons.Outlined.ArrowCircleRight, "NEXT STEPS", answer.nextSteps, FarmColors.wheat)
        SectionList(Icons.Outlined.Storage, "MISSING DATA", answer.dataGaps)
        if (autoApplied) Txt("Applied automatically. Every action is in the AI activity log in Settings.", TextVariant.Small, color = FarmColors.leaf)
        for (proposal in answer.proposals) ProposalCard(proposal, message, names, viewModel)
        for (change in answer.changes) ChangeCard(change, message, names, viewModel)
        Txt(
            "${CONFIDENCE.getValue(answer.confidence)} · " +
                if (message.source == AnswerSource.GEMINI) "Worded by Gemini from your farm data" else "Computed on your phone from your farm data",
            TextVariant.Small,
        )
        message.note?.let { Txt(it, TextVariant.Small, color = FarmColors.amber) }
    }
}

@Composable
private fun Insights(viewModel: CopilotViewModel, onAsk: (String) -> Unit) {
    val insights by viewModel.insights.collectAsState()
    val created = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { viewModel.loadInsights() }
    val items = insights
    if (items == null) {
        CircularProgressIndicator(color = FarmColors.wheat, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        return
    }
    if (items.isEmpty()) {
        Txt("Nothing needs your attention right now.", TextVariant.Small)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Txt("COPILOT NOTICED", TextVariant.Small)
        for (insight in items.take(6)) InsightCard(insight, viewModel, created[insight.key] == true, onAsk) {
            scope.launch { if (viewModel.createFromInsight(it)) created[insight.key] = true }
        }
    }
}

@Composable
private fun InsightCard(insight: CopilotInsight, viewModel: CopilotViewModel, created: Boolean, onAsk: (String) -> Unit, onCreate: (TaskProposal) -> Unit) {
    val color = SEVERITY_COLOR.getValue(insight.severity)
    StripeCard(color, FarmColors.furrow) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(INSIGHT_ICON[insight.kind] ?: Icons.Outlined.Bolt, null, tint = color, modifier = Modifier.size(18.dp))
            Txt(insight.message, TextVariant.Small, color = FarmColors.chaff, modifier = Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            insight.ask?.let { ask -> ActionButton("Ask", Icons.Outlined.QuestionAnswer, quiet = true) { onAsk(ask) } }
            val proposal = insight.proposal
            if (proposal != null && viewModel.effectiveMode != AutomationMode.RECOMMEND) {
                if (created) {
                    Txt("Task created", TextVariant.Small, color = FarmColors.leaf, modifier = Modifier.align(Alignment.CenterVertically))
                } else {
                    ActionButton("Create task", Icons.Outlined.AddCircleOutline, quiet = true) { onCreate(proposal) }
                }
            }
        }
    }
}

