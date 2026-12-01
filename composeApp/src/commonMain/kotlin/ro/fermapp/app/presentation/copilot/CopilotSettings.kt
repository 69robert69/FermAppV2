package ro.fermapp.app.presentation.copilot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.fermapp.app.data.Toast
import ro.fermapp.app.data.canPlan
import ro.fermapp.app.data.copilot.ActionKind
import ro.fermapp.app.data.copilot.AutomationMode
import ro.fermapp.app.data.copilot.CopilotStore
import ro.fermapp.app.data.errorMessage
import ro.fermapp.app.data.rememberAuth
import ro.fermapp.app.presentation.theme.FarmColors
import ro.fermapp.app.presentation.theme.Space
import ro.fermapp.app.presentation.components.Panel
import ro.fermapp.app.presentation.components.Section
import ro.fermapp.app.presentation.components.TextVariant
import ro.fermapp.app.presentation.components.Txt
import ro.fermapp.app.presentation.components.clock
import ro.fermapp.app.presentation.components.shortDate

private val ACTION_LABELS = mapOf(
    ActionKind.CREATE to "Created",
    ActionKind.RESCHEDULE to "Rescheduled",
    ActionKind.PRIORITY to "Reprioritized",
    ActionKind.CANCEL to "Cancelled",
)

/** "AI Task Automation" in Settings: how far the copilot may go, and the log of what it did. */
@Composable
fun AiAutomationSection() {
    val auth = rememberAuth()
    val state by CopilotStore.store.flow.collectAsState()
    var showLog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Section("AI Task Automation") {
        Panel {
            if (canPlan(auth.session?.role)) {
                for (option in AutomationMode.entries) {
                    val selected = state.mode == option
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { CopilotStore.setMode(option) }.padding(vertical = Space.xs),
                        horizontalArrangement = Arrangement.spacedBy(Space.md),
                    ) {
                        Txt(if (selected) "◉" else "○", color = if (selected) FarmColors.wheat else FarmColors.straw)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Txt(option.label, TextVariant.Subtitle, color = if (selected) FarmColors.wheat else FarmColors.chaff)
                            Txt(option.hint, TextVariant.Small)
                        }
                    }
                }
            } else {
                Txt("Operators receive recommendations only: managers and agronomists approve AI tasks.", TextVariant.Small)
            }
            OutlinedButton(onClick = { showLog = !showLog }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showLog) "Hide AI activity" else "AI activity (${state.actions.size})")
            }
            if (showLog) {
                if (state.actions.isEmpty()) {
                    Txt("The copilot has not created or changed any task yet.", TextVariant.Small)
                } else {
                    for (action in state.actions.take(30)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            Column(Modifier.weight(1f)) {
                                Txt("${ACTION_LABELS.getValue(action.kind)}: ${action.title}", TextVariant.Small, color = if (action.undoneAt != null) FarmColors.straw else FarmColors.chaff)
                                Txt(
                                    listOfNotNull(
                                        "${shortDate(action.at)} ${clock(action.at)}",
                                        action.summary,
                                        if (action.auto) "automatic" else "approved",
                                        if (action.undoneAt != null) "undone" else null,
                                    ).joinToString(" · "),
                                    TextVariant.Small,
                                )
                            }
                            if (action.undoneAt == null) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { CopilotViewModel.undoAction(action) }.onFailure { Toast.show("Undo failed: ${errorMessage(it)}") }
                                    }
                                }) { Text("Undo") }
                            }
                        }
                    }
                }
            }
        }
    }
}

