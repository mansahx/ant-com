package com.senmay.antcom.core.common

/**
 * Explicit outcome wrapper for operations that may fail at hardware, protocol, or storage boundaries.
 */
sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : AppResult<Nothing>
}

