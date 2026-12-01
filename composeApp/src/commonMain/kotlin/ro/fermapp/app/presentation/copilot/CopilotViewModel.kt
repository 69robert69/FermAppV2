package ro.fermapp.app.presentation.copilot

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.fermapp.app.data.Auth
import ro.fermapp.app.data.Sync
import ro.fermapp.app.data.Toast
import ro.fermapp.app.data.canPlan
import ro.fermapp.app.data.copilot.AnswerSource
import ro.fermapp.app.data.copilot.AutomationMode
import ro.fermapp.app.data.copilot.ChatMessage
import ro.fermapp.app.data.copilot.ChatRole
import ro.fermapp.app.data.copilot.CopilotAction
import ro.fermapp.app.data.copilot.CopilotRepository
import ro.fermapp.app.data.copilot.CopilotState
import ro.fermapp.app.data.copilot.CopilotStore
import ro.fermapp.app.data.copilot.Gemini
import ro.fermapp.app.data.copilot.GeminiQuotaException
import ro.fermapp.app.data.copilot.ItemState
import ro.fermapp.app.data.copilot.ItemStatus
import ro.fermapp.app.data.copilot.newId
import ro.fermapp.app.data.copilot.nowIso
import ro.fermapp.app.data.errorMessage
import ro.fermapp.domain.copilot.CopilotInsight
import ro.fermapp.domain.copilot.TaskChange
import ro.fermapp.domain.copilot.TaskProposal
import ro.fermapp.domain.copilot.askCopilot
import ro.fermapp.domain.copilot.farmInsights

/** The copilot chat: asks, creates, changes and undoes, all logged. */
class CopilotViewModel(
    private val repository: CopilotRepository,
    private val store: CopilotStore,
) : ViewModel() {
    val state: StateFlow<CopilotState> = store.store.flow

    private val thinkingState = MutableStateFlow(false)
    val thinking: StateFlow<Boolean> = thinkingState.asStateFlow()

    private val insightsState = MutableStateFlow<List<CopilotInsight>?>(null)
    /** What the copilot noticed without being asked; null while it is reading the farm. */
    val insights: StateFlow<List<CopilotInsight>?> = insightsState.asStateFlow()

    /** Operators cannot create or change tasks, so for them the copilot only recommends. */
    val effectiveMode: AutomationMode
        get() = if (canPlan(Auth.current.session?.role)) store.state.mode else AutomationMode.RECOMMEND

    val canPlan: Boolean get() = canPlan(Auth.current.session?.role)

    fun loadInsights() {
        viewModelScope.launch {
            insightsState.value = runCatching { farmInsights(repository.buildSnapshot()) }.getOrDefault(emptyList())
        }
    }

    fun clear() = store.clear()

    suspend fun createProposal(messageId: String, proposal: TaskProposal, auto: Boolean = false): CopilotAction? = try {
        val action = repository.createTaskFromProposal(proposal, auto)
        store.log(action)
        store.setItem(messageId, proposal.key, ItemState(ItemStatus.DONE, action.id, action.taskId))
        action
    } catch (error: Throwable) {
        store.setItem(messageId, proposal.key, ItemState(ItemStatus.FAILED, error = errorMessage(error)))
        null
    }

    suspend fun applyChange(messageId: String, change: TaskChange, auto: Boolean = false): CopilotAction? = try {
        val action = repository.applyTaskChange(change, auto)
        store.log(action)
        store.setItem(messageId, change.key, ItemState(ItemStatus.DONE, action.id))
        action
    } catch (error: Throwable) {
        store.setItem(messageId, change.key, ItemState(ItemStatus.FAILED, error = errorMessage(error)))
        null
    }

    /** Creates a task straight from an insight card. */
    suspend fun createFromInsight(proposal: TaskProposal): Boolean = runCatching {
        store.log(repository.createTaskFromProposal(proposal, false))
    }.isSuccess

    fun undo(actionId: String) {
        val action = store.state.actions.firstOrNull { it.id == actionId } ?: return
        viewModelScope.launch { runCatching { undoAction(action) }.onFailure { Toast.show("The action was not undone: ${errorMessage(it)}") } }
    }

    /** Answers from the farm data; Gemini only rewords it when configured and online. */
    fun ask(text: String) {
        val question = text.trim()
        if (question.isEmpty() || thinkingState.value) return
        thinkingState.value = true
        viewModelScope.launch {
            try {
                askQuestion(question)
            } finally {
                thinkingState.value = false
            }
        }
    }

    private suspend fun askQuestion(question: String) {
        val history = store.state.messages
        store.push(ChatMessage(newId(), ChatRole.USER, nowIso(), text = question))
        val id = newId()
        try {
            val snapshot = repository.buildSnapshot()
            val turn = askCopilot(question, snapshot, store.state.memory)
            var answer = turn.answer
            var source = AnswerSource.LOCAL
            var note: String? = null
            if (Gemini.configured && Sync.flow.value.online) {
                try {
                    answer = Gemini.phrase(question, snapshot, turn.answer, history)
                    source = AnswerSource.GEMINI
                } catch (error: Throwable) {
                    if (error is GeminiQuotaException) note = "The free Gemini quota is used up for now; this answer was computed on the phone."
                }
            }
            store.setMemory(turn.memory)
            store.push(ChatMessage(id, ChatRole.ASSISTANT, nowIso(), answer = answer, source = source, note = note))

            val mode = effectiveMode
            if (answer.execute && answer.proposals.isNotEmpty()) {
                // "Add them to To-Do": the request is the approval, so the tasks are created now (logged and reversible).
                if (mode == AutomationMode.RECOMMEND) {
                    val text = if (canPlan) {
                        "AI Task Automation is set to “Recommendation only”, so I did not create the tasks. Change it in Settings, or add them from the To-Do tab."
                    } else {
                        "Only managers and agronomists can create tasks; ask one of them to add these."
                    }
                    store.push(ChatMessage(newId(), ChatRole.ASSISTANT, nowIso(), text = text))
                } else {
                    for (proposal in answer.proposals) createProposal(id, proposal)
                }
            } else if (mode == AutomationMode.AUTO) {
                // Fully automatic: create the suggested tasks and apply the changes right away. Each one is logged and reversible.
                for (proposal in answer.proposals) createProposal(id, proposal, auto = true)
                for (change in answer.changes) applyChange(id, change, auto = true)
            }
        } catch (error: Throwable) {
            store.push(ChatMessage(id, ChatRole.ASSISTANT, nowIso(), text = "I could not read the farm data: ${errorMessage(error)}"))
        }
    }

    companion object {
        /** Undoes an action from anywhere, for example the AI activity log in Settings. */
        suspend fun undoAction(action: CopilotAction) {
            val restored = CopilotRepository.undo(action)
            CopilotStore.markUndone(action.id, restored)
        }
    }
}
