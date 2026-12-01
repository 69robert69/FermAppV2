package com.fermapp.api.common

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.Snapshots
import com.fermapp.api.eqValue
import com.fermapp.api.common.cache.CacheService
import com.fermapp.api.common.error.ApiException
import com.fermapp.api.common.error.ErrorBody
import com.fermapp.api.common.error.Errors
import com.fermapp.api.common.http.UpstreamHttp
import com.fermapp.api.common.http.UpstreamHttp.UpstreamRequest
import com.fermapp.api.common.json.JsonFormats
import com.fermapp.api.common.storage.FileStorage
import com.fermapp.api.common.util.Concurrency
import com.fermapp.api.common.util.Js
import com.fermapp.api.common.util.Text
import com.fermapp.api.common.util.Times
import com.fermapp.api.common.web.ApiResponse
import com.fermapp.api.common.web.BodySizeLimitFilter
import com.fermapp.api.common.web.IdempotencyFilter
import com.fermapp.api.common.web.IdempotencyInterceptor
import com.fermapp.api.common.web.IdempotencyService
import com.fermapp.api.common.web.RateLimitPolicy
import com.fermapp.api.common.web.RateLimiter
import com.fermapp.api.config.AppProperties
import com.fermapp.api.config.JacksonConfig
import com.fermapp.api.persistence.entity.IdempotencyRecord
import com.fermapp.api.persistence.repository.IdempotencyRecordRepository
import com.sun.net.httpserver.HttpServer
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Optional
import java.util.TimeZone
import java.util.TreeSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/**
 * Pins the behaviour of the shared infrastructure (the common package): helpers, JSON formats, errors,
 * responses, rate limiting, body size limit, idempotency, cache, storage and the upstream HTTP
 * client. Recorded from the Java implementation, so the Kotlin port must reproduce it exactly.
 */
@SpringBootTest(classes = [JacksonAutoConfiguration::class, JacksonConfig::class])
class CommonSnapshotTest {

    @Autowired
    private lateinit var mapper: ObjectMapper

    @TempDir
    lateinit var uploads: Path

    @Test
    fun `infrastructure matches the snapshot`() {
        val out = linkedMapOf<String, Any?>()
        out["js"] = js()
        out["times"] = times()
        out["text"] = text()
        out["concurrency"] = concurrency()
        out["json"] = json()
        out["errors"] = errors()
        out["responses"] = responses()
        out["rateLimits"] = rateLimits()
        out["bodySize"] = bodySize()
        out["idempotency"] = idempotency()
        out["cache"] = cache()
        out["storage"] = storage()
        out["upstream"] = upstream()
        Snapshots.assertMatches(mapper, "common", out)
    }

    private fun js(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        out["round"] = listOf(Js.round(2.5), Js.round(-2.5), Js.round(1.4999), Js.round(1.005, 2), Js.round(123.456, -1))
        out["round2"] = listOf(Js.round2(1.005), Js.round2(-0.125), Js.round2(2.675))
        out["round1"] = listOf(Js.round1(0.05), Js.round1(-0.05), Js.round1(9.95))
        out["toFixed"] = listOf(
            Js.toFixed(1.005, 2), Js.toFixed(2.5, 0), Js.toFixed(-1.5, 0), Js.toFixed(0.1, 20),
            Js.toFixed(1e21, 2), Js.toFixed(-0.0, 1),
        )
        // The boxed values go through num(Number), as Java's overload resolution chose for them.
        out["num"] = listOf(
            Js.num(6.0), Js.num(2.5), Js.num(1e21), Js.num(1e20), Js.num(Double.NaN),
            Js.num(-0.0), Js.num(0.1 + 0.2), Js.num(1e-7), Js.num(null as Number?),
            Js.num(5 as Number), Js.num(-12L as Number), Js.num(3.25 as Number),
        )
        // String(Infinity) is "Infinity" in JavaScript; the helper throws instead.
        out["numInfinity"] = attempt { Js.num(Double.POSITIVE_INFINITY) }
        out["clamp"] = listOf(Js.clamp(5.0, 0.0, 1.0), Js.clamp(-5.0, 0.0, 1.0), Js.clamp(0.5, 0.0, 1.0))
        out["finite"] = listOf(Js.finite(null), Js.finite(Double.NaN), Js.finite(Double.NEGATIVE_INFINITY), Js.finite(1.0))
        return out
    }

    private fun times(): Map<String, Any?> {
        val at = Instant.parse("2026-12-31T22:30:00.123456Z")
        val out = linkedMapOf<String, Any?>()
        out["dayMs"] = Times.DAY_MS
        out["iso"] = listOf(Times.iso(at), Times.iso(null), Times.iso(Instant.EPOCH))
        out["isoDay"] = listOf(Times.isoDay(at), Times.isoDay(null))
        out["localYear"] = listOf(Times.localYear(at), Times.utcYear(at))
        out["utc"] = listOf(Times.utc(2026, 2, 30, 9), Times.utc(2026, 13, 1, 0), Times.utc(2026, 1, 0, 25))
        out["utcMidnight"] = listOf(Times.utcMidnight("2026-04-05"), Times.utcMidnight("2026-04-05T10:00:00Z"))
        out["atUtcMidnight"] = listOf(Times.atUtcMidnight(LocalDate.of(2026, 3, 1)), Times.atUtcMidnight(null))
        out["utcDate"] = Times.utcDate(at).toString()
        out["plusDays"] = listOf(Times.plusDays(at, 1.5), Times.plusDays(at, -0.25), Times.plusDays(at, 1e-9))
        out["nowIsMillis"] = Times.now().nano % 1_000_000 == 0
        out["currentLocalYear"] = Times.currentLocalYear() == Times.localYear(Instant.now())
        return out
    }

    private fun text(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        // An em space is whitespace and is trimmed; a no-break space is not.
        out["trim"] = listOf(
            Text.trim(null), Text.trim("  a b \t\n"), Text.trim(" x "), Text.trim(" y "), Text.trim("\u0001z\u0001"),
        )
        out["slice"] = listOf(Text.slice(null, 3), Text.slice("abcdef", 3), Text.slice("ab", 3))
        out["isBlank"] = listOf(Text.isBlank(null), Text.isBlank(""), Text.isBlank(" "))
        out["padNumber"] = listOf(Text.padNumber(7, 3), Text.padNumber(12345, 3), Text.padNumber(-5, 4))
        out["containsPattern"] = listOf(
            Text.containsPattern("50%_A\\b"), Text.containsPattern(""), Text.containsPattern("Ştefan"), Text.containsPattern(null),
        )
        return out
    }

    private fun concurrency(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val pair = Concurrency.both({ 1 }, { "x" })
        out["both"] = listOf(pair.first, pair.second)
        val seen = ConcurrentSkipListSet<Int>()
        val running = AtomicInteger()
        val peak = AtomicInteger()
        Concurrency.mapLimit((0 until 20).toList(), 3) { item ->
            val now = running.incrementAndGet()
            peak.accumulateAndGet(now, Math::max)
            try {
                Thread.sleep(5)
            } catch (ignored: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            seen.add(item)
            running.decrementAndGet()
        }
        out["mapLimitSeen"] = seen.toList()
        out["mapLimitBounded"] = peak.get() <= 3
        out["mapLimitZeroLimit"] = attempt {
            val done = mutableListOf<Int>()
            Concurrency.mapLimit(listOf(1, 2), 0) { done.add(it) }
            TreeSet(done)
        }
        out["bothFailsRuntime"] = attempt { Concurrency.both<Int, Int>({ throw Errors.conflict("first failed") }, { 2 }) }
        out["bothFailsError"] = attempt { Concurrency.both<Int, Int>({ 1 }, { throw AssertionError("boom") }) }
        return out
    }

    data class WithInstant(val at: Instant?)

    private fun json(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val plain = ObjectMapper().registerModule(JsonFormats.module())
        val values = linkedMapOf<String, Any?>(
            "instant" to Instant.parse("2026-11-26T09:00:00.5Z"),
            "six" to 6.0,
            "big" to 1e15,
            "bigger" to 1e16,
            "tenth" to 0.1,
            "nan" to Double.NaN,
            "infinity" to Double.NEGATIVE_INFINITY,
            "negativeZero" to -0.0,
            "tiny" to 1e-7,
            "array" to doubleArrayOf(1.0, 2.5, Double.NaN, 1e300),
            "integer" to 7,
        )
        out["plainWrite"] = plain.writeValueAsString(values)
        out["springWrite"] = mapper.writeValueAsString(values)
        val inputs = listOf(
            "\"2026-04-05\"", "\" 2026-04-05T10:00 \"", "\"2026-04-05T10:00:00+03:00\"",
            "\"2026-04-05T10:00:00.123Z\"", "\"1700000000000\"", "1700000000000", "1700000000000.9", "\"-5\"",
            "\"tomorrow\"", "\"\"", "true", "null",
        )
        out["instantReads"] = inputs.map { input ->
            attempt {
                val parsed = mapper.readValue("{\"at\":$input}", WithInstant::class.java)
                if (parsed.at == null) "null" else Times.iso(parsed.at)
            }
        }
        out["lenientParse"] = listOf(
            JsonFormats.LenientInstantDeserializer.parse(null),
            JsonFormats.LenientInstantDeserializer.parse(""), JsonFormats.LenientInstantDeserializer.parse("2026-02-30"),
            JsonFormats.LenientInstantDeserializer.parse("12"),
        )
        return out
    }

    private fun errors(): List<Any?> {
        val out = mutableListOf<Any?>()
        for (error in listOf<ApiException>(
            Errors.badRequest("Bad."), Errors.badRequest("Bad.", listOf("x")),
            Errors.unauthorized(), Errors.unauthorized("Expired."), Errors.forbidden(), Errors.forbidden("No."),
            Errors.notFound("Parcel"), Errors.conflict("Busy."), Errors.notConfigured("Weather"),
            Errors.upstreamFailed("NASA"), Errors.recordNotFound(), ApiException(HttpStatus.I_AM_A_TEAPOT, "TEA", "Tea."),
        )) {
            val item = error(error)
            item["isRuntime"] = (error as Any) is RuntimeException
            out.add(item)
        }
        out.add(ErrorBody.of("CODE", "Message."))
        out.add(ErrorBody.of("CODE", "Message.", listOf(ErrorBody.FieldIssue("a.b", "Required"), ErrorBody.FieldIssue(null, null))))
        out.add(ErrorBody(ErrorBody.Error("C", null, null)))
        return out
    }

    private fun entity(response: ResponseEntity<*>): Map<String, Any?> {
        val headers = linkedMapOf<String, Any?>()
        response.headers.forEach { name, value -> headers[name] = value }
        val body = response.body
        return linkedMapOf(
            "status" to response.statusCode.value(),
            "headers" to headers,
            "body" to if (body is ByteArray) String(body, StandardCharsets.UTF_8) else body,
        )
    }

    private fun responses(): List<Any?> = listOf(
        entity(ApiResponse.ok(mapOf("a" to 1))),
        entity(ApiResponse.ok(null)),
        entity(ApiResponse.created(listOf(1, 2))),
        entity(ApiResponse.accepted("queued")),
        entity(ApiResponse.noContent()),
        entity(ApiResponse.file("pdf".toByteArray(StandardCharsets.UTF_8), "application/pdf", "raport ăîș 2026.pdf", false)),
        entity(ApiResponse.file(ByteArray(0), "image/png", "photo-1", true)),
        ApiResponse(listOf("x")),
    )

    private fun rateLimits(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val policies = mutableListOf<Any?>()
        for (policy in RateLimitPolicy.entries) {
            val withKey = MockHttpServletRequest()
            withKey.remoteAddr = "10.0.0.7"
            withKey.addHeader("x-device-key", "d".repeat(70))
            val withoutKey = MockHttpServletRequest()
            withoutKey.remoteAddr = "10.0.0.8"
            policies.add(
                linkedMapOf(
                    "name" to policy.name,
                    "window" to policy.window().toSeconds(),
                    "limit" to policy.limit(false),
                    "testLimit" to policy.limit(true),
                    "message" to policy.message(),
                    "jsonBody" to policy.jsonBody(),
                    "keys" to listOf(policy.keyOf(withKey), policy.keyOf(withoutKey)),
                ),
            )
        }
        out["policies"] = policies

        val limiter = RateLimiter(properties("development", uploads.toString(), null), mapper)
        val testLimiter = RateLimiter(properties("test", uploads.toString(), null), mapper)
        for (policy in listOf(RateLimitPolicy.CREDENTIALS, RateLimitPolicy.INGEST)) {
            val calls = mutableListOf<Any?>()
            val limit = policy.limit(false)
            for (i in 1..limit + 1) {
                val request = MockHttpServletRequest()
                request.remoteAddr = "10.0.0.9"
                val servlet = MockHttpServletResponse()
                val allowed = limiter.allow(policy, request, servlet)
                if (i == 1 || i >= limit) {
                    val call = response(servlet)
                    call["call"] = i
                    call["allowed"] = allowed
                    calls.add(call)
                }
            }
            out[policy.name] = calls
        }
        val request = MockHttpServletRequest()
        request.remoteAddr = "10.0.0.9"
        val servlet = MockHttpServletResponse()
        out["testEnvironment"] = listOf(testLimiter.allow(RateLimitPolicy.AI, request, servlet), response(servlet))
        return out
    }

    private fun bodySize(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val filter = BodySizeLimitFilter(mapper)
        out["maxBytes"] = BodySizeLimitFilter.MAX_JSON_BYTES
        out["exceptionMessage"] = BodySizeLimitFilter.PayloadTooLargeException().message
        out["isIOException"] = (BodySizeLimitFilter.PayloadTooLargeException() as Any) is IOException

        val declaredTooLarge = MockHttpServletRequest("POST", "/api/v1/x")
        declaredTooLarge.contentType = "application/json"
        declaredTooLarge.setContent(ByteArray(BodySizeLimitFilter.MAX_JSON_BYTES.toInt() + 1))
        val rejected = MockHttpServletResponse()
        val untouched = MockFilterChain()
        filter.doFilter(declaredTooLarge, rejected, untouched)
        val declared = response(rejected)
        declared["chainCalled"] = untouched.request != null
        out["declaredTooLarge"] = declared

        for (type in listOf("text/plain", "APPLICATION/JSON; charset=utf-8")) {
            val chunked = object : MockHttpServletRequest("POST", "/api/v1/x") {
                override fun getContentLengthLong(): Long = -1
            }
            chunked.contentType = type
            chunked.setContent(ByteArray(BodySizeLimitFilter.MAX_JSON_BYTES.toInt() + 10))
            val reads = mutableListOf<Any?>()
            filter.doFilter(
                chunked, MockHttpServletResponse(),
                FilterChain { req, _ ->
                    val http = req as HttpServletRequest
                    reads.add(if (http.javaClass == chunked.javaClass) "original request" else "wrapped request")
                    reads.add(
                        attempt {
                            val buffer = ByteArray(8192)
                            var total = 0L
                            val stream = http.inputStream
                            while (true) {
                                val count = stream.read(buffer, 0, buffer.size)
                                if (count <= 0) {
                                    break
                                }
                                total += count
                            }
                            total
                        },
                    )
                    reads.add(attempt { http.inputStream.read() })
                    reads.add(http.inputStream === http.inputStream)
                },
            )
            out["streamed $type"] = reads
        }

        val small = MockHttpServletRequest("POST", "/api/v1/x")
        small.contentType = "application/json"
        small.setContent("{\"a\":1}".toByteArray(StandardCharsets.UTF_8))
        val smallReads = mutableListOf<Any?>()
        filter.doFilter(
            small, MockHttpServletResponse(),
            FilterChain { req, _ ->
                val stream = (req as HttpServletRequest).inputStream
                smallReads.add(String(stream.readAllBytes(), StandardCharsets.UTF_8))
                smallReads.add(stream.isFinished)
                smallReads.add(stream.isReady)
            },
        )
        out["small"] = smallReads
        return out
    }

    private fun idempotency(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val user = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val id = UUID.fromString("00000000-0000-0000-0000-0000000000aa")
        val route = "POST /api/v1/work/start"
        val saved = mapper.readTree("{\"data\":{\"id\":\"w1\"}}")

        val fresh = mock(IdempotencyRecordRepository::class.java)
        `when`(fresh.saveAndFlush(any<IdempotencyRecord>())).thenAnswer { invocation ->
            val created = invocation.getArgument<IdempotencyRecord>(0)
            out["savedRecord"] = linkedMapOf(
                "userId" to created.userId,
                "key" to created.key,
                "route" to created.route,
                "statusCode" to created.statusCode,
                "createdAt" to created.createdAt,
            )
            created.id = id
            created
        }
        out["fresh"] = outcome(IdempotencyService(fresh).reserve(user, "key-1", route))
        out["tooLong"] = attempt { IdempotencyService(fresh).reserve(user, "k".repeat(129), route) }
        out["longestAllowed"] = attempt { outcome(IdempotencyService(fresh).reserve(user, "k".repeat(128), route)) }

        val existing = linkedMapOf<String, IdempotencyRecord?>(
            "inProgress" to record(id, route, 0, null, Times.now()),
            "otherRoute" to record(id, "POST /api/v1/other", 201, saved, Times.now()),
            "replay" to record(id, route, 201, saved, Times.now()),
            "replayNoContent" to record(id, route, 204, null, Times.now()),
            "stale" to record(id, route, 0, null, Times.now().minus(Duration.ofMinutes(3))),
            "missing" to null,
        )
        for ((name, value) in existing) {
            val repository = mock(IdempotencyRecordRepository::class.java)
            `when`(repository.saveAndFlush(any<IdempotencyRecord>())).thenThrow(DataIntegrityViolationException("duplicate"))
            `when`(repository.findByUserIdAndKey(user, "key-1")).thenReturn(Optional.ofNullable(value))
            val before = value?.createdAt
            val result = attempt { outcome(IdempotencyService(repository).reserve(user, "key-1", route)) }
            out[name] = linkedMapOf("result" to result, "refreshed" to (value != null && value.createdAt != before))
        }

        val completing = mock(IdempotencyRecordRepository::class.java)
        val pending = record(id, route, 0, null, Times.now())
        `when`(completing.findById(id)).thenReturn(Optional.of(pending))
        val service = IdempotencyService(completing)
        service.complete(id, 201, saved)
        service.complete(UUID.randomUUID(), 500, null)
        verify(completing).save(pending)
        out["completed"] = listOf(pending.statusCode, pending.response)
        doThrow(IllegalStateException("gone")).`when`(completing).deleteById(id)
        out["releaseIgnoresErrors"] = attempt {
            service.release(id)
            "released"
        }

        val filterService = mock(IdempotencyService::class.java)
        val filter = IdempotencyFilter(filterService, mapper)
        val filtered = mutableListOf<Any?>()
        val scenarios = listOf<Array<Any>>(
            arrayOf("POST", "k", 201, "{\"data\":1}", true), arrayOf("POST", "k", 409, "{}", true),
            arrayOf("POST", "k", 204, "", true), arrayOf("GET", "k", 200, "{}", true), arrayOf("POST", "", 200, "{}", true),
            arrayOf("POST", "k", 200, "{}", false),
        )
        for (scenario in scenarios) {
            val request = MockHttpServletRequest(scenario[0] as String, "/api/v1/x")
            if ((scenario[1] as String).isNotEmpty()) {
                request.addHeader("Idempotency-Key", scenario[1])
            }
            if (scenario[4] as Boolean) {
                request.setAttribute(IdempotencyInterceptor.RESERVATION_ATTRIBUTE, id)
            }
            val servlet = MockHttpServletResponse()
            filter.doFilter(
                request, servlet,
                FilterChain { _, res ->
                    (res as HttpServletResponse).status = scenario[2] as Int
                    res.outputStream.write((scenario[3] as String).toByteArray(StandardCharsets.UTF_8))
                },
            )
            filtered.add(linkedMapOf("scenario" to scenario.toList(), "status" to servlet.status, "body" to servlet.contentAsString))
        }
        verify(filterService).complete(eqValue(id), eq(201), eq(mapper.readTree("{\"data\":1}")))
        verify(filterService).complete(eqValue(id), eq(204), eq(null))
        verify(filterService).release(id)
        verify(filterService, never()).complete(eqValue(id), eq(409), any())
        out["filter"] = filtered
        out["reservationAttribute"] = IdempotencyInterceptor.RESERVATION_ATTRIBUTE
        return out
    }

    private fun cache(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val noRedis = redisProvider()
        val cache = CacheService(properties("development", uploads.toString(), null), noRedis, mapper)
        verify(noRedis, never()).getIfAvailable()
        val loads = AtomicInteger()
        val first: List<Any?> = cache.cached("k1", 60, object : TypeReference<MutableList<MutableMap<String, Any?>>>() {}) {
            loads.incrementAndGet()
            // An ordered map: Map.of iterates in a different order in every JVM.
            mutableListOf(linkedMapOf<String, Any?>("at" to Instant.parse("2026-01-01T00:00:00Z"), "v" to 1.5))
        }
        val second = cache.cached("k1", 60, object : TypeReference<MutableList<MutableMap<String, Any?>>>() {}) {
            loads.incrementAndGet()
            mutableListOf()
        }
        out["typeReference"] = listOf(first, second, loads.get())
        out["classType"] = listOf(
            cache.cached("k2", 60, String::class.java) { "token" },
            cache.cached("k2", 60, String::class.java) { "other" },
        )
        out["expired"] = listOf(
            cache.cached("k3", 0, Int::class.javaObjectType) { 1 },
            attempt {
                Thread.sleep(5)
                cache.cached("k3", 0, Int::class.javaObjectType) { 2 }
            },
        )
        out["loaderFails"] = attempt { cache.cached<String>("k4", 60, String::class.java) { throw Errors.upstreamFailed("Weather") } }
        out["afterFailure"] = cache.cached("k4", 60, String::class.java) { "recovered" }
        out["nullValue"] = attempt { cache.cached("k5", 60, nullableString(), Supplier { null }) }
        out["nullValueAgain"] = attempt { cache.cached("k5", 60, nullableString(), Supplier { "now set" }) }

        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val sharedLoads = AtomicInteger()
        val slow = Thread.ofVirtual().start {
            cache.cached("k6", 60, String::class.java) {
                sharedLoads.incrementAndGet()
                started.countDown()
                try {
                    release.await(5, TimeUnit.SECONDS)
                } catch (ignored: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                "shared"
            }
        }
        started.await(5, TimeUnit.SECONDS)
        val joined = CopyOnWriteArrayList<String>()
        val waiter = Thread.ofVirtual().start {
            joined.add(
                cache.cached("k6", 60, String::class.java) {
                    sharedLoads.incrementAndGet()
                    "second load"
                },
            )
        }
        Thread.sleep(50)
        release.countDown()
        slow.join(5000)
        waiter.join(5000)
        out["sharedLoad"] = listOf(joined, sharedLoads.get())

        out["locks"] = listOf(cache.acquireLock("job", 60), cache.acquireLock("job", 60), cache.acquireLock("other", 60))
        out["lockKeyIsCacheKey"] = cache.cached("lock:job", 60, String::class.java) { "not loaded" }

        val bounded = CacheService(properties("development", uploads.toString(), null), noRedis, mapper)
        for (i in 0..5000) {
            bounded.cached("b$i", 60, Int::class.javaObjectType) { i }
        }
        out["bounded"] = listOf(
            bounded.cached("b0", 60, Int::class.javaObjectType) { -1 },
            bounded.cached("b1", 60, Int::class.javaObjectType) { -1 },
            bounded.cached("b5000", 60, Int::class.javaObjectType) { -1 },
        )

        val brokenRedis = redisProvider()
        val template = mock(StringRedisTemplate::class.java)
        `when`(brokenRedis.getIfAvailable()).thenReturn(template)
        `when`(template.opsForValue()).thenThrow(IllegalStateException("redis down"))
        val fallback = CacheService(properties("development", uploads.toString(), "redis://localhost:1"), brokenRedis, mapper)
        out["redisDown"] = listOf(
            fallback.cached("r", 60, String::class.java) { "a" }, fallback.cached("r", 60, String::class.java) { "b" },
            fallback.acquireLock("r", 60), fallback.acquireLock("r", 60),
        )
        verify(template, times(1)).opsForValue()
        return out
    }

    private fun storage(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val jpeg = bytes(0xff, 0xd8, 0xff, 0x00)
        val png = bytes(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00)
        val webp = "RIFF0000WEBPxx".toByteArray(StandardCharsets.ISO_8859_1)
        val heic = "0000ftypheicxxx".toByteArray(StandardCharsets.ISO_8859_1)
        val avif = "0000ftypavifxxx".toByteArray(StandardCharsets.ISO_8859_1)
        out["detect"] = listOf(jpeg, png, webp, heic, avif, bytes(0xff, 0xd8, 0xff), png.copyOf(8), ByteArray(0))
            .map { FileStorage.detectImageType(it) }

        val storage = FileStorage(properties("development", uploads.toString(), null))
        val key = storage.save("photos/farm-1", "jpg", jpeg)
        out["keyShape"] = key.matches(Regex("photos/farm-1/[0-9a-f-]{36}\\.jpg"))
        out["onDisk"] = Files.exists(uploads.resolve(key))
        out["load"] = storage.load(key).contentEquals(jpeg)
        storage.remove(key)
        // The message holds the temporary folder, so only the exception type is recorded.
        val afterRemove = attempt { storage.load(key) }
        out["afterRemove"] = if (afterRemove is Map<*, *>) afterRemove["class"] else "loaded"
        out["traversalLoad"] = attempt { storage.load("../outside.txt") }
        out["traversalSave"] = attempt { storage.save("..", "txt", ByteArray(0)) }
        out["traversalRemove"] = attempt {
            storage.remove("../../etc/passwd")
            storage.remove("missing/file.jpg")
            "ignored"
        }
        return out
    }

    private fun upstream(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val hits = ConcurrentHashMap<String, AtomicInteger>()
        val received = CopyOnWriteArrayList<Map<String, Any?>>()
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val hit = hits.computeIfAbsent(path) { AtomicInteger() }.incrementAndGet()
            received.add(
                linkedMapOf(
                    "method" to exchange.requestMethod,
                    "uri" to exchange.requestURI.toString(),
                    "contentType" to exchange.requestHeaders.getFirst("Content-Type"),
                    "authorization" to exchange.requestHeaders.getFirst("Authorization"),
                    "body" to String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8),
                ),
            )
            val (status, body) = when (path) {
                "/ok" -> 200 to "{\"a\":[1,2.5]}"
                "/flaky" -> (if (hit < 3) 503 else 200) to "{\"attempt\":$hit}"
                "/down" -> 502 to "bad gateway"
                "/missing" -> 404 to "{}"
                "/notjson" -> 200 to "<html>"
                "/redirect" -> {
                    exchange.responseHeaders.add("Location", "/ok")
                    302 to ""
                }
                "/slow" -> {
                    try {
                        Thread.sleep(1500)
                    } catch (ignored: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    200 to "{}"
                }
                else -> 201 to "{\"echo\":true}"
            }
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) {
                exchange.responseBody.write(bytes)
            }
            exchange.close()
        }
        server.executor = Executors.newVirtualThreadPerTaskExecutor()
        server.start()
        val base = "http://127.0.0.1:" + server.address.port
        try {
            val http = UpstreamHttp(mapper)
            val get = UpstreamRequest.get("Svc", "$base/ok")
            out["defaults"] = listOf(
                get.service, get.method, get.url.replace(base, ""), get.headers,
                get.body.toString(), get.timeout.toString(), get.retries,
            )
            val shorter = get.timeout(Duration.ofSeconds(1))
            out["timeoutCopy"] = listOf(shorter.timeout.toString(), get.timeout.toString(), shorter.url == get.url)
            out["ok"] = http.fetchJson(get)
            out["flaky"] = attempt { http.fetchJson(UpstreamRequest.get("Svc", "$base/flaky")) }
            out["flakyHits"] = hits.getValue("/flaky").get()
            out["down"] = attempt { http.fetchJson(UpstreamRequest.get("Down", "$base/down")) }
            out["downHits"] = hits.getValue("/down").get()
            out["missing"] = attempt { http.fetchJson(UpstreamRequest.get("Gone", "$base/missing")) }
            out["missingHits"] = hits.getValue("/missing").get()
            out["notJson"] = attempt { http.fetchJson(UpstreamRequest.get("Html", "$base/notjson")) }
            out["redirect"] = attempt { http.fetchJson(UpstreamRequest.get("Moved", "$base/redirect")) }
            out["timeout"] = attempt {
                http.fetchBytes(UpstreamRequest("Slow", "GET", "$base/slow", mapOf(), null, Duration.ofMillis(300), 0))
            }
            out["post"] = String(
                http.fetchBytes(
                    UpstreamRequest.post(
                        "Post", "$base/post",
                        linkedMapOf("Content-Type" to "application/x-www-form-urlencoded", "Authorization" to "Bearer t"), "a=1&b=%20",
                    ),
                ),
                StandardCharsets.UTF_8,
            )
            out["connectionRefused"] = attempt {
                http.fetchBytes(UpstreamRequest("Nowhere", "GET", "http://127.0.0.1:1/x", mapOf(), null, Duration.ofSeconds(2), 0))
            }
            out["received"] = received.filter { it["uri"] != "/slow" }
        } finally {
            server.stop(0)
        }
        return out
    }

    companion object {
        private var previousZone: TimeZone? = null

        @JvmStatic
        @BeforeAll
        fun fixZone() {
            previousZone = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Bucharest"))
        }

        @JvmStatic
        @AfterAll
        fun restoreZone() {
            TimeZone.setDefault(previousZone)
        }

        fun properties(environment: String, uploadDir: String, redisUrl: String?) = AppProperties(
            environment, "*", redisUrl, "x".repeat(32), 900, 30, "owm-key", "sentinel-id",
            "sentinel-secret", "https://token.example/oauth", "https://sh.example", null, "claude-opus-5-5", null, null,
            null, null, uploadDir, false, false, 600,
        )

        private fun error(error: Throwable): MutableMap<String, Any?> {
            val out = linkedMapOf<String, Any?>("class" to error.javaClass.simpleName, "message" to error.message)
            if (error is ApiException) {
                out["status"] = error.status().value()
                out["code"] = error.code()
                out["details"] = error.details()
            }
            return out
        }

        private fun attempt(action: () -> Any?): Any? =
            try {
                action()
            } catch (error: Throwable) {
                error(error)
            }

        private fun response(response: MockHttpServletResponse): MutableMap<String, Any?> {
            val headers = linkedMapOf<String, Any?>()
            for (name in listOf("RateLimit-Policy", "RateLimit", "Retry-After", "Content-Type")) {
                headers[name] = response.getHeader(name)
            }
            return linkedMapOf(
                "status" to response.status,
                "headers" to headers,
                "body" to response.getContentAsString(StandardCharsets.UTF_8),
            )
        }

        private fun record(id: UUID, route: String, status: Int, response: JsonNode?, createdAt: Instant): IdempotencyRecord {
            val record = IdempotencyRecord()
            record.id = id
            record.userId = UUID.fromString("00000000-0000-0000-0000-000000000001")
            record.key = "key-1"
            record.route = route
            record.statusCode = status
            record.response = response
            record.createdAt = createdAt
            return record
        }

        private fun outcome(outcome: IdempotencyService.Outcome): Map<String, Any?> {
            val out = linkedMapOf<String, Any?>("class" to outcome.javaClass.simpleName)
            when (outcome) {
                is IdempotencyService.Reserved -> out["reservationId"] = outcome.reservationId
                is IdempotencyService.Replay -> {
                    out["statusCode"] = outcome.statusCode
                    out["response"] = outcome.response
                }
            }
            return out
        }

        @Suppress("UNCHECKED_CAST")
        private fun redisProvider(): ObjectProvider<StringRedisTemplate> =
            mock(ObjectProvider::class.java) as ObjectProvider<StringRedisTemplate>

        /** String::class.java as the type of a value the loader may leave null. */
        @Suppress("UNCHECKED_CAST")
        private fun nullableString(): Class<String?> = String::class.java as Class<String?>

        private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
    }
}
