package com.fermapp.api.common.error

import com.fasterxml.jackson.core.JsonParseException
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.Snapshots
import com.fermapp.api.common.web.BodySizeLimitFilter
import com.fermapp.api.config.JacksonConfig
import jakarta.persistence.EntityNotFoundException
import jakarta.validation.ConstraintViolation
import jakarta.validation.ConstraintViolationException
import jakarta.validation.Valid
import jakarta.validation.Validation
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.io.IOException
import java.sql.SQLException
import java.util.TreeSet
import java.util.UUID
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.DefaultParameterNameDiscoverer
import org.springframework.core.MethodParameter
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.EmptyResultDataAccessException
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.http.MockHttpInputMessage
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.BindException
import org.springframework.validation.FieldError
import org.springframework.validation.ObjectError
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.springframework.web.servlet.resource.NoResourceFoundException

/** Pins the status and the JSON body the global exception handler gives every kind of error. */
@SpringBootTest(classes = [JacksonAutoConfiguration::class, JacksonConfig::class])
class ExceptionHandlerSnapshotTest {

    @Autowired
    private lateinit var mapper: ObjectMapper

    private val handler = GlobalExceptionHandler()

    @Suppress("unused", "UNUSED_PARAMETER")
    fun endpoint(@PathVariable id: UUID, @RequestParam year: Int, body: Body) {
    }

    class Inner(@field:NotNull val value: String?)

    class Body(@field:NotNull @field:Size(min = 2) val name: String?, @field:Valid val inner: Inner?)

    private fun parameter(index: Int): MethodParameter {
        val method = javaClass.getDeclaredMethod("endpoint", UUID::class.java, Int::class.javaPrimitiveType, Body::class.java)
        val parameter = MethodParameter(method, index)
        parameter.initParameterNameDiscovery(DefaultParameterNameDiscoverer())
        return parameter
    }

    private fun result(response: ResponseEntity<ErrorBody>): Map<String, Any?> = linkedMapOf(
        "status" to response.statusCode.value(),
        "body" to mapper.readTree(mapper.writeValueAsString(response.body)),
    )

    private inline fun <reified E : Throwable> failure(action: () -> Unit): E {
        try {
            action()
        } catch (error: Throwable) {
            if (error is E) {
                return error
            }
            throw error
        }
        throw AssertionError("expected a mapping error")
    }

    @Test
    fun `error responses match the snapshot`() {
        val out = linkedMapOf<String, Any?>()
        val request = MockHttpServletRequest("PATCH", "/api/v1/nowhere")

        out["apiNotFound"] = result(handler.api(Errors.notFound("Parcel")))
        out["apiWithDetails"] = result(handler.api(Errors.badRequest("Bad.", listOf(ErrorBody.FieldIssue("a", "b")))))
        out["apiTeapot"] = result(handler.api(ApiException(HttpStatus.I_AM_A_TEAPOT, "TEA", null)))

        val binding = BeanPropertyBindingResult(Body(null, null), "body")
        binding.addError(FieldError("body", "name", "Required"))
        // The full constructor: its default message may be null.
        binding.addError(FieldError("body", "inner.value", null, false, null, null, null))
        binding.addError(ObjectError("body", "Send either the parcel or the outline."))
        out["invalidBody"] = result(handler.invalidBody(MethodArgumentNotValidException(parameter(2), binding)))
        out["invalidQueryObject"] = result(handler.invalidQueryObject(BindException(binding)))

        val validator = Validation.buildDefaultValidatorFactory().validator
        // One violation only: the exception keeps them in a HashSet, so several would come out in any order.
        val violations = validator.validate(Body("xx", Inner(null)))
        val ordered = TreeSet<ConstraintViolation<Body>>(compareBy { it.propertyPath.toString() })
        ordered.addAll(violations)
        out["constraintViolation"] = result(handler.constraintViolation(ConstraintViolationException(LinkedHashSet(ordered))))

        out["typeMismatchPath"] = result(
            handler.typeMismatch(
                MethodArgumentTypeMismatchException("abc", UUID::class.java, "id", parameter(0), IllegalArgumentException("bad uuid")),
            ),
        )
        out["typeMismatchQuery"] = result(
            handler.typeMismatch(MethodArgumentTypeMismatchException("x", Int::class.javaPrimitiveType, "year", parameter(1), null)),
        )
        out["missingParameter"] = result(handler.missingParameter(MissingServletRequestParameterException("year", "int")))

        val input = MockHttpInputMessage(ByteArray(0))
        val mappingError = failure<JsonMappingException> {
            mapper.readValue("{\"items\":[1,\"x\"]}", object : TypeReference<MutableMap<String, MutableList<Int>>>() {})
        }
        val rootMappingError = failure<JsonMappingException> { mapper.readValue("\"text\"", Int::class.javaObjectType) }
        val unreadable = mutableListOf<Any?>()
        for (cause in arrayOf<Throwable?>(
            BodySizeLimitFilter.PayloadTooLargeException(),
            IOException("wrapped", BodySizeLimitFilter.PayloadTooLargeException()),
            JsonParseException(null as JsonParser?, "Unexpected character"), mappingError, rootMappingError,
            IllegalStateException("other"), null,
        )) {
            unreadable.add(result(handler.unreadable(HttpMessageNotReadableException("unreadable", cause, input))))
        }
        out["unreadable"] = unreadable

        out["unsupportedMediaType"] = result(handler.unsupportedMediaType(HttpMediaTypeNotSupportedException("text/plain")))
        out["uploadTooLarge"] = result(handler.uploadTooLarge(MaxUploadSizeExceededException(20)))
        out["badUpload"] = listOf(
            result(handler.badUpload(MultipartException("broken"))),
            result(handler.badUpload(MissingServletRequestPartException("file"))),
        )

        val unique = SQLException("duplicate key", "23505")
        out["integrityUnique"] = result(handler.integrity(DataIntegrityViolationException("dup", unique), request))
        out["integrityNested"] = result(
            handler.integrity(DataIntegrityViolationException("dup", RuntimeException(RuntimeException(unique))), request),
        )
        out["integrityOther"] = result(
            handler.integrity(DataIntegrityViolationException("fk", SQLException("foreign key", "23503")), request),
        )
        out["isUniqueViolation"] = listOf(
            GlobalExceptionHandler.isUniqueViolation(null),
            GlobalExceptionHandler.isUniqueViolation(unique),
            GlobalExceptionHandler.isUniqueViolation(SQLException("x")),
            GlobalExceptionHandler.isUniqueViolation(RuntimeException(SQLException("x", "23505"))),
        )

        out["recordNotFound"] = listOf(
            result(handler.recordNotFound(EntityNotFoundException("x"))),
            result(handler.recordNotFound(EmptyResultDataAccessException(1))),
        )
        out["unknownRoute"] = listOf(
            result(handler.unknownRoute(NoResourceFoundException(HttpMethod.PATCH, "/api/v1/nowhere"), request)),
            result(handler.unknownRoute(HttpRequestMethodNotSupportedException("PATCH"), request)),
        )
        out["unexpected"] = result(handler.unexpected(IllegalStateException("boom"), request))
        Snapshots.assertMatches(mapper, "exception-handler", out)
    }
}
