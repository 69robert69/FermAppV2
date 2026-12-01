package com.fermapp.api.security

import com.fermapp.api.common.error.ApiException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Reads the Bearer token. A valid token authenticates the request; an invalid one is only
 * remembered, because public endpoints ignore the header and protected ones answer 401 with
 * the "session expired" message (see [AccessInterceptor]).
 */
class JwtAuthenticationFilter(private val jwtService: JwtService) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val header = request.getHeader("Authorization")
        if (header != null && header.startsWith("Bearer ")) {
            val token = header.substring(7)
            try {
                val auth = jwtService.verify(token)
                SecurityContextHolder.getContext().authentication = FarmAuthentication(auth, token)
            } catch (error: ApiException) {
                request.setAttribute(TOKEN_ERROR_ATTRIBUTE, error.message)
            }
        }
        chain.doFilter(request, response)
    }

    companion object {
        @JvmField
        val TOKEN_ERROR_ATTRIBUTE: String = JwtAuthenticationFilter::class.java.name + ".error"
    }
}
