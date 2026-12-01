package com.fermapp.api.security

import com.fermapp.api.common.error.Errors
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor

/**
 * Enforces [Access] before the handler runs, and before a multipart body is read,
 * so anonymous uploads never reach memory: 401 without a valid token, 403 for a role outside
 * the group.
 */
@Component
class AccessInterceptor : HandlerInterceptor {

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        if (handler !is HandlerMethod) {
            return true
        }
        val access = accessOf(handler)
        if (access == null || access.value == AccessGroup.PUBLIC) {
            return true
        }
        val auth = current()
        if (auth == null) {
            val tokenError = request.getAttribute(JwtAuthenticationFilter.TOKEN_ERROR_ATTRIBUTE)
            throw if (tokenError != null) Errors.unauthorized(tokenError.toString()) else Errors.unauthorized()
        }
        if (!access.value.allows(auth.role)) {
            throw Errors.forbidden()
        }
        request.setAttribute(AUTH_ATTRIBUTE, auth)
        return true
    }

    companion object {
        @JvmField
        val AUTH_ATTRIBUTE: String = AccessInterceptor::class.java.name + ".auth"

        @JvmStatic
        fun accessOf(method: HandlerMethod): Access? =
            method.getMethodAnnotation(Access::class.java) ?: method.beanType.getAnnotation(Access::class.java)

        @JvmStatic
        fun current(): AuthContext? = (SecurityContextHolder.getContext().authentication as? FarmAuthentication)?.principal
    }
}
