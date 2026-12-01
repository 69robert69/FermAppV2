package com.fermapp.api.realtime

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.common.error.ApiException
import com.fermapp.api.realtime.TelemetryIngestor.DeviceIdentity
import com.fermapp.api.security.JwtService
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.TextWebSocketHandler

/**
 * A socket.io v4 server (Engine.IO protocol 4, Socket.IO protocol 5) over the WebSocket
 * transport, on the same port as the API, so the app's `socket.io-client` connects
 * unchanged with `transports: ['websocket']`.
 *
 * - Namespace `/`: the CONNECT packet carries `{ token }`; a valid access token joins
 *   the farm and user rooms, otherwise the client gets `connect_error` "UNAUTHORIZED".
 * - Namespace `/iot`: sensors authenticate with `{ deviceKey }` and send
 *   `telemetry` events; the acknowledgement is `{ ok, accepted }` or `{ ok: false, error }`.
 */
@Component
class SocketIoHandler(
    private val mapper: ObjectMapper,
    private val jwtService: JwtService,
    private val hub: RealtimeHub,
    private val telemetry: TelemetryIngestor,
) : TextWebSocketHandler() {

    private class Connection(
        val session: WebSocketSession,
        val sid: String,
        val namespaces: MutableMap<String, Any>,
        val heartbeat: ScheduledFuture<*>,
    ) {
        @Volatile
        var lastPong: Long = System.currentTimeMillis()
    }

    /** A parsed Socket.IO packet: type, namespace, optional acknowledgement id and JSON data. */
    private class Packet(val type: Char, val namespace: String, val ackId: Long?, val data: JsonNode?)

    private val connections = ConcurrentHashMap<String, Connection>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory())

    override fun afterConnectionEstablished(raw: WebSocketSession) {
        val session = ConcurrentWebSocketSessionDecorator(raw, 10_000, 512 * 1024)
        val sid = newSid()
        val heartbeat = scheduler.scheduleAtFixedRate({ ping(raw.id) }, PING_INTERVAL_MS, PING_INTERVAL_MS, TimeUnit.MILLISECONDS)
        connections[raw.id] = Connection(session, sid, ConcurrentHashMap(), heartbeat)
        val open = mapper.writeValueAsString(
            mapOf(
                "sid" to sid,
                "upgrades" to emptyArray<String>(),
                "pingInterval" to PING_INTERVAL_MS,
                "pingTimeout" to PING_TIMEOUT_MS,
                "maxPayload" to MAX_PAYLOAD,
            ),
        )
        session.sendMessage(TextMessage("0$open"))
    }

    private fun ping(id: String) {
        val connection = connections[id] ?: return
        try {
            if (System.currentTimeMillis() - connection.lastPong > PING_INTERVAL_MS + PING_TIMEOUT_MS) {
                connection.session.close(CloseStatus.GOING_AWAY)
                return
            }
            connection.session.sendMessage(TextMessage("2"))
        } catch (error: IOException) {
            log.debug("Ping failed: {}", error.message)
        } catch (error: IllegalStateException) {
            log.debug("Ping failed: {}", error.message)
        }
    }

    override fun handleTextMessage(raw: WebSocketSession, message: TextMessage) {
        val connection = connections[raw.id]
        val text = message.payload
        if (connection == null || text.isEmpty()) {
            return
        }
        when (text[0]) {
            '3' -> connection.lastPong = System.currentTimeMillis()
            '1' -> raw.close(CloseStatus.NORMAL)
            '4' -> handleSocketPacket(connection, text.substring(1))
            else -> {
                // Engine.IO upgrade and noop packets need no answer on a pure WebSocket transport.
            }
        }
    }

    private fun parse(text: String): Packet {
        val type = text[0]
        var index = 1
        var namespace = "/"
        if (index < text.length && text[index] == '/') {
            val comma = text.indexOf(',', index)
            namespace = if (comma < 0) text.substring(index) else text.substring(index, comma)
            index = if (comma < 0) text.length else comma + 1
        }
        val ackStart = index
        while (index < text.length && Character.isDigit(text[index])) {
            index++
        }
        val ackId = if (index > ackStart) text.substring(ackStart, index).toLong() else null
        val data = if (index < text.length) mapper.readTree(text.substring(index)) else null
        return Packet(type, namespace, ackId, data)
    }

    private fun prefix(namespace: String): String = if (namespace == "/") "" else "$namespace,"

    private fun send(connection: Connection, packet: String) {
        try {
            connection.session.sendMessage(TextMessage(packet))
        } catch (error: IOException) {
            log.debug("Socket send failed: {}", error.message)
        } catch (error: IllegalStateException) {
            log.debug("Socket send failed: {}", error.message)
        }
    }

    private fun connectError(connection: Connection, namespace: String, reason: String) {
        send(connection, "44" + prefix(namespace) + mapper.writeValueAsString(mapOf("message" to reason)))
    }

    private fun handleSocketPacket(connection: Connection, text: String) {
        if (text.isEmpty()) {
            return
        }
        val packet = parse(text)
        when (packet.type) {
            '0' -> connect(connection, packet)
            '1' -> connection.namespaces.remove(packet.namespace)
            '2' -> event(connection, packet)
            else -> {
                // Acknowledgements from the client and binary packets are not used by the app.
            }
        }
    }

    private fun connect(connection: Connection, packet: Packet) {
        val auth = packet.data ?: mapper.createObjectNode()
        when (packet.namespace) {
            "/" -> {
                try {
                    val context = jwtService.verify(auth.path("token").asText(""))
                    hub.join(connection.session, RealtimeHub.farmRoom(context.farmId))
                    hub.join(connection.session, RealtimeHub.userRoom(context.userId))
                    connection.namespaces["/"] = context
                } catch (error: ApiException) {
                    connectError(connection, "/", "UNAUTHORIZED")
                    return
                }
            }
            IOT -> {
                val device = try {
                    telemetry.authenticate(auth.path("deviceKey").asText(""))
                } catch (error: RuntimeException) {
                    null
                }
                if (device == null) {
                    connectError(connection, IOT, "UNAUTHORIZED")
                    return
                }
                connection.namespaces[IOT] = device
            }
            else -> {
                connectError(connection, packet.namespace, "Invalid namespace")
                return
            }
        }
        send(connection, "40" + prefix(packet.namespace) + mapper.writeValueAsString(mapOf("sid" to newSid())))
    }

    private fun event(connection: Connection, packet: Packet) {
        if (packet.namespace != IOT) {
            return
        }
        val device = connection.namespaces[IOT] as? DeviceIdentity ?: return
        val data = packet.data
        if (data == null || !data.isArray || data.path(0).asText() != "telemetry") {
            return
        }
        val payload = if (data.size() > 1) data.get(1) else null
        val result: Map<String, Any> = try {
            val accepted = telemetry.ingest(device, payload)
            if (accepted.isPresent) {
                mapOf("ok" to true, "accepted" to accepted.asInt)
            } else {
                mapOf("ok" to false, "error" to "INVALID_PAYLOAD")
            }
        } catch (error: RuntimeException) {
            log.error("WebSocket telemetry failed", error)
            mapOf("ok" to false, "error" to "INGEST_FAILED")
        }
        if (packet.ackId != null) {
            val args = mapper.createArrayNode()
            args.add(mapper.valueToTree<JsonNode>(result))
            send(connection, "43" + prefix(IOT) + packet.ackId + mapper.writeValueAsString(args))
        }
    }

    override fun afterConnectionClosed(raw: WebSocketSession, status: CloseStatus) {
        val connection = connections.remove(raw.id) ?: return
        connection.heartbeat.cancel(false)
        hub.leaveAll(connection.session)
    }

    override fun handleTransportError(raw: WebSocketSession, exception: Throwable) {
        log.debug("Socket transport error: {}", exception.message)
    }

    fun shutdown() {
        scheduler.shutdownNow()
        hub.shutdown()
    }

    private companion object {
        val log = LoggerFactory.getLogger(SocketIoHandler::class.java)
        const val PING_INTERVAL_MS = 25_000L
        const val PING_TIMEOUT_MS = 20_000L
        const val MAX_PAYLOAD = 1_000_000
        const val IOT = "/iot"

        fun newSid(): String = UUID.randomUUID().toString().replace("-", "")
    }
}
