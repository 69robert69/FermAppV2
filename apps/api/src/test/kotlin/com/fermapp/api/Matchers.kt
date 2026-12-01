package com.fermapp.api

import org.mockito.ArgumentMatchers

/*
 * Mockito matchers for non-null Kotlin parameters. ArgumentMatchers.any() and eq() return null,
 * and Kotlin checks a value passed to a non-null parameter, so the call would fail before
 * Mockito sees it. These register the same matchers and return a value Kotlin does not check.
 */

/** [ArgumentMatchers.any] for a non-null parameter. */
@Suppress("UNCHECKED_CAST")
fun <T> anyValue(): T {
    ArgumentMatchers.any<T>()
    return null as T
}

/** [ArgumentMatchers.eq] for a non-null parameter. */
fun <T> eqValue(value: T): T {
    ArgumentMatchers.eq(value)
    return value
}
