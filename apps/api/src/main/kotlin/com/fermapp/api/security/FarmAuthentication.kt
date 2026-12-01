package com.fermapp.api.security

import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

/** The Spring Security authentication of a request carrying a valid access token. */
class FarmAuthentication(private val context: AuthContext, private val token: String) :
    AbstractAuthenticationToken(listOf(SimpleGrantedAuthority("ROLE_" + context.role.name))) {

    init {
        isAuthenticated = true
    }

    override fun getCredentials(): Any = token

    override fun getPrincipal(): AuthContext = context
}
