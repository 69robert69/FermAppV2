package com.fermapp.api

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.databind.node.TextNode
import com.fermapp.api.common.http.UpstreamHttp
import com.fermapp.api.common.http.UpstreamHttp.UpstreamRequest
import com.fermapp.api.integrations.ExpoPushClient
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.cos
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/**
 * The API contract, end to end: the whole application on a real PostgreSQL (Flyway migrations and
 * the demo farm), called through every route the way the phone does, writes included, with the
 * external services answered from generated fixtures. Every status, the main headers and every
 * body are compared with a snapshot. PDF reports are compared by their text and Excel reports by
 * their cells.
 *
 * Values that depend on when the test runs are normalised: generated ids and tokens become
 * placeholders, and times close to now become offsets from now. Some answers still depend on the
 * hour of the day, because the application reads the real clock: weather alerts say "in N hours"
 * and work windows start at the next suitable hour. The snapshot is therefore not committed: it is
 * a baseline recorded from the last commit and compared, within the same hour, with the working
 * tree. `scripts/api-contract-check.sh` does both steps. The test runs only with
 * `-Dapi.contract=true`.
 */
@EnabledIfSystemProperty(named = "api.contract", matches = "true")
@SpringBootTest(
    properties = [
        // Every setting is given here, so that apps/api/.env (read by application.yml) changes nothing.
        "DATABASE_URL=", "REDIS_URL=", "JDBC_DATABASE_URL=",
        "fermapp.environment=test",
        "fermapp.cors-origins=http://localhost:8081",
        "fermapp.redis-url=",
        "fermapp.jwt-access-secret=contract-test-secret-contract-test-secret",
        "fermapp.jwt-access-ttl-seconds=900",
        "fermapp.refresh-token-ttl-days=30",
        "fermapp.openweather-api-key=",
        "fermapp.sentinel-client-id=contract-client",
        "fermapp.sentinel-client-secret=contract-secret",
        "fermapp.sentinel-token-url=https://token.example/oauth",
        "fermapp.sentinel-api-url=https://sh.example",
        "fermapp.anthropic-api-key=",
        "fermapp.anthropic-model=claude-opus-5-5",
        "fermapp.mqtt-url=",
        "fermapp.mqtt-username=",
        "fermapp.mqtt-password=",
        "fermapp.expo-access-token=",
        "fermapp.upload-dir=target/contract-uploads",
        "fermapp.jobs-enabled=false",
        "fermapp.seed-demo-data=true",
        "fermapp.global-rate-limit-per-minute=600",
    ],
)
@AutoConfigureMockMvc
class ApiContractSnapshotTest {

    @Autowired
    private lateinit var mvc: MockMvc

    @Autowired
    private lateinit var mapper: ObjectMapper

    @MockitoBean
    private lateinit var upstream: UpstreamHttp

    @MockitoBean
    private lateinit var push: ExpoPushClient

    private val calls = linkedMapOf<String, Any?>()
    private val upstreamCalls = mutableListOf<Any?>()
    private var step = 0

    // ------------------------------------------------------------------ fixtures

    private fun openMeteoForecast(): ObjectNode {
        val today = LocalDate.now(ZONE)
        val offset = ZONE.rules.getOffset(Instant.now()).totalSeconds
        val root = mapper.createObjectNode()
        root.put("timezone", "Europe/Bucharest")
        root.put("utc_offset_seconds", offset)
        val hourly = root.putObject("hourly")
        val series = listOf(
            "temperature_2m", "relative_humidity_2m", "precipitation", "precipitation_probability",
            "wind_speed_10m", "shortwave_radiation", "evapotranspiration", "et0_fao_evapotranspiration", "weather_code",
        )
        val time = hourly.putArray("time")
        val values = series.associateWith { hourly.putArray(it) }
        for (h in 0 until 16 * 24) {
            val at = today.minusDays(1).atStartOfDay().plusHours(h.toLong())
            val hour = at.hour
            time.add(at.toString())
            values.getValue("temperature_2m").add(4 + hour * 0.75 + (h / 24) % 4)
            values.getValue("relative_humidity_2m").add(50 + (h * 7) % 45)
            values.getValue("precipitation").add(if (h % 29 == 0) 1.4 else if (h % 31 == 0) 0.3 else 0.0)
            if (h % 6 == 0) {
                values.getValue("precipitation_probability").addNull()
            } else {
                values.getValue("precipitation_probability").add((h * 13) % 90)
            }
            values.getValue("wind_speed_10m").add(4 + (h * 5) % 21)
            values.getValue("shortwave_radiation").add(if (hour < 7 || hour > 17) 0 else 120 + hour * 30)
            values.getValue("evapotranspiration").add(if (hour < 7 || hour > 17) 0.0 else 0.18)
            values.getValue("et0_fao_evapotranspiration").add(if (hour < 7 || hour > 17) 0.01 else 0.21)
            values.getValue("weather_code").add(if (h == 40) 95 else if (h == 70) 96 else h % 4)
        }
        root.set<JsonNode>("daily", daily(today.minusDays(1), today.plusDays(14)))
        return root
    }

    private fun daily(from: LocalDate, to: LocalDate): ObjectNode {
        val daily = mapper.createObjectNode()
        val time = daily.putArray("time")
        val series = listOf(
            "temperature_2m_max", "temperature_2m_min", "temperature_2m_mean", "precipitation_sum",
            "shortwave_radiation_sum", "et0_fao_evapotranspiration", "wind_speed_10m_max", "relative_humidity_2m_mean",
        )
        val values = series.associateWith { daily.putArray(it) }
        var day = from
        while (!day.isAfter(to)) {
            val n = (day.toEpochDay() % 97).toInt()
            val season = day.monthValue
            time.add(day.toString())
            val max = 6 + abs(7 - season) * -1.5 + 16 + n % 7
            values.getValue("temperature_2m_max").add(max)
            values.getValue("temperature_2m_min").add(max - 9 - n % 4)
            values.getValue("temperature_2m_mean").add(max - 5)
            values.getValue("precipitation_sum").add(if (n % 5 == 0) 6.5 else if (n % 3 == 0) 1.2 else 0.0)
            values.getValue("shortwave_radiation_sum").add(8 + n % 13)
            values.getValue("et0_fao_evapotranspiration").add(1.5 + (n % 9) * 0.4)
            values.getValue("wind_speed_10m_max").add(10 + n % 17)
            values.getValue("relative_humidity_2m_mean").add(55 + n % 30)
            day = day.plusDays(1)
        }
        return daily
    }

    private fun nasaPower(start: String, end: String): ObjectNode {
        val from = LocalDate.parse(start.substring(0, 4) + "-" + start.substring(4, 6) + "-" + start.substring(6, 8))
        val to = LocalDate.parse(end.substring(0, 4) + "-" + end.substring(4, 6) + "-" + end.substring(6, 8))
        val root = mapper.createObjectNode()
        val parameter = root.putObject("properties").putObject("parameter")
        val t2m = parameter.putObject("T2M")
        val max = parameter.putObject("T2M_MAX")
        val min = parameter.putObject("T2M_MIN")
        val rain = parameter.putObject("PRECTOTCORR")
        val sun = parameter.putObject("ALLSKY_SFC_SW_DWN")
        var day = from
        while (!day.isAfter(to)) {
            val key = day.toString().replace("-", "")
            val seasonal = 11 - 12 * cos((day.dayOfYear - 15) / 365.0 * 2 * Math.PI)
            val mean = Math.round(seasonal * 100) / 100.0
            t2m.put(key, mean)
            max.put(key, Math.round((mean + 6) * 100) / 100.0)
            min.put(key, Math.round((mean - 6) * 100) / 100.0)
            rain.put(key, if (day.dayOfMonth % 4 == 0) 6.2 else 0.4)
            if (day.dayOfMonth == 13) {
                sun.put(key, -999)
            } else {
                sun.put(key, 14.5)
            }
            day = day.plusDays(1)
        }
        return root
    }

    private fun answer(request: UpstreamRequest): JsonNode {
        val url = request.url
        upstreamCalls.add(linkedMapOf("service" to request.service, "method" to request.method, "url" to url))
        return when {
            url.contains("api.open-meteo.com/v1/forecast") -> openMeteoForecast()
            url.contains("archive-api.open-meteo.com") -> {
                val root = mapper.createObjectNode()
                root.set<JsonNode>("daily", daily(LocalDate.parse(query(url, "start_date")), LocalDate.parse(query(url, "end_date"))))
                root
            }
            url.contains("power.larc.nasa.gov") -> nasaPower(query(url, "start")!!, query(url, "end")!!)
            url.contains("rest.isric.org") -> mapper.readTree(SOILGRIDS)
            url.contains("token.example") -> mapper.readTree("{\"access_token\":\"sentinel-token\"}")
            url.contains("/api/v1/statistics") -> mapper.readTree(SENTINEL_STATS)
            else -> throw IllegalStateException("No fixture for $url")
        }
    }

    private fun stubUpstream() {
        `when`(upstream.fetchJson(anyValue())).thenAnswer { invocation -> answer(invocation.getArgument(0)) }
        `when`(upstream.fetchBytes(anyValue())).thenAnswer { invocation ->
            val request = invocation.getArgument<UpstreamRequest>(0)
            upstreamCalls.add(map("service", request.service, "method", request.method, "url", request.url))
            bytes(0x89, 'P'.code, 'N'.code, 'G'.code, 1, 2, 3)
        }
        `when`(push.send(anyValue(), any(), any(), any())).thenReturn(listOf())
    }

    // ------------------------------------------------------------------ calls

    private class Call(val status: Int, val body: JsonNode, val response: MockHttpServletResponse) {
        fun id(): String? = body.path("data").path("id").asText(null)
    }

    private fun call(label: String, request: MockHttpServletRequestBuilder, token: String?): Call {
        if (token != null) {
            request.header("Authorization", "Bearer $token")
        }
        val response = mvc.perform(request).andReturn().response
        val recorded = linkedMapOf<String, Any?>()
        recorded["status"] = response.status
        val type = response.contentType
        recorded["contentType"] = type
        for (header in listOf("Content-Disposition", "Idempotency-Replayed", "Retry-After")) {
            if (response.getHeader(header) != null) {
                recorded[header] = response.getHeader(header)
            }
        }
        val bytes = response.contentAsByteArray
        var body: JsonNode = JsonNodeFactory.instance.nullNode()
        if (bytes.isNotEmpty() && type != null && type.contains("json")) {
            body = mapper.readTree(bytes)
            recorded["body"] = body
        } else if (bytes.isNotEmpty()) {
            recorded["body"] = describeBinary(type, bytes)
        }
        calls[String.format("%03d %s", ++step, label)] = recorded
        return Call(response.status, body, response)
    }

    private fun describeBinary(type: String?, bytes: ByteArray): Any {
        if (type == null) {
            return "bytes:" + bytes.size
        }
        if (type.startsWith("application/pdf")) {
            Loader.loadPDF(bytes).use { document ->
                return linkedMapOf("pages" to document.numberOfPages, "text" to lines(PDFTextStripper().getText(document)))
            }
        }
        if (type.contains("spreadsheetml")) {
            val workbook = linkedMapOf<String, Any?>()
            val formatter = DataFormatter(Locale.ROOT)
            XSSFWorkbook(ByteArrayInputStream(bytes)).use { book ->
                for (sheet in book) {
                    workbook[sheet.sheetName] = sheet.map { row -> row.map { cell -> formatter.formatCellValue(cell) } }
                }
            }
            return workbook
        }
        if (type.contains("zip") || type.contains("kmz")) {
            val entries = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries.add(entry.name)
                }
            }
            return mapOf("zipEntries" to entries)
        }
        if (type.startsWith("text") || type.contains("xml") || type.contains("kml")) {
            return lines(String(bytes, StandardCharsets.UTF_8))
        }
        return type + ":" + bytes.size + " bytes"
    }

    private fun json(value: Any?): String = mapper.writeValueAsString(value)

    private fun body(request: MockHttpServletRequestBuilder, value: Any?): MockHttpServletRequestBuilder =
        request.contentType(MediaType.APPLICATION_JSON).content(json(value))

    // ------------------------------------------------------------------ scenario

    @Test
    fun `API contract matches the snapshot`() {
        stubUpstream()
        val year = LocalDate.now(ZONE).year

        call("GET /health", get("/health"), null)
        // The OpenAPI document lists every request and response field, with its type and constraints.
        call("GET /api/docs.json", get("/api/docs.json"), null)
        call("GET /api/v1/parcels without token", get("/api/v1/parcels"), null)
        call(
            "POST /auth/login wrong password",
            body(post("/api/v1/auth/login"), map("email", "demo@fermapp.local", "password", "wrong-password")), null,
        )
        call("POST /auth/login invalid body", body(post("/api/v1/auth/login"), map("email", "not-an-email")), null)
        val login = call(
            "POST /auth/login",
            body(post("/api/v1/auth/login"), map("email", " Demo@FermApp.local ", "password", "FermApp-demo-2026")), null,
        )
        var admin = login.body.path("data").path("accessToken").asText()
        val refresh = login.body.path("data").path("refreshToken").asText()
        call("GET /auth/me", get("/api/v1/auth/me"), admin)
        val refreshed = call("POST /auth/refresh", body(post("/api/v1/auth/refresh"), map("refreshToken", refresh)), null)
        call("POST /auth/refresh reused token", body(post("/api/v1/auth/refresh"), map("refreshToken", refresh)), null)
        admin = refreshed.body.path("data").path("accessToken").asText(admin)
        val adminRefresh = refreshed.body.path("data").path("refreshToken").asText()
        call("POST /auth/push-token invalid", body(post("/api/v1/auth/push-token"), map("token", "nope")), admin)
        call(
            "POST /auth/push-token",
            body(post("/api/v1/auth/push-token"), map("token", "ExponentPushToken[contract-device]", "platform", "android")), admin,
        )

        val registered = call(
            "POST /auth/register",
            body(
                post("/api/v1/auth/register"),
                map(
                    "email", "Second@Farm.example", "password", "Second-farm-2026", "fullName", " Second Owner ",
                    "farmName", "Second Farm", "county", "Prahova",
                ),
            ),
            null,
        )
        call(
            "POST /auth/register duplicate",
            body(
                post("/api/v1/auth/register"),
                map(
                    "email", "second@farm.example", "password", "Second-farm-2026", "fullName", "Second Owner",
                    "farmName", "Other", "county", null,
                ),
            ),
            null,
        )
        val secondOwner = registered.body.path("data").path("accessToken").asText()
        call("GET /parcels as second farm", get("/api/v1/parcels"), secondOwner)

        // Team: an operator and an agronomist in the demo farm.
        call("GET /team", get("/api/v1/team"), admin)
        val operatorMember = call(
            "POST /team operator",
            body(
                post("/api/v1/team"),
                map("email", "Operator@Demo.example", "fullName", "Ion Operator", "role", "OPERATOR", "password", "Operator-pass-2026"),
            ),
            admin,
        )
        call(
            "POST /team agronomist",
            body(
                post("/api/v1/team"),
                map("email", "agro@demo.example", "fullName", "Ana Agro", "role", "AGRONOMIST", "password", "Agronomist-pass-2026"),
            ),
            admin,
        )
        call(
            "POST /team existing user",
            body(post("/api/v1/team"), map("email", "second@farm.example", "fullName", "Second Owner", "role", "FARM_MANAGER")), admin,
        )
        val operatorId = operatorMember.body.path("data").path("userId").asText()
        val operator = call(
            "POST /auth/login operator",
            body(post("/api/v1/auth/login"), map("email", "operator@demo.example", "password", "Operator-pass-2026")), null,
        ).body.path("data").path("accessToken").asText()
        val agronomist = call(
            "POST /auth/login agronomist",
            body(post("/api/v1/auth/login"), map("email", "agro@demo.example", "password", "Agronomist-pass-2026")), null,
        ).body.path("data").path("accessToken").asText()
        val secondLogin = call(
            "POST /auth/login second owner",
            body(post("/api/v1/auth/login"), map("email", "second@farm.example", "password", "Second-farm-2026")), null,
        )
        var demoFarm: String? = null
        for (farm in secondLogin.body.path("data").path("farms")) {
            if (farm.path("name").asText() == "Demo Farm") {
                demoFarm = farm.path("id").asText()
            }
        }
        call(
            "POST /auth/switch-farm", body(post("/api/v1/auth/switch-farm"), map("farmId", demoFarm)),
            secondLogin.body.path("data").path("accessToken").asText(),
        )
        call(
            "POST /team as operator",
            body(post("/api/v1/team"), map("email", "x@y.example", "fullName", "Xx", "role", "OPERATOR", "password", "Something-long-1")),
            operator,
        )

        // Catalog and farm-wide reads.
        call("GET /crops", get("/api/v1/crops"), admin)
        call("GET /tasks/types", get("/api/v1/tasks/types"), admin)
        val parcels = call("GET /parcels", get("/api/v1/parcels"), admin)
        call("GET /parcels search", get("/api/v1/parcels").param("search", "lunca"), admin)
        val parcelIds = linkedMapOf<String, String>()
        for (parcel in parcels.body.path("data")) {
            parcelIds[parcel.path("code").asText()] = parcel.path("id").asText()
        }
        val north = parcelIds["NV-003"]
        val south = parcelIds["SD-001"]
        val lunca = parcelIds["LM-010"]

        // Soil and satellite first, so the later reads see them.
        call("POST /parcels/north/soil/refresh", post("/api/v1/parcels/$north/soil/refresh"), admin)
        call("GET /parcels/north/soil", get("/api/v1/parcels/$north/soil"), admin)
        call("GET /parcels/south/soil", get("/api/v1/parcels/$south/soil"), admin)
        call("POST /parcels/north/satellite/refresh", body(post("/api/v1/parcels/$north/satellite/refresh"), map("days", 90)), admin)
        call(
            "POST /parcels/north/satellite/refresh as operator", body(post("/api/v1/parcels/$north/satellite/refresh"), map()), operator,
        )
        call("GET /parcels/north/satellite", get("/api/v1/parcels/$north/satellite"), admin)
        call(
            "GET /parcels/north/satellite/compare",
            get("/api/v1/parcels/$north/satellite/compare").param("from", "2026-04-02").param("to", "2026-05-05"), admin,
        )
        call(
            "GET /parcels/north/satellite/compare missing date",
            get("/api/v1/parcels/$north/satellite/compare").param("from", "2026-04-01").param("to", "2026-05-05"), admin,
        )
        call(
            "GET /parcels/north/satellite/image",
            get("/api/v1/parcels/$north/satellite/image").param("date", "2026-04-20").param("index", "NDRE"), admin,
        )
        call("GET /parcels/north/ndvi", get("/api/v1/parcels/$north/ndvi"), admin)

        for ((name, id) in parcelIds) {
            val base = "/api/v1/parcels/$id"
            call("GET parcel $name", get(base), admin)
            call("GET parcel $name seasons", get("$base/seasons"), admin)
            call("GET parcel $name recommendations", get("$base/recommendations"), admin)
            call("GET parcel $name recommendations 2027", get("$base/recommendations").param("year", "2027"), admin)
            call("GET parcel $name climate", get("$base/climate").param("years", "3"), admin)
            call("GET parcel $name development", get("$base/development"), admin)
            call("GET parcel $name rotation options", get("$base/rotation/options"), admin)
            call("GET parcel $name rotation score", get("$base/rotation-score"), admin)
            call(
                "POST parcel $name rotation evaluate", body(post("$base/rotation/evaluate"), map("crop", "SUNFLOWER", "year", year + 1)),
                admin,
            )
            call("GET parcel $name intelligence", get("$base/intelligence"), admin)
            call("GET parcel $name economics", get("$base/economics"), admin)
            call("GET parcel $name costs summary", get("$base/costs/summary"), admin)
            call("GET parcel $name water", get("$base/water"), admin)
            call("GET parcel $name weather", get("$base/weather"), admin)
            call("GET parcel $name forecast 24h", get("$base/weather/forecast").param("range", "24h"), admin)
            call("GET parcel $name history 30d", get("$base/weather/history"), admin)
            call("GET parcel $name windows", get("$base/weather/windows"), admin)
            call("POST parcel $name alerts check", post("$base/alerts/check"), admin)
            call("GET parcel $name tasks", get("$base/tasks"), admin)
            call("GET parcel $name plan", get("$base/plan"), admin)
            call("GET parcel $name report", get("$base/report"), admin)
        }
        call("GET parcel north forecast 14d", get("/api/v1/parcels/$north/weather/forecast").param("range", "14d"), admin)
        call("GET parcel north history 12m", get("/api/v1/parcels/$north/weather/history").param("range", "12m"), admin)
        call("GET parcel north economics as operator", get("/api/v1/parcels/$north/economics"), operator)
        call("GET parcel north report as operator", get("/api/v1/parcels/$north/report"), operator)
        call("GET parcel unknown", get("/api/v1/parcels/00000000-0000-0000-0000-000000000000"), admin)
        call("GET parcel bad id", get("/api/v1/parcels/not-a-uuid"), admin)
        call("GET demo parcel from second farm", get("/api/v1/parcels/$north"), secondOwner)

        // Plan wizard.
        call(
            "POST wizard analyze existing",
            body(post("/api/v1/parcels/wizard/analyze"), map("lastCrop", "WHEAT", "plannedCrop", "CORN", "parcelId", lunca)), admin,
        )
        call(
            "POST wizard analyze outline",
            body(
                post("/api/v1/parcels/wizard/analyze"),
                map(
                    "lastCrop", "OTHER", "lastCropName", " Tomatoes ", "plannedCrop", "SOY", "name", "New field",
                    "geometry", map("type", "Polygon", "coordinates", rectangle(26.2, 44.6, 0.01, 0.006)),
                ),
            ),
            admin,
        )
        call(
            "POST wizard analyze invalid", body(post("/api/v1/parcels/wizard/analyze"), map("lastCrop", "WHEAT", "plannedCrop", "CORN")),
            admin,
        )
        call(
            "POST wizard complete existing",
            body(post("/api/v1/parcels/wizard/complete"), map("lastCrop", "ALFALFA", "plannedCrop", "CORN", "parcelId", lunca)), admin,
        )
        call("GET parcel lunca plan after wizard", get("/api/v1/parcels/$lunca/plan"), admin)
        call("GET parcel lunca tasks after wizard", get("/api/v1/parcels/$lunca/tasks"), admin)
        call(
            "POST wizard complete new parcel",
            body(
                post("/api/v1/parcels/wizard/complete"),
                map(
                    "lastCrop", "SUNFLOWER", "plannedCrop", "WHEAT",
                    "draft", map(
                        "name", "Wizard Field", "code", "WZ-1",
                        "geometry", map("type", "Polygon", "coordinates", rectangle(26.3, 44.65, 0.01, 0.008)), "county", "Ilfov",
                    ),
                ),
            ),
            admin,
        )

        // Parcels: create, update, tillage, archive.
        val created = call(
            "POST /parcels",
            body(
                post("/api/v1/parcels"),
                map(
                    "name", " Contract Field ", "code", "CT-1",
                    "geometry", map("type", "Polygon", "coordinates", rectangle(26.05, 44.75, 0.008, 0.005)),
                    "locality", "Snagov", "county", "Ilfov", "notes", "Created by the contract test", "irrigatedAreaHa", 2.5,
                ),
            ),
            admin,
        )
        val field = created.id()
        call(
            "POST /parcels duplicate code",
            body(
                post("/api/v1/parcels"),
                map("name", "Copy", "code", "CT-1", "geometry", map("type", "Polygon", "coordinates", rectangle(26.06, 44.76, 0.008, 0.005))),
            ),
            admin,
        )
        call(
            "POST /parcels self-intersecting",
            body(
                post("/api/v1/parcels"),
                map(
                    "name", "Bow tie",
                    "geometry", map(
                        "type", "Polygon",
                        "coordinates", listOf(
                            listOf(listOf(26.0, 44.0), listOf(26.01, 44.01), listOf(26.01, 44.0), listOf(26.0, 44.01), listOf(26.0, 44.0)),
                        ),
                    ),
                ),
            ),
            admin,
        )
        call(
            "POST /parcels as operator",
            body(post("/api/v1/parcels"), map("name", "No", "geometry", map("type", "Polygon", "coordinates", rectangle(26.07, 44.77, 0.008, 0.005)))),
            operator,
        )
        call(
            "PATCH /parcels/field",
            body(
                patch("/api/v1/parcels/$field"),
                map("name", "Contract Field 2", "notes", null, "geometry", map("type", "Polygon", "coordinates", rectangle(26.05, 44.75, 0.01, 0.005))),
            ),
            admin,
        )
        call("PATCH /parcels/field empty name", body(patch("/api/v1/parcels/$field"), map("name", null)), admin)
        call("POST /parcels/field/tillage", body(post("/api/v1/parcels/$field/tillage"), map("system", "STRIP_TILL", "year", year)), admin)
        call("POST /parcels/north/tillage", body(post("/api/v1/parcels/$north/tillage"), map("system", "NO_TILL")), admin)

        // Seasons.
        val season = call(
            "POST /parcels/field/seasons",
            body(
                post("/api/v1/parcels/$field/seasons"),
                map(
                    "crop", "CORN", "year", year, "sowingDate", "$year-04-10", "expectedHarvestDate", "$year-09-25",
                    "expectedYieldTHa", 8.5, "expectedPricePerT", 190, "notes", "Contract season",
                ),
            ),
            admin,
        )
        call("POST /parcels/field/seasons duplicate year", body(post("/api/v1/parcels/$field/seasons"), map("crop", "SOY", "year", year)), admin)
        call(
            "POST /parcels/field/seasons previous",
            body(post("/api/v1/parcels/$field/seasons"), map("crop", "WHEAT", "year", year - 1, "yieldT", 31.5, "harvestDate", "${year - 1}-07-12")),
            admin,
        )
        call(
            "PATCH /seasons/field",
            body(patch("/api/v1/seasons/" + season.id()), map("yieldT", 41.25, "harvestMoisture", 18.5, "actualPricePerT", 205, "notes", null)),
            admin,
        )
        call("GET /parcels/field/seasons", get("/api/v1/parcels/$field/seasons"), admin)
        call("GET /parcels/field/development", get("/api/v1/parcels/$field/development"), admin)

        // Costs and incomes.
        val cost = call(
            "POST /costs",
            body(
                post("/api/v1/costs"),
                map("parcelId", field, "year", year, "category", "SEED", "amount", 1830.45, "date", "$year-03-15", "notes", " Seed lot "),
            ),
            admin,
        )
        call(
            "POST /costs fuel",
            body(post("/api/v1/costs"), map("parcelId", field, "year", year, "category", "FUEL", "amount", 640, "currency", "EUR")), admin,
        )
        call(
            "POST /costs bad currency",
            body(post("/api/v1/costs"), map("parcelId", field, "year", year, "category", "FUEL", "amount", 10, "currency", "RON")), admin,
        )
        call(
            "POST /costs as agronomist",
            body(post("/api/v1/costs"), map("parcelId", field, "year", year, "category", "FUEL", "amount", 10)), agronomist,
        )
        call("PATCH /costs", body(patch("/api/v1/costs/" + cost.id()), map("amount", 1900.5, "notes", null)), admin)
        call("GET /costs", get("/api/v1/costs").param("parcelId", field), admin)
        call("GET /costs as operator", get("/api/v1/costs"), operator)
        call(
            "POST /parcels/field/incomes",
            body(post("/api/v1/parcels/$field/incomes"), map("year", year, "amount", 12500, "source", " Grain sale ", "date", "$year-10-01")),
            admin,
        )
        call("GET /parcels/field/costs/summary", get("/api/v1/parcels/$field/costs/summary").param("year", "$year"), admin)
        call("GET /parcels/field/economics", get("/api/v1/parcels/$field/economics"), admin)

        // Economics sheets and settings.
        call("GET /economics/settings", get("/api/v1/economics/settings"), admin)
        call(
            "POST /economics/settings",
            body(
                post("/api/v1/economics/settings"),
                map("fuelPricePerL", 1.52, "defaultLaborRate", 11, "labor", map(operatorId, map("monthlySalary", 1400)), "machines", map()),
            ),
            admin,
        )
        call("POST /economics/settings invalid", body(post("/api/v1/economics/settings"), map("fuelPricePerL", 50)), admin)
        call(
            "POST /economics/sheets/field",
            body(
                post("/api/v1/economics/sheets/$field/$year"),
                map(
                    "seeds", listOf(
                        map(
                            "id", "s1", "supplier", "Pioneer", "hybrid", "P9911", "unit", "SEEDS", "bagSize", 80000,
                            "ratePerHa", 72000, "pricePerBag", 245,
                        ),
                    ),
                    "fertilizers", listOf(
                        map("id", "f1", "product", "NPK 20-20-0", "ratePerHaKg", 200, "pricePerT", 610, "applications", 1, "n", 20, "p", 20),
                    ),
                    "chemicals", listOf(
                        map("id", "c1", "product", "Adengo", "kind", "HERBICIDE", "dosePerHa", 0.44, "unit", "L", "pricePerUnit", 160),
                    ),
                    "misc", listOf(map("id", "m1", "label", "Insurance", "amount", 35, "basis", "PER_HA")),
                    "revenue", map("expectedYieldTHa", 9.2, "pricePerT", 190),
                ),
            ),
            admin,
        )
        call("GET /economics/sheets/field", get("/api/v1/economics/sheets/$field/$year"), admin)
        call("GET /economics/sheets", get("/api/v1/economics/sheets").param("year", "$year"), admin)
        call("GET /economics/farm", get("/api/v1/economics/farm").param("year", "$year"), admin)
        call("GET /economics/farm as operator", get("/api/v1/economics/farm").param("year", "$year"), operator)

        // Machines.
        call("GET /machines", get("/api/v1/machines"), admin)
        call(
            "POST /machines zero power",
            body(
                post("/api/v1/machines"),
                map(
                    "name", " Seeder X ", "type", "SEEDER", "brand", "Vaderstad", "model", "Tempo", "powerHp", 0, "operatorId", operatorId,
                    "tillageSystems", listOf("STRIP_TILL", "NO_TILL"),
                ),
            ),
            admin,
        )
        val machine2 = call(
            "POST /machines valid",
            body(
                post("/api/v1/machines"),
                map(
                    "name", "Seeder X", "type", "SEEDER", "brand", "Vaderstad", "model", "Tempo", "avgConsumptionLh", 14,
                    "operatorId", operatorId, "tillageSystems", listOf("STRIP_TILL", "NO_TILL"),
                ),
            ),
            admin,
        )
        val seeder = machine2.id()
        call("PATCH /machines", body(patch("/api/v1/machines/$seeder"), map("model", null, "powerHp", 180)), admin)

        // Tasks.
        // Whole days from the start of the test, so the normalised offsets do not depend on the minute of the run.
        val due = STARTED.plus(Duration.ofDays(3))
        val task = call(
            "POST /tasks",
            body(
                post("/api/v1/tasks"),
                map(
                    "type", "SOWING", "title", " Sow corn ", "description", "Field CT-1", "dueDate", iso(due), "parcelId", field,
                    "assigneeId", operatorId,
                ),
            ),
            admin,
        )
        call(
            "POST /tasks overdue",
            body(
                post("/api/v1/tasks"),
                map("type", "SOIL_PREP", "dueDate", iso(STARTED.minus(Duration.ofDays(2))), "parcelId", field, "priority", "URGENT"),
            ),
            admin,
        )
        call("POST /tasks as operator", body(post("/api/v1/tasks"), map("type", "SOWING", "dueDate", iso(due))), operator)
        call("GET /tasks", get("/api/v1/tasks"), admin)
        call("GET /tasks mine operator", get("/api/v1/tasks").param("mine", "true"), operator)
        call("PATCH /tasks", body(patch("/api/v1/tasks/" + task.id()), map("priority", "HIGH", "description", null)), admin)
        call("POST /tasks/status operator", body(post("/api/v1/tasks/" + task.id() + "/status"), map("status", "IN_PROGRESS")), operator)
        call("GET parcel field tasks", get("/api/v1/parcels/$field/tasks"), admin)

        // Field work, with GPS positions, pause and completion.
        call(
            "POST /work/estimate",
            body(post("/api/v1/work/estimate"), map("parcelId", field, "workingWidthM", 6, "speedKmh", 8, "efficiencyPct", 75)), admin,
        )
        call(
            "POST /work/estimate invalid",
            body(post("/api/v1/work/estimate"), map("parcelId", field, "workingWidthM", 6, "speedKmh", 80, "efficiencyPct", 75)), admin,
        )
        val workBody = json(
            map(
                "parcelId", field, "machineId", seeder, "operatorId", operatorId, "type", "SOWING", "notes", " Sowing ",
                "workingWidthM", 6, "speedKmh", 8, "efficiencyPct", 75,
            ),
        )
        val work = call(
            "POST /work",
            post("/api/v1/work").header("Idempotency-Key", "contract-work-1").contentType(MediaType.APPLICATION_JSON).content(workBody),
            operator,
        )
        call(
            "POST /work replayed",
            post("/api/v1/work").header("Idempotency-Key", "contract-work-1").contentType(MediaType.APPLICATION_JSON).content(workBody),
            operator,
        )
        call(
            "POST /work same machine busy",
            body(
                post("/api/v1/work"),
                map("parcelId", south, "machineId", seeder, "type", "DISCING", "workingWidthM", 4, "speedKmh", 10, "efficiencyPct", 80),
            ),
            operator,
        )
        val workId = work.id()
        call(
            "POST /work/location",
            body(post("/api/v1/work/$workId/location"), map("lat", 44.752, "lng", 26.054, "headingDeg", 90, "speedKmh", 7.5, "accuracyM", 3)),
            operator,
        )
        call("POST /work/location second", body(post("/api/v1/work/$workId/location"), map("lat", 44.7525, "lng", 26.056)), operator)
        call("GET /work/location", get("/api/v1/work/$workId/location"), admin)
        call("POST /work/pause", post("/api/v1/work/$workId/pause"), operator)
        call("POST /work/pause again", post("/api/v1/work/$workId/pause"), operator)
        call("POST /work/resume", post("/api/v1/work/$workId/resume"), operator)
        call("GET /work/id", get("/api/v1/work/$workId"), admin)
        call("GET /machines busy", get("/api/v1/machines"), admin)
        call("GET /map/overview running", get("/api/v1/map/overview"), admin)
        call("POST /work/complete", body(post("/api/v1/work/$workId/complete"), map()), operator)
        call("POST /work/cancel completed", post("/api/v1/work/$workId/cancel"), operator)
        val work2 = call(
            "POST /work disc",
            body(post("/api/v1/work"), map("parcelId", north, "type", "DISCING", "workingWidthM", 4, "speedKmh", 10, "efficiencyPct", 80)),
            admin,
        )
        call("POST /work/cancel", post("/api/v1/work/" + work2.id() + "/cancel"), admin)
        call("GET /work", get("/api/v1/work"), admin)
        call("GET /work completed", get("/api/v1/work").param("status", "COMPLETED"), admin)
        call("GET /tasks after work", get("/api/v1/tasks").param("parcelId", field), admin)

        // Irrigation.
        call("POST /irrigation/estimate", body(post("/api/v1/irrigation/estimate"), map("routeLengthM", 640, "speedMPerH", 35)), admin)
        val irrigation = call(
            "POST /irrigation",
            body(post("/api/v1/irrigation"), map("parcelId", field, "systemType", "REEL", "doseMm", 30, "routeLengthM", 640, "speedMPerH", 35)),
            operator,
        )
        val run = irrigation.id()
        call("POST /irrigation/pause", post("/api/v1/irrigation/$run/pause"), operator)
        call("POST /irrigation/resume", post("/api/v1/irrigation/$run/resume"), operator)
        call("GET /irrigation/id", get("/api/v1/irrigation/$run"), admin)
        call("POST /irrigation/complete", body(post("/api/v1/irrigation/$run/complete"), map()), operator)
        val irrigation2 = call(
            "POST /irrigation pivot",
            body(post("/api/v1/irrigation"), map("parcelId", north, "systemType", "PIVOT", "routeLengthM", 900, "speedMPerH", 60)), admin,
        )
        call("POST /irrigation/cancel", post("/api/v1/irrigation/" + irrigation2.id() + "/cancel"), admin)
        call("GET /irrigation", get("/api/v1/irrigation"), admin)
        call("GET parcel field water", get("/api/v1/parcels/$field/water"), admin)

        // Observations and photos.
        call(
            "POST /parcels/field/observations",
            body(post("/api/v1/parcels/$field/observations"), map("text", " Aphids on the edge ", "lat", 44.751, "lng", 26.052)), operator,
        )
        call("POST /parcels/field/observations empty", body(post("/api/v1/parcels/$field/observations"), map("text", "  ")), operator)
        call("GET /parcels/field/observations", get("/api/v1/parcels/$field/observations"), admin)
        val jpeg = bytes(0xff, 0xd8, 0xff, 0xe0, 0, 16, 'J'.code, 'F'.code, 'I'.code, 'F'.code, 0)
        val photo = call(
            "POST /parcels/field/photos",
            multipart("/api/v1/parcels/$field/photos").file(MockMultipartFile("file", "leaf.jpg", "image/jpeg", jpeg)).param("notes", "Leaf spots"),
            operator,
        )
        call(
            "POST /parcels/field/photos not an image",
            multipart("/api/v1/parcels/$field/photos")
                .file(MockMultipartFile("file", "notes.txt", "text/plain", "hello".toByteArray(StandardCharsets.UTF_8))),
            operator,
        )
        call("POST /parcels/field/photos no file", multipart("/api/v1/parcels/$field/photos"), operator)
        call("GET /parcels/field/photos", get("/api/v1/parcels/$field/photos"), admin)
        val photoId = photo.id()
        call("GET /parcels/field/photos/file", get("/api/v1/parcels/$field/photos/$photoId/file"), admin)
        call("DELETE /parcels/field/photos", delete("/api/v1/parcels/$field/photos/$photoId"), operator)
        call("GET /parcels/field/photos/file deleted", get("/api/v1/parcels/$field/photos/$photoId/file"), admin)

        // IoT.
        val device = call(
            "POST /iot/devices",
            body(
                post("/api/v1/iot/devices"),
                map("name", " Soil probe ", "kind", "SOIL_MOISTURE", "protocol", "REST", "vendor", "Sensoterra", "parcelId", field),
            ),
            admin,
        )
        val deviceKey = device.body.path("data").path("deviceKey").asText()
        call(
            "POST /iot/ingest",
            body(
                post("/api/v1/iot/ingest").header("x-device-key", deviceKey),
                map(
                    "readings", listOf(
                        map("metric", "soil_moisture", "value", 27.5, "unit", "%", "recordedAt", iso(Instant.now())),
                        map("metric", "soil_temperature", "value", 14.25, "unit", "C"),
                    ),
                ),
            ),
            null,
        )
        call(
            "POST /iot/ingest without readings",
            body(post("/api/v1/iot/ingest").header("x-device-key", deviceKey), map("metric", "soil_moisture", "value", 26)), null,
        )
        call(
            "POST /iot/ingest wrong key",
            body(post("/api/v1/iot/ingest").header("x-device-key", "wrong"), map("readings", listOf(map("metric", "soil_moisture", "value", 26)))),
            null,
        )
        call(
            "POST /iot/ingest no key",
            body(post("/api/v1/iot/ingest"), map("readings", listOf(map("metric", "soil_moisture", "value", 26)))), null,
        )
        call("GET /iot/devices", get("/api/v1/iot/devices"), admin)
        call(
            "GET /iot/devices/readings", get("/api/v1/iot/devices/" + device.id() + "/readings").param("metric", "soil_moisture"), admin,
        )
        call("GET parcel field intelligence with sensor", get("/api/v1/parcels/$field/intelligence"), admin)

        // Assistant (not configured: it answers from the parcel data).
        val chat = call(
            "POST /ai/chat", body(post("/api/v1/ai/chat"), map("message", " Should I irrigate this week? ", "parcelId", field)), admin,
        )
        val conversationId = chat.body.path("data").path("conversationId").asText()
        call(
            "POST /ai/chat follow-up",
            body(post("/api/v1/ai/chat"), map("message", "What does it cost per hectare?", "conversationId", conversationId)), admin,
        )
        call("POST /ai/chat empty", body(post("/api/v1/ai/chat"), map("message", "")), admin)
        call("GET /ai/conversations", get("/api/v1/ai/conversations"), admin)
        call("GET /ai/conversations/id", get("/api/v1/ai/conversations/$conversationId"), admin)

        // Farm-wide views.
        call("GET /dashboard", get("/api/v1/dashboard"), admin)
        call("GET /dashboard as operator", get("/api/v1/dashboard"), operator)
        call("GET /map/overview", get("/api/v1/map/overview"), admin)
        call("GET /alerts", get("/api/v1/alerts"), admin)
        call("GET /notifications operator", get("/api/v1/notifications"), operator)
        val notifications = call("GET /notifications admin", get("/api/v1/notifications"), admin)
        val firstNotification = notifications.body.path("data").path(0)
        if (!firstNotification.isMissingNode) {
            call("POST /notifications/read", post("/api/v1/notifications/" + firstNotification.path("id").asText() + "/read"), admin)
        }
        call("GET /sync/changes", get("/api/v1/sync/changes").param("since", iso(STARTED.minus(Duration.ofHours(1)))), admin)

        // Reports in every format.
        for (type in listOf(
            "parcels", "machines", "crops", "profitability", "farm", "costs", "work", "fuel", "yields", "irrigation", "rotation", "unknown",
        )) {
            call("GET /reports/$type", get("/api/v1/reports/$type").param("year", "$year"), admin)
        }
        call("GET /reports/profitability as operator", get("/api/v1/reports/profitability"), operator)
        for (type in listOf("parcels", "farm", "profitability", "costs", "work")) {
            call("GET /reports/$type pdf", get("/api/v1/reports/$type").param("format", "pdf").param("year", "$year"), admin)
            call("GET /reports/$type xlsx", get("/api/v1/reports/$type").param("format", "xlsx").param("year", "$year"), admin)
        }
        call(
            "GET /reports/machines pdf portrait",
            get("/api/v1/reports/machines").param("format", "pdf").param("orientation", "portrait"), admin,
        )

        // Export and import.
        val exported = linkedMapOf<String, ByteArray>()
        for (format in listOf("geojson", "kml", "kmz", "shp", "lpis", "csv")) {
            val export = call("GET /parcels/export $format", get("/api/v1/parcels/export").param("format", format), admin)
            exported[format] = export.response.contentAsByteArray
        }
        // Every exported file read back by the importer, without saving anything.
        for (format in listOf("geojson", "kml", "kmz", "shp", "lpis")) {
            call(
                "POST /parcels/import dry run of the $format export",
                multipart("/api/v1/parcels/import")
                    .file(MockMultipartFile("file", "parcels.$format", "application/octet-stream", exported[format]))
                    .param("format", format).param("dryRun", "true"),
                admin,
            )
        }
        // KML details: extended and schema data, multi-geometries, a trailing comma, a point and a placemark without geometry.
        val kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>" +
            "<Placemark><name> Field K </name><ExtendedData><Data name=\"COD\"><value>K-1</value></Data>" +
            "<SchemaData><SimpleData name=\"judet\">Ilfov</SimpleData></SchemaData></ExtendedData>" +
            "<MultiGeometry><Polygon><outerBoundaryIs><LinearRing><coordinates>\n 26.1,44.4,0 26.11,44.4,0\t26.11,44.41," +
            " 26.1,44.41,0 26.1,44.4,0 \n</coordinates></LinearRing></outerBoundaryIs></Polygon>" +
            "<Polygon><outerBoundaryIs><LinearRing><coordinates>26.2,44.4 26.21,44.4 26.21,44.41 26.2,44.4</coordinates>" +
            "</LinearRing></outerBoundaryIs></Polygon></MultiGeometry></Placemark>" +
            "<Placemark><name>Spot</name><Point><coordinates>26.1,44.4</coordinates></Point></Placemark>" +
            "<Placemark><name>Empty</name></Placemark>" +
            "<Placemark><description>No name</description><Polygon><outerBoundaryIs><LinearRing>" +
            "<coordinates>26.3,44.4 x,44.4 26.31,44.41 26.3,44.4</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark>" +
            "</Document></kml>"
        call(
            "POST /parcels/import dry run kml details",
            multipart("/api/v1/parcels/import")
                .file(MockMultipartFile("file", "fields.kml", "application/xml", kml.toByteArray(StandardCharsets.UTF_8)))
                .param("format", "kml").param("dryRun", "true"),
            admin,
        )
        val geojson = json(
            map(
                "type", "FeatureCollection",
                "features", listOf(
                    map(
                        "type", "Feature", "properties", map("name", "Imported A", "code", "IMP-A"),
                        "geometry", map("type", "Polygon", "coordinates", rectangle(26.4, 44.5, 0.01, 0.01)),
                    ),
                    map(
                        "type", "Feature", "properties", map("name", "Broken"),
                        "geometry", map("type", "Point", "coordinates", listOf(26.4, 44.5)),
                    ),
                ),
            ),
        )
        call(
            "POST /parcels/import dry run",
            multipart("/api/v1/parcels/import")
                .file(MockMultipartFile("file", "fields.geojson", "application/geo+json", geojson.toByteArray(StandardCharsets.UTF_8)))
                .param("format", "geojson").param("dryRun", "true"),
            admin,
        )
        call(
            "POST /parcels/import",
            multipart("/api/v1/parcels/import")
                .file(MockMultipartFile("file", "fields.geojson", "application/geo+json", geojson.toByteArray(StandardCharsets.UTF_8)))
                .param("format", "geojson"),
            admin,
        )
        call(
            "POST /parcels/import garbage",
            multipart("/api/v1/parcels/import")
                .file(MockMultipartFile("file", "fields.kml", "application/xml", "<kml>".toByteArray(StandardCharsets.UTF_8)))
                .param("format", "kml"),
            admin,
        )

        // Clean-up routes: deletes, archive, roles, logout.
        call("DELETE /costs", delete("/api/v1/costs/" + cost.id()), admin)
        call("DELETE /costs again", delete("/api/v1/costs/" + cost.id()), admin)
        call("DELETE /tasks", delete("/api/v1/tasks/" + task.id()), admin)
        call("DELETE /seasons", delete("/api/v1/seasons/" + season.id()), admin)
        call("DELETE /machines", delete("/api/v1/machines/$seeder"), admin)
        call("DELETE /iot/devices", delete("/api/v1/iot/devices/" + device.id()), admin)
        call("POST /parcels/field/archive", post("/api/v1/parcels/$field/archive"), admin)
        call("GET /parcels archived", get("/api/v1/parcels").param("archived", "true"), admin)
        call("POST /parcels/field/restore", post("/api/v1/parcels/$field/restore"), admin)
        call("PATCH /team operator role", body(patch("/api/v1/team/$operatorId"), map("role", "AGRONOMIST")), admin)
        call("GET /auth/me operator after role change", get("/api/v1/auth/me"), operator)
        call("DELETE /team operator", delete("/api/v1/team/$operatorId"), admin)
        call("GET /parcels removed member", get("/api/v1/parcels"), operator)
        call("POST /auth/logout without body", post("/api/v1/auth/logout"), admin)
        call("POST /auth/logout", body(post("/api/v1/auth/logout"), map("refreshToken", adminRefresh)), admin)
        call("POST /auth/refresh after logout", body(post("/api/v1/auth/refresh"), map("refreshToken", adminRefresh)), null)
        call("GET /dashboard final", get("/api/v1/dashboard"), admin)
        call("GET /sync/changes final", get("/api/v1/sync/changes"), admin)

        val out = normalize(mapper.valueToTree(mapOf("calls" to calls, "upstream" to upstreamCalls))) as ObjectNode
        val ordered = JsonNodeFactory.instance.objectNode()
        ordered.set<JsonNode>("calls", out.get("calls"))
        // Soil and climate are loaded in parallel, so their upstream calls come in either order.
        ordered.set<JsonNode>("upstream", sorted(out.get("upstream"), false))
        // The sync feed lists rows without ORDER BY, in whatever order PostgreSQL returns them.
        val recordedCalls = ordered.get("calls") as ObjectNode
        recordedCalls.properties().forEach { entry ->
            // Notifications created in the same millisecond tie on ORDER BY createdAt.
            if (entry.key.contains("GET /sync/changes") || entry.key.contains("GET /notifications")) {
                entry.setValue(sorted(entry.value, true))
            }
        }
        Snapshots.assertMatches(mapper, "api-contract", ordered)
    }

    // ------------------------------------------------------------------ normalisation

    private val ids = HashMap<String, String>()

    private fun relative(value: Instant): String? {
        val minutes = Duration.between(STARTED, value).toMinutes()
        if (abs(minutes) > 4 * 24 * 60) {
            return null
        }
        val hours = Math.round(minutes / 60.0)
        return if (hours == 0L) "<now>" else "<now" + (if (hours > 0) "+" else "") + hours + "h>"
    }

    /** Replaces every match of [pattern] with what [replacement] returns for it. */
    private fun replaceEach(text: String, pattern: Pattern, replacement: (Matcher) -> String): String {
        val matcher = pattern.matcher(text)
        val buffer = StringBuilder()
        while (matcher.find()) {
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement(matcher)))
        }
        matcher.appendTail(buffer)
        return buffer.toString()
    }

    private fun normalizeText(text: String): String {
        var out = replaceEach(text, UUID_PATTERN) { uuid -> ids.getOrPut(uuid.group()) { "<id" + (ids.size + 1) + ">" } }
        out = JWT.matcher(out).replaceAll("<jwt>")
        // Reports print the moment they were generated.
        out = GENERATED_AT.matcher(out).replaceAll("<generated-at>")

        out = replaceEach(out, INSTANT) { instant ->
            val found = instant.group()
            try {
                relative(OffsetDateTime.parse(if (found.length == 17) found.replace("Z", ":00Z") else found).toInstant()) ?: found
            } catch (ignored: RuntimeException) {
                // Left as it is.
                found
            }
        }

        val today = LocalDate.ofInstant(STARTED, ZONE)
        out = replaceEach(out, LOCAL_TIME) { local ->
            val found = local.group()
            val at = LocalDateTime.parse(if (found.length == 16) "$found:00" else found)
            val days = ChronoUnit.DAYS.between(today, at.toLocalDate())
            if (abs(days) <= 20) "<day" + (if (days >= 0) "+" else "") + days + "T" + found.substring(11, 16) + ">" else found
        }

        out = replaceEach(out, DATE) { date ->
            val found = date.group()
            try {
                val days = ChronoUnit.DAYS.between(today, LocalDate.parse(found))
                if (abs(days) <= 20) "<day" + (if (days >= 0) "+" else "") + days + ">" else found
            } catch (ignored: RuntimeException) {
                // Not a date.
                found
            }
        }

        out = replaceEach(out, DAY_NAME) { day ->
            // The next occurrence of that weekday, from today: 0 to 6 days ahead.
            val offset = (0 until 7).firstOrNull {
                today.plusDays(it.toLong()).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) == day.group()
            } ?: 0
            "<weekday+$offset>"
        }
        return out
    }

    private fun normalize(node: JsonNode): JsonNode {
        if (node.isObject) {
            val copy = JsonNodeFactory.instance.objectNode()
            node.properties().forEach { (name, value) ->
                val key = normalizeText(name)
                if (name in SECRET_KEYS && value.isTextual) {
                    // Not numbered: two tokens issued in the same second for the same user are identical.
                    copy.put(key, "<$name>")
                } else if (name in TIMING_KEYS && value.isNumber) {
                    // Milliseconds that pass between two requests of the test.
                    copy.put(key, "<ms>")
                } else if (name == "details" && value.isArray) {
                    // Bean Validation reports violations in no fixed order.
                    val sorted = JsonNodeFactory.instance.arrayNode()
                    value.map { normalize(it) }.sortedBy { it.toString() }.forEach { sorted.add(it) }
                    copy.set<JsonNode>(key, sorted)
                } else {
                    copy.set<JsonNode>(key, normalize(value))
                }
            }
            return copy
        }
        if (node.isArray) {
            val copy = JsonNodeFactory.instance.arrayNode()
            node.forEach { copy.add(normalize(it)) }
            return copy
        }
        if (node.isTextual) {
            return TextNode.valueOf(normalizeText(node.asText()))
        }
        return node
    }

    companion object {
        private val ZONE: ZoneId = ZoneId.of("Europe/Bucharest")
        private val STARTED: Instant = Instant.now()
        private var postgres: EmbeddedPostgres? = null

        /** Started here rather than in a static block, so a disabled test starts no database. */
        @JvmStatic
        @DynamicPropertySource
        fun database(registry: DynamicPropertyRegistry) {
            // fieldStatus and a few other rules count days in the server's zone.
            TimeZone.setDefault(TimeZone.getTimeZone(ZONE))
            val database = postgres ?: EmbeddedPostgres.builder().start().also { postgres = it }
            val url = database.getJdbcUrl("postgres", "postgres")
            registry.add("spring.datasource.url") { url }
            registry.add("spring.datasource.username") { "postgres" }
            registry.add("spring.datasource.password") { "" }
        }

        @JvmStatic
        @AfterAll
        fun stopDatabase() {
            postgres?.close()
            postgres = null
        }

        private val UUID_PATTERN = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val INSTANT = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?(Z|[+-]\\d{2}:\\d{2})")
        private val LOCAL_TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?(?![\\d.:Z+-])")
        private val DATE = Pattern.compile("(?<![\\dT-])\\d{4}-\\d{2}-\\d{2}(?![\\dT])")
        private val DAY_NAME = Pattern.compile("\\b(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)\\b")
        private val GENERATED_AT =
            Pattern.compile("\\b\\d{1,2} (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \\d{4}, \\d{2}:\\d{2}\\b")
        private val JWT = Pattern.compile("eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+")
        private val LINE_BREAK = Pattern.compile("\\R")

        private val SECRET_KEYS = listOf("accessToken", "refreshToken", "deviceKey", "storageKey")
        private val TIMING_KEYS = listOf("pausedMs", "elapsedSeconds")

        private const val SOILGRIDS = """
            {"properties":{"layers":[
              {"name":"phh2o","unit_measure":{"d_factor":10},"depths":[
                {"label":"0-5cm","values":{"mean":68}},{"label":"5-15cm","values":{"mean":70}},{"label":"15-30cm","values":{"mean":72}}]},
              {"name":"clay","unit_measure":{"d_factor":10},"depths":[
                {"label":"0-5cm","values":{"mean":280}},{"label":"5-15cm","values":{"mean":290}},{"label":"15-30cm","values":{"mean":300}}]},
              {"name":"sand","unit_measure":{"d_factor":10},"depths":[
                {"label":"0-5cm","values":{"mean":250}},{"label":"5-15cm","values":{"mean":240}},{"label":"15-30cm","values":{"mean":230}}]},
              {"name":"soc","unit_measure":{"d_factor":10},"depths":[
                {"label":"0-5cm","values":{"mean":230}},{"label":"5-15cm","values":{"mean":200}},{"label":"15-30cm","values":{"mean":160}}]},
              {"name":"wv0033","unit_measure":{"d_factor":10},"depths":[{"label":"0-5cm","values":{"mean":380}}]},
              {"name":"wv1500","unit_measure":{"d_factor":10},"depths":[{"label":"0-5cm","values":{"mean":190}}]}]}}
        """

        private const val SENTINEL_STATS = """
            {"data":[
              {"interval":{"from":"2026-04-02T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.41,"sampleCount":100,"noDataCount":5}}}},
                "ndre":{"bands":{"B0":{"stats":{"mean":0.18}}}}}},
              {"interval":{"from":"2026-04-20T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.63,"sampleCount":100,"noDataCount":20}}}},
                "ndre":{"bands":{"B0":{"stats":{"mean":0.29}}}}}},
              {"interval":{"from":"2026-05-05T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.77,"sampleCount":100,"noDataCount":10}}}}}}]}
        """

        private fun query(url: String, name: String): String? {
            val matcher = Pattern.compile("[?&]$name=([^&]*)").matcher(url)
            return if (matcher.find()) matcher.group(1) else null
        }

        /** Lines as Java's String.split("\\R") gives them: trailing empty lines dropped. */
        private fun lines(text: String): List<String> = LINE_BREAK.split(text).toList()

        private fun map(vararg pairs: Any?): Map<String, Any?> {
            val out = linkedMapOf<String, Any?>()
            for (i in pairs.indices step 2) {
                out[pairs[i] as String] = pairs[i + 1]
            }
            return out
        }

        private fun rectangle(lng: Double, lat: Double, width: Double, height: Double): List<List<List<Double>>> = listOf(
            listOf(
                listOf(lng, lat), listOf(lng + width, lat), listOf(lng + width, lat + height), listOf(lng, lat + height), listOf(lng, lat),
            ),
        )

        private fun iso(instant: Instant): String = instant.truncatedTo(ChronoUnit.MILLIS).toString()

        private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

        /** Sorts the items of an array (of every nested array when [deep]) by their JSON text. */
        private fun sorted(node: JsonNode, deep: Boolean): JsonNode {
            if (node.isObject && deep) {
                val copy = JsonNodeFactory.instance.objectNode()
                node.properties().forEach { (name, value) -> copy.set<JsonNode>(name, sorted(value, true)) }
                return copy
            }
            if (!node.isArray) {
                return node
            }
            val copy: ArrayNode = JsonNodeFactory.instance.arrayNode()
            node.map { if (deep) sorted(it, true) else it }.sortedBy { it.toString() }.forEach { copy.add(it) }
            return copy
        }
    }
}
