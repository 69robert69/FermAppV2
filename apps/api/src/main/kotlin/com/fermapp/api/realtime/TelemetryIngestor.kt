package com.fermapp.api.realtime

import com.fasterxml.jackson.databind.JsonNode
import java.util.OptionalInt
import java.util.UUID

/** The IoT entry point the WebSocket namespace /iot uses; implemented by the IoT service. */
interface TelemetryIngestor {

    /** Authenticates a device key; returns the device id, or null for an unknown key. */
    fun authenticate(deviceKey: String?): DeviceIdentity?

    /**
     * Validates and stores a telemetry payload.
     *
     * @return the number of accepted readings, or empty when the payload is invalid
     */
    fun ingest(device: DeviceIdentity, payload: JsonNode?): OptionalInt

    @JvmRecord
    data class DeviceIdentity(val id: UUID, val farmId: UUID)
}
