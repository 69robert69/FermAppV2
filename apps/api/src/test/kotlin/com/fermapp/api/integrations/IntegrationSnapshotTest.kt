package com.fermapp.api.integrations

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.Snapshots
import com.fermapp.api.anyValue
import com.fermapp.api.common.cache.CacheService
import com.fermapp.api.common.error.ApiException
import com.fermapp.api.common.http.UpstreamHttp
import com.fermapp.api.common.http.UpstreamHttp.UpstreamRequest
import com.fermapp.api.config.AppProperties
import com.fermapp.api.config.JacksonConfig
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.util.TreeMap
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.StringRedisTemplate

/**
 * Pins what the integration clients ask the external services (URL, method, headers, body)
 * and what they make of the answers, including values read back from the cache as JSON.
 * The upstream calls are answered from fixtures, so no network is used.
 */
@SpringBootTest(classes = [JacksonAutoConfiguration::class, JacksonConfig::class])
class IntegrationSnapshotTest {

    @Autowired
    private lateinit var mapper: ObjectMapper

    private val requests = mutableListOf<Any?>()

    @Suppress("UNCHECKED_CAST")
    private fun cache(): CacheService =
        CacheService(properties(null, null, null), mock(ObjectProvider::class.java) as ObjectProvider<StringRedisTemplate>, mapper)

    private fun describe(request: UpstreamRequest): Map<String, Any?> {
        val body: Any? = request.body?.let { if (it.startsWith("{")) Snapshots.canonical(mapper.readTree(it)) else it }
        return linkedMapOf(
            "service" to request.service,
            "method" to request.method,
            "url" to request.url,
            "headers" to TreeMap(request.headers),
            "body" to body,
            "timeoutMs" to request.timeout.toMillis(),
            "retries" to request.retries,
        )
    }

    private fun upstream(fixtures: Map<String, String>): UpstreamHttp {
        val http = mock(UpstreamHttp::class.java)
        `when`(http.fetchJson(anyValue())).thenAnswer { invocation ->
            val request = invocation.getArgument<UpstreamRequest>(0)
            requests.add(describe(request))
            val fixture = fixtures.entries.firstOrNull { request.url.contains(it.key) }
                ?: throw AssertionError("no fixture for " + request.url)
            mapper.readTree(fixture.value)
        }
        `when`(http.fetchBytes(anyValue())).thenAnswer { invocation ->
            requests.add(describe(invocation.getArgument(0)))
            "PNG".toByteArray(StandardCharsets.UTF_8)
        }
        return http
    }

    @Test
    fun `integrations match the snapshot`() {
        val out = linkedMapOf<String, Any?>()

        val meteoHttp = upstream(
            // The archive first: its host also contains "api.open-meteo.com".
            linkedMapOf(
                "archive-api.open-meteo.com" to "{\"daily\":" + mapper.readTree(OPEN_METEO_FORECAST).path("daily") + "}",
                "api.open-meteo.com" to OPEN_METEO_FORECAST,
            ),
        )
        val meteo = OpenMeteoClient(meteoHttp, cache())
        val forecast = meteo.getForecast(45.51755, 27.71874)
        val cached = meteo.getForecast(45.51755, 27.71874)
        out["forecast"] = forecast
        out["forecastFromCacheEqual"] = forecast == cached
        out["forecastFromCache"] = cached
        out["localHour"] = OpenMeteoClient.localHour(forecast, Instant.parse("2026-05-20T09:45:00Z"))
        out["upcomingHours"] = OpenMeteoClient.upcomingHours(forecast, Instant.parse("2026-05-20T09:45:00Z"))
        out["history"] = meteo.getHistory(45.5, 27.7, "2026-05-01", "2026-05-31")
        out["historyFromCache"] = meteo.getHistory(45.5, 27.7, "2026-05-01", "2026-05-31")

        val nasaHttp = upstream(mapOf("power.larc.nasa.gov" to NASA))
        val nasa = NasaPowerClient(nasaHttp, cache())
        val days = nasa.getPowerDaily(45.12345, 27.98765, "2024-01-01", "2025-12-31")
        out["powerDays"] = days
        out["powerDaysFromCache"] = nasa.getPowerDaily(45.12345, 27.98765, "2024-01-01", "2025-12-31")
        val year = (0 until 366).map { i ->
            val date = LocalDate.of(2023, 1, 1).plusDays(i.toLong())
            NasaPowerClient.PowerDay(
                date.toString(), 5 + (i % 30) * 0.7, (12 + i % 25).toDouble(), (i % 20 - 4).toDouble(),
                if (i % 7 == 0) 3.3 else 0.0, if (i % 5 == 0) null else 14.2,
            )
        }
        out["climateYears"] = NasaPowerClient.summarizeClimateYears(year)
        out["climateYearsShort"] = NasaPowerClient.summarizeClimateYears(days)
        val normalsHttp = mock(UpstreamHttp::class.java)
        `when`(normalsHttp.fetchJson(anyValue())).thenAnswer {
            val parameter = linkedMapOf<String, Any?>()
            for (name in listOf("T2M", "T2M_MAX", "T2M_MIN", "PRECTOTCORR", "ALLSKY_SFC_SW_DWN")) {
                val values = linkedMapOf<String, Any?>()
                for (day in year) {
                    values[day.date.replace("-", "")] = when (name) {
                        "T2M" -> day.tMeanC
                        "T2M_MAX" -> day.tMaxC
                        "T2M_MIN" -> day.tMinC
                        "PRECTOTCORR" -> day.precipitationMm
                        else -> day.radiationMjM2 ?: -999.0
                    }
                }
                parameter[name] = values
            }
            mapper.valueToTree<JsonNode>(mapOf("properties" to mapOf("parameter" to parameter)))
        }
        out["climateNormals"] = NasaPowerClient(normalsHttp, cache()).getClimateNormals(45.0, 27.0)
        // The years asked for depend on today, so these two calls are not recorded in "requests".
        val shortHttp = mock(UpstreamHttp::class.java)
        `when`(shortHttp.fetchJson(anyValue())).thenAnswer { mapper.readTree(NASA) }
        out["climateNormalsNone"] = NasaPowerClient(shortHttp, cache()).getClimateNormals(45.0, 27.0)

        val soil = SoilGridsClient(upstream(mapOf("rest.isric.org" to SOILGRIDS)))
        out["soil"] = soil.fetch(45.517554, 27.718749)
        out["soilEmpty"] = SoilGridsClient.parseSoilGrids(mapper.readTree("{\"properties\":{\"layers\":[]}}"))

        val owm = OpenWeatherClient(
            upstream(mapOf("api.openweathermap.org" to "{\"list\":[],\"city\":{\"timezone\":10800}}")), cache(),
            properties("owm key&x", null, null),
        )
        out["owmConfigured"] = listOf(
            owm.isConfigured(),
            OpenWeatherClient(mock(UpstreamHttp::class.java), cache(), properties(null, null, null)).isConfigured(),
        )
        out["owmHours"] = owm.getHours(45.51755, 27.71874)
        val owmList = mapper.readTree(OWM_LIST)
        out["owmExpanded"] = OpenWeatherClient.expandOwmForecast(owmList, 10800, 1779264000L * 1000 + 5_400_000)
        out["owmExpandedPadding"] = OpenWeatherClient.expandOwmForecast(owmList, 0, 1779253200L * 1000 + 1000)
        out["owmExpandedEmpty"] = OpenWeatherClient.expandOwmForecast(mapper.readTree("[]"), 0, 0)

        val sentinelHttp = upstream(
            linkedMapOf(
                "token.example" to "{\"access_token\":\"tok-1\",\"expires_in\":300}",
                "/api/v1/statistics" to SENTINEL_STATS,
            ),
        )
        val sentinel = SentinelClient(sentinelHttp, cache(), properties(null, "client id", null), mapper)
        val geometry = mapper.readTree("{\"type\":\"Polygon\",\"coordinates\":[[[27,45],[27.01,45],[27.01,45.01],[27,45]]]}")
        out["sentinelConfigured"] = sentinel.isConfigured()
        out["sentinelObservations"] = sentinel.fetchObservations(geometry, "2026-05-01", "2026-05-10")
        out["sentinelImageNdvi"] = String(sentinel.fetchIndexImage(geometry, "2026-05-01", "NDVI"), StandardCharsets.UTF_8)
        out["sentinelImageNdre"] = String(sentinel.fetchIndexImage(geometry, "2026-05-01", "NDRE"), StandardCharsets.UTF_8)
        out["sentinelStatistics"] = SentinelClient.parseStatistics(mapper.readTree(SENTINEL_STATS))
        val unconfigured = SentinelClient(mock(UpstreamHttp::class.java), cache(), properties(null, null, null), mapper)
        out["sentinelUnconfigured"] = listOf(
            unconfigured.isConfigured(),
            attempt { unconfigured.fetchObservations(geometry, "2026-05-01", "2026-05-02") },
        )

        val assistant = AnthropicAssistantClient(properties(null, null, null))
        out["assistantUnconfigured"] = listOf(
            assistant.isConfigured(),
            assistant.ask("system", listOf(AnthropicAssistantClient.Turn(true, "hi")), "question"),
        )
        out["assistantTurn"] = AnthropicAssistantClient.Turn(false, "answer")

        out["requests"] = requests
        Snapshots.assertMatches(mapper, "integrations", out)
    }

    private companion object {
        fun properties(openWeather: String?, sentinelId: String?, anthropic: String?) = AppProperties(
            "development", "*", null, "x".repeat(32), 900, 30, openWeather, sentinelId,
            if (sentinelId == null) null else "secret &=", "https://token.example/oauth", "https://sh.example", anthropic,
            "claude-opus-5-5", null, null, null, null, "uploads", false, false, 600,
        )

        fun attempt(action: () -> Any?): Any? =
            try {
                action()
            } catch (error: Exception) {
                val out = linkedMapOf<String, Any?>("class" to error.javaClass.simpleName, "message" to error.message)
                if (error is ApiException) {
                    out["code"] = error.code()
                }
                out
            }

        val OPEN_METEO_FORECAST = """
            {"timezone":"Europe/Bucharest","utc_offset_seconds":7200,
             "hourly":{"time":["2026-05-20T10:00","2026-05-20T11:00","2026-05-20T12:00","2026-05-20T13:00"],
                       "temperature_2m":[18.5,null,21,22.25],"relative_humidity_2m":[60,61,null,55],
                       "precipitation":[0,0.2,null,1.5],"precipitation_probability":[null,35,40,80],
                       "wind_speed_10m":[9,10,11,null],"shortwave_radiation":[500,null,620,610],
                       "evapotranspiration":[0.2,0.3,null,0.1],"et0_fao_evapotranspiration":[0.25,0.3,0.31,null],
                       "weather_code":[1,2,95.0,null]},
             "daily":{"time":["2026-05-20","2026-05-21","2026-05-22"],"temperature_2m_max":[24,null,26],
                      "temperature_2m_min":[12,13,14],"temperature_2m_mean":[18,19,null],"precipitation_sum":[null,3,0.4],
                      "shortwave_radiation_sum":[22.5,20,null],"et0_fao_evapotranspiration":[4.1,3.9,4.4],
                      "wind_speed_10m_max":[20,null,15],"relative_humidity_2m_mean":[65,70,null]}}
        """.trimIndent()

        val NASA = """
            {"properties":{"parameter":{
              "T2M":{"20240115":-1.5,"20240716":24.2,"20240717":-999,"20250410":12.1},
              "T2M_MAX":{"20240115":3.0,"20240716":31.5,"20240717":30,"20250410":18.4},
              "T2M_MIN":{"20240115":-6.2,"20240716":17.0,"20240717":16,"20250410":5.3},
              "PRECTOTCORR":{"20240115":-999,"20240716":2.4,"20250410":0.0},
              "ALLSKY_SFC_SW_DWN":{"20240115":4.1,"20240716":-999,"20250410":"n/a"}}}}
        """.trimIndent()

        val SOILGRIDS = """
            {"properties":{"layers":[
              {"name":"phh2o","unit_measure":{"d_factor":10},"depths":[
                {"label":"0-5cm","values":{"mean":68}},{"label":"5-15cm","values":{"mean":70}},
                {"label":"15-30cm","values":{"mean":72}},{"label":"30-60cm","values":{"mean":80}}]},
              {"name":"clay","unit_measure":{"d_factor":10},"depths":[
                {"label":"0-5cm","values":{"mean":280}},{"label":"5-15cm","values":{"mean":null}},
                {"label":"15-30cm","values":{"mean":300}}]},
              {"name":"sand","unit_measure":{"d_factor":10},"depths":[{"label":"0-5cm","values":{"mean":250}}]},
              {"name":"soc","unit_measure":{},"depths":[{"label":"5-15cm","values":{"mean":19.5}}]},
              {"name":"wv0033","unit_measure":{"d_factor":10},"depths":[{"label":"0-5cm","values":{}}]},
              {"name":"wv1500","unit_measure":{"d_factor":10},"depths":[{"label":"15-30cm","values":{"mean":180}}]}]}}
        """.trimIndent()

        val SENTINEL_STATS = """
            {"data":[
              {"interval":{"from":"2026-05-01T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.71234,"sampleCount":100,"noDataCount":10}}}},
                "ndre":{"bands":{"B0":{"stats":{"mean":0.3456}}}}}},
              {"interval":{"from":"2026-05-03T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.5,"sampleCount":100,"noDataCount":70}}}}}},
              {"interval":{"from":"2026-05-05T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":"NaN","sampleCount":100,"noDataCount":0}}}}}},
              {"interval":{"from":"2026-05-06T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.4,"sampleCount":0,"noDataCount":0}}}}}},
              {"interval":{"from":"2026-05-08T00:00:00Z"},"outputs":{
                "ndvi":{"bands":{"B0":{"stats":{"mean":0.6005,"sampleCount":200,"noDataCount":120}}}},
                "ndre":{"bands":{"B0":{"stats":{"mean":null}}}}}},
              {"interval":{"from":"2026-05-09T00:00:00Z"},"outputs":{}}]}
        """.trimIndent()

        val OWM_LIST = """
            [{"dt":1779264000,"main":{"temp":18.2,"humidity":60},"wind":{"speed":3},"pop":0.35,
              "rain":{"3h":1.5},"weather":[{"id":201}]},
             {"dt":1779274800,"main":{"temp":15,"humidity":70},"wind":{"speed":5.5},"snow":{"3h":0.6},
              "weather":[{"id":906}]},
             {"dt":1779285600,"main":{"temp":12},"wind":{},"weather":[]}]
        """.trimIndent()
    }
}
