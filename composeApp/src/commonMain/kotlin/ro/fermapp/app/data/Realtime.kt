package ro.fermapp.app.data

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import ro.fermapp.app.platform.apiOrigin
import ro.fermapp.app.presentation.components.WORK_TYPES

/**
 * Live updates from the server: a small Socket.IO client on the
 * Engine.IO 4 WebSocket transport that SocketIoHandler serves at /socket.io/. Events refresh the
 * screens that show the changed data, move machines on the map and announce finished runs.
 */
object Realtime {
    /** Which cached keys refresh on each event; a key also covers the keys below it. */
    private val INVALIDATIONS = mapOf(
        "work:updated" to listOf("work", "dashboard", "intelligence", "map-overview", "economics"),
        "irrigation:updated" to listOf("irrigation", "dashboard", "intelligence", "map-overview"),
        "task:updated" to listOf("tasks", "dashboard", "intelligence", "map-overview"),
        "alert:new" to listOf("alerts", "dashboard", "intelligence"),
        "notification:new" to listOf("notifications"),
        "parcel:updated" to listOf("intelligence", "parcels", "map-overview", "economics"),
    )
    private const val RETRY_MS = 5_000L

    // The query cache is not thread-safe: like the screens, the client works on the main thread.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var connection: Job? = null
    private val announced = mutableSetOf<String>()

    private val client by lazy { Api.http.config { install(WebSockets) } }

    /** Connects while a farm is signed in and disconnects on sign-out or farm change. */
    fun start() {
        scope.launch {
            Auth.flow.map { it.farmId }.distinctUntilChanged().collect { farmId ->
                connection?.cancel()
                connection = if (farmId == null) null else scope.launch { keepConnected() }
            }
        }
    }

    private suspend fun keepConnected() {
        while (true) {
            runCatching { session() }
            delay(RETRY_MS)
        }
    }

    private fun socketUrl(): String {
        val origin = apiOrigin.trimEnd('/')
        val ws = when {
            origin.startsWith("https://") -> "wss://" + origin.removePrefix("https://")
            origin.startsWith("http://") -> "ws://" + origin.removePrefix("http://")
            else -> origin
        }
        return "$ws/socket.io/?EIO=4&transport=websocket"
    }

    private suspend fun session() {
        client.webSocket(socketUrl()) {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val text = frame.readText()
                when (text.firstOrNull()) {
                    // Open: join the default namespace with the access token.
                    '0' -> send("40" + buildJsonObject { put("token", Auth.current.session?.accessToken ?: "") })
                    // The server pings; the client answers.
                    '2' -> send("3")
                    '1' -> return@webSocket
                    '4' -> when (text.getOrNull(1)) {
                        '2' -> runCatching { event(AppJson.parseToJsonElement(text.substring(2)).let { it as JsonArray }) }
                        // connect_error: renew the token once, then the next attempt reconnects.
                        '4' -> {
                            Api.refreshAccessToken()
                            return@webSocket
                        }
                    }
                }
            }
        }
    }

    private suspend fun event(packet: JsonArray) {
        val name = packet.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return
        val data = packet.getOrNull(1)
        when (name) {
            "work:updated" -> data?.let { announce(it) { run -> "${WORK_TYPES[run.str("type")] ?: "The operation"} of parcel ${run.parcelName()} has been completed." } }
            "irrigation:updated" -> data?.let { announce(it) { run -> "Irrigation on parcel ${run.parcelName()} has completed." } }
            "machine:location" -> data?.let { placeMachine(it.jsonObject) }
        }
        INVALIDATIONS[name]?.let { Queries.invalidate(*it.toTypedArray()) }
    }

    /** The server can announce the same completion twice; each run is announced once. */
    private fun announce(data: JsonElement, message: (JsonObject) -> String) {
        val run = data as? JsonObject ?: return
        if (run.str("status") != "COMPLETED") return
        val id = run.str("id") ?: return
        if (!announced.add(id)) return
        Toast.show(message(run))
    }

    /** Updates the machine position on the map without reloading all parcels. */
    private fun placeMachine(data: JsonObject) {
        val workId = data.str("workId") ?: return
        val position = runCatching { AppJson.decodeFromJsonElement<MachinePosition>(data) }.getOrNull() ?: return
        Queries.update<List<MapParcelInfo>>("map-overview") { items ->
            items.map { item -> item.copy(work = item.work.map { work -> if (work.id == workId) work.copy(lastLocation = position) else work }) }
        }
    }

    private fun JsonObject.str(key: String) = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.parcelName() = (this["parcel"] as? JsonObject)?.str("name") ?: ""
}
