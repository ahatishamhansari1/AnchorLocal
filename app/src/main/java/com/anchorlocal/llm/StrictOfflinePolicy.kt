package com.anchorlocal.llm

import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Interceptor
import okhttp3.Response

class StrictOfflineException(message: String) : IOException(message)

/**
 * Single source of truth for Strict Offline Mode.
 * When enabled, [StrictOfflineInterceptor] deterministically rejects every outbound OkHttp call.
 */
class StrictOfflinePolicy(
    initialEnabled: Boolean,
    private val onPersist: (Boolean) -> Unit = {},
) {
    private val _enabled = MutableStateFlow(initialEnabled)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _blockedRequestCount = MutableStateFlow(0)
    val blockedRequestCount: StateFlow<Int> = _blockedRequestCount.asStateFlow()

    fun isEnabled(): Boolean = _enabled.value

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        onPersist(value)
    }

    fun toggle() {
        setEnabled(!_enabled.value)
    }

    internal fun recordBlockedRequest() {
        _blockedRequestCount.update { it + 1 }
    }
}

class StrictOfflineInterceptor(
    private val policy: StrictOfflinePolicy,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (policy.isEnabled()) {
            policy.recordBlockedRequest()
            throw StrictOfflineException(
                "Blocked outbound request to ${chain.request().url.host}: Strict Offline Mode is enabled.",
            )
        }
        return chain.proceed(chain.request())
    }
}
