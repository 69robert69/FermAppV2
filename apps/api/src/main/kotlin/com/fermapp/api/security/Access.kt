package com.fermapp.api.security

/**
 * Declares who may call an endpoint. Every handler under /api/v1 must carry it; the
 * [AccessInterceptor] enforces it and the startup check refuses handlers without it.
 */
@MustBeDocumented
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class Access(val value: AccessGroup)
