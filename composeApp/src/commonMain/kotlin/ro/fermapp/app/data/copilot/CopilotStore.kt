package ro.fermapp.app.data.copilot

import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.serialization.Serializable
import ro.fermapp.app.data.Prefs
import ro.fermapp.domain.copilot.CopilotAnswer
import ro.fermapp.domain.copilot.CopilotMemory
import ro.fermapp.domain.copilot.EMPTY_MEMORY

/** "AI Task Automation" in Settings. */
@Serializable
enum class AutomationMode(val label: String, val hint: String) {
    RECOMMEND("Recommendation only", "The copilot suggests tasks; you create them yourself in To-Do."),
    ASK("Ask before creating", "Each suggested task or change waits for your approval."),
    AUTO("Fully automatic", "The copilot creates, moves and reprioritizes tasks itself. Every action is logged and can be undone."),
}

@Serializable
enum class ItemStatus { DONE, UNDONE, FAILED }

/** What happened to a suggested task or change shown in the chat. */
@Serializable
data class ItemState(
    val state: ItemStatus,
    val actionId: String? = null,
    /** The created task, for follow-up planning. */
    val taskId: String? = null,
    val error: String? = null,
)

@Serializable
enum class ChatRole { USER, ASSISTANT }

/** Where the wording came from: computed on the phone, or phrased by Gemini over the same data. */
@Serializable
enum class AnswerSource { LOCAL, GEMINI }

@Serializable
data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val at: String,
    val text: String? = null,
    val answer: CopilotAnswer? = null,
    val source: AnswerSource? = null,
    val note: String? = null,
    /** Keyed by proposal or change key. */
    val items: Map<String, ItemState> = emptyMap(),
)

@Serializable
enum class ActionKind { CREATE, RESCHEDULE, PRIORITY, CANCEL }

/** The fields of a task the copilot changed, to restore it on undo. */
@Serializable
data class TaskFields(
    val type: String? = null,
    val title: String? = null,
    val description: String? = null,
    val priority: String? = null,
    val dueDate: String? = null,
    val parcelId: String? = null,
    val assigneeId: String? = null,
)

/** A record of what the copilot changed, so every action can be traced and undone. */
@Serializable
data class CopilotAction(
    val id: String,
    val at: String,
    val kind: ActionKind,
    val taskId: String,
    val title: String,
    val parcelId: String?,
    /** Applied without asking, in fully automatic mode. */
    val auto: Boolean,
    /** The task as it was before the change, to restore it. */
    val before: TaskFields?,
    val summary: String,
    val undoneAt: String? = null,
)

@Serializable
data class CopilotState(
    val mode: AutomationMode = AutomationMode.ASK,
    val messages: List<ChatMessage> = emptyList(),
    val memory: CopilotMemory = EMPTY_MEMORY,
    val actions: List<CopilotAction> = emptyList(),
)

/** The copilot's chat, memory, automation mode and action log, kept on the phone. */
object CopilotStore {
    private const val MAX_MESSAGES = 40
    private const val MAX_ACTIONS = 200

    val store = Prefs("copilot", CopilotState.serializer(), CopilotState())
    val state get() = store.value

    fun setMode(mode: AutomationMode) = store.update { it.copy(mode = mode) }

    fun push(message: ChatMessage) = store.update { it.copy(messages = (it.messages + message).takeLast(MAX_MESSAGES)) }

    fun setItem(messageId: String, key: String, item: ItemState) = store.update { state ->
        state.copy(messages = state.messages.map { if (it.id == messageId) it.copy(items = it.items + (key to item)) else it })
    }

    fun setMemory(memory: CopilotMemory) = store.update { it.copy(memory = memory) }

    fun log(action: CopilotAction) = store.update { it.copy(actions = (listOf(action) + it.actions).take(MAX_ACTIONS)) }

    /** After undoing a cancellation the task is created again under a new id. */
    fun markUndone(actionId: String, restoredTaskId: String? = null) = store.update { state ->
        state.copy(
            actions = state.actions.map {
                if (it.id == actionId) it.copy(undoneAt = nowIso(), taskId = restoredTaskId ?: it.taskId) else it
            },
            messages = state.messages.map { message ->
                message.copy(items = message.items.mapValues { (_, item) -> if (item.actionId == actionId) item.copy(state = ItemStatus.UNDONE) else item })
            },
        )
    }

    fun clear() = store.update { it.copy(messages = emptyList(), memory = EMPTY_MEMORY) }
}

fun nowIso(): String = Clock.System.now().toString()

fun newId(): String = Clock.System.now().toEpochMilliseconds().toString(36) + "-" + Random.nextInt(0, 36 * 36 * 36 * 36).toString(36)
