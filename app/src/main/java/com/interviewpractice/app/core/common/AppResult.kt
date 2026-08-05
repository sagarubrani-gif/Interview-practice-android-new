package com.interviewpractice.app.core.common

/**
 * Result wrapper used at repository and use-case boundaries. Keeping failures in the return type
 * rather than as thrown exceptions means the UI layer has to handle them explicitly.
 */
sealed interface AppResult<out T> {

    data class Success<out T>(val data: T) : AppResult<T>

    data class Failure(val error: AppError) : AppResult<Nothing>

    data object Loading : AppResult<Nothing>
}

/** Recoverable failures the UI is expected to render meaningfully. */
sealed interface AppError {

    /** No connectivity, DNS failure, timeout. */
    data class Network(val cause: Throwable? = null) : AppError

    /**
     * Provider returned a non-2xx status.
     *
     * [detail] carries the provider's own error message where one could be parsed out of the
     * response body. Surfacing it matters: "404" alone is indistinguishable between a retired
     * model, a wrong endpoint and a key without access, whereas the provider almost always says
     * which it was.
     */
    data class Http(val code: Int, val body: String? = null, val detail: String? = null) : AppError

    /** Provider rejected the credentials. */
    data object Unauthorized : AppError

    /** Provider is rate limited; [retryAfterSeconds] when the response supplied one. */
    data class RateLimited(
        val retryAfterSeconds: Long? = null,
        val detail: String? = null,
    ) : AppError

    /** Response body could not be parsed into the expected shape. */
    data class Serialization(val cause: Throwable? = null) : AppError

    /** A required permission was denied by the user. */
    data class PermissionDenied(val permission: String) : AppError

    // Authentication failures. Deliberately enumerated rather than passed through as provider
    // strings so the UI controls the wording and it stays translatable.

    /** Email/password combination was not accepted, or no such account exists. */
    data object InvalidCredentials : AppError

    /** Sign-up attempted with an email that already has an account. */
    data object EmailAlreadyInUse : AppError

    /** Password did not meet the provider's minimum strength requirements. */
    data object WeakPassword : AppError

    /** Email address was malformed. */
    data object InvalidEmail : AppError

    /** Too many attempts from this device; the provider has temporarily blocked requests. */
    data object TooManyAttempts : AppError

    /** User dismissed the credential sheet. Not worth surfacing as an error. */
    data object Cancelled : AppError

    /** No Google account is available on the device to offer. */
    data object NoGoogleAccount : AppError

    data class Unknown(val cause: Throwable? = null) : AppError
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(data))
    is AppResult.Failure -> this
    AppResult.Loading -> AppResult.Loading
}

fun <T> AppResult<T>.dataOrNull(): T? = (this as? AppResult.Success)?.data
