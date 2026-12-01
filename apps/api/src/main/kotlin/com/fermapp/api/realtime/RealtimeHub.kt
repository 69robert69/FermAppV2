package com.fermapp.api.realtime

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.config.AppProperties
import jakarta.annotation.PostConstruct
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.redis.connection.MessageListener
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.listener.ChannelTopic
import org.springframework.data.redis.listener.RedisMessageListenerContainer
import org.springframework.stereotype.Component
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession

/**
 * Rooms of connected app clients (`farm:<id>`, `user:<id>`) and event delivery.
 * With Redis, every emit goes through a pub/sub channel so clients connected to other
 * instances receive it too, as the socket.io Redis adapter did.
 */
@Component
class RealtimeHub(
    private val mapper: ObjectMapper,
    private val properties: AppProperties,
    private val redisTemplate: ObjectProvider<StringRedisTemplate>,
    private val redisFactory: ObjectProvider<RedisConnectionFactory>,
) {

    private val rooms = ConcurrentHashMap<String, MutableSet<WebSocketSession>>()
    private var redis: StringRedisTemplate? = null
    private var container: RedisMessageListenerContainer? = null

    @PostConstruct
    fun startRelay() {
        if (!properties.hasRedis()) {
            return
        }
        try {
            redis = redisTemplate.getIfAvailable()
            val factory = redisFactory.getIfAvailable()
            if (redis == null || factory == null) {
                return
            }
            val listener = RedisMessageListenerContainer()
            container = listener
            listener.setConnectionFactory(factory)
            listener.addMessageListener(MessageListener { message, _ ->
                try {
                    val envelope = mapper.readTree(message.body)
                    deliver(envelope.path("room").asText(), envelope.path("event").asText(), envelope.get("payload"))
                } catch (error: IOException) {
                    log.warn("Invalid realtime relay message: {}", error.message)
                }
            }, ChannelTopic(CHANNEL))
            listener.afterPropertiesSet()
            listener.start()
        } catch (error: RuntimeException) {
            log.warn("Realtime relay over Redis unavailable: {}", error.message)
            redis = null
        }
    }

    fun join(session: WebSocketSession, room: String) {
        rooms.computeIfAbsent(room) { ConcurrentHashMap.newKeySet() }.add(session)
    }

    fun leaveAll(session: WebSocketSession) {
        rooms.values.forEach { it.remove(session) }
        rooms.entries.removeIf { it.value.isEmpty() }
    }

    fun emitToFarm(farmId: UUID?, event: RealtimeEvent, payload: Any?) {
        emit(farmRoom(farmId), event, payload)
    }

    fun emitToUser(userId: UUID?, event: RealtimeEvent, payload: Any?) {
        emit(userRoom(userId), event, payload)
    }

    private fun emit(room: String, event: RealtimeEvent, payload: Any?) {
        try {
            val body: JsonNode? = mapper.valueToTree(payload)
            val relay = redis
            if (relay != null) {
                try {
                    // java.util.Map.of rejects a null payload, as before: such an emit is only logged.
                    val envelope = mapper.writeValueAsString(java.util.Map.of("room", room, "event", event.wireName, "payload", body))
                    relay.convertAndSend(CHANNEL, envelope)
                    return
                } catch (error: RuntimeException) {
                    log.warn("Realtime relay failed, delivering locally: {}", error.message)
                }
            }
            deliver(room, event.wireName, body)
        } catch (error: IOException) {
            log.warn("Realtime emit failed: {}", error.message)
        } catch (error: RuntimeException) {
            log.warn("Realtime emit failed: {}", error.message)
        }
    }

    /** Sends a socket.io EVENT packet (`42["event",payload]`) to every client in the room. */
    @Throws(IOException::class)
    private fun deliver(room: String, event: String, payload: JsonNode?) {
        val members = rooms[room]
        if (members.isNullOrEmpty()) {
            return
        }
        val packet = mapper.createArrayNode()
        packet.add(event)
        packet.add(payload)
        val message = TextMessage("42" + mapper.writeValueAsString(packet))
        for (session in members) {
            if (!session.isOpen) {
                continue
            }
            try {
                session.sendMessage(message)
            } catch (error: IOException) {
                log.debug("Realtime send failed: {}", error.message)
            } catch (error: IllegalStateException) {
                log.debug("Realtime send failed: {}", error.message)
            }
        }
    }

    fun shutdown() {
        container?.stop()
        rooms.values.forEach { members ->
            members.forEach { session ->
                try {
                    session.close()
                } catch (ignored: IOException) {
                    // Closing anyway.
                }
            }
        }
        rooms.clear()
    }

    companion object {
        private val log = LoggerFactory.getLogger(RealtimeHub::class.java)
        private const val CHANNEL = "fermapp:realtime"

        @JvmStatic
        fun farmRoom(farmId: UUID?): String = "farm:$farmId"

        @JvmStatic
        fun userRoom(userId: UUID?): String = "user:$userId"
    }
}
