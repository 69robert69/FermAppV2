package com.fermapp.api.security

import com.fermapp.api.common.error.Errors
import org.springframework.core.MethodParameter
import org.springframework.stereotype.Component
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer

/** Lets controllers declare an [AuthContext] parameter for the authenticated caller. */
@Component
class AuthContextArgumentResolver : HandlerMethodArgumentResolver {

    override fun supportsParameter(parameter: MethodParameter): Boolean = AuthContext::class.java == parameter.parameterType

    override fun resolveArgument(
        parameter: MethodParameter,
        container: ModelAndViewContainer?,
        request: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Any = AccessInterceptor.current() ?: throw Errors.unauthorized()
}
