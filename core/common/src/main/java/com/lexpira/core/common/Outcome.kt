package com.lexpira.core.common

/**
 * Application-wide result type. Domain layers never throw across module boundaries;
 * they return [AppResult] so every failure carries a typed, user-presentable cause.
 */
sealed interface AppResult<out T> {
    data class Ok<T>(val value: T) : AppResult<T>
    data class Err(val error: AppError) : AppResult<Nothing>

    val isOk: Boolean get() = this is Ok

    fun getOrNull(): T? = (this as? Ok)?.value

    fun errorOrNull(): AppError? = (this as? Err)?.error

    companion object {
        fun <T> ok(value: T): AppResult<T> = Ok(value)
        fun <T> err(error: AppError): AppResult<T> = Err(error)
    }
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Ok -> AppResult.Ok(transform(value))
    is AppResult.Err -> this
}

inline fun <T, R> AppResult<T>.flatMap(transform: (T) -> AppResult<R>): AppResult<R> = when (this) {
    is AppResult.Ok -> transform(value)
    is AppResult.Err -> this
}

/**
 * Typed error taxonomy used across the whole app. AI/provider failures are first-class
 * values here and can never crash or block the reader.
 */
sealed interface AppError {
    data class Network(val message: String, val cause: Throwable? = null) : AppError
    data class Timeout(val message: String = "Request timed out") : AppError
    data class Cancelled(val message: String = "Request cancelled") : AppError
    data class Http(val code: Int, val message: String, val retryAfterMillis: Long? = null) : AppError
    data class Authentication(val message: String) : AppError
    data class TermsNotAccepted(val message: String = "Provider terms not accepted") : AppError
    data class QuotaExceeded(val message: String) : AppError
    data class RateLimited(val retryAfterMillis: Long?) : AppError
    data class InvalidResponse(val message: String) : AppError
    data class Storage(val message: String, val cause: Throwable? = null) : AppError
    data class Security(val message: String, val cause: Throwable? = null) : AppError
    data class NotFound(val message: String) : AppError
    data class DocumentCorrupted(val message: String) : AppError
    data class DocumentProtected(val message: String = "Document is password protected") : AppError
    data class PermissionRevoked(val message: String = "Access to the document was revoked") : AppError
    data class FeatureUnavailable(val message: String) : AppError
    data class Unknown(val message: String, val cause: Throwable? = null) : AppError
}

/** Converts a throwing block into an [AppResult], catching only [Exception]. */
inline fun <T> runCatchingApp(block: () -> T): AppResult<T> = try {
    AppResult.Ok(block())
} catch (e: Exception) {
    AppResult.Err(AppError.Unknown(e.message ?: e::class.java.simpleName, e))
}