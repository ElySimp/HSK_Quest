package com.faldo.hsk_quest.data.remote

import com.faldo.hsk_quest.data.local.TokenManager
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Attaches "Authorization: Bearer <token>" to every request when a token is stored.
 * Auth endpoints are skipped so stale tokens never interfere with login/register.
 */
class AuthInterceptor(private val tokenManager: TokenManager) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.encodedPath.contains("/api/auth/")) {
            return chain.proceed(request)
        }
        // Hydrate lazily on OkHttp's worker thread if process death restored a screen before warm-up finished.
        if (!tokenManager.hasLoadedFromDisk && tokenManager.cachedToken == null) {
            runCatching { runBlocking { tokenManager.load() } }
        }
        val token = tokenManager.cachedToken
        if (token.isNullOrBlank()) {
            return chain.proceed(request)
        }
        val authed = request.newBuilder()
            .header("Authorization", "Bearer $token")
            .build()
        val response = chain.proceed(authed)
        if (response.code == 401) {
            SessionEventBus.emitSessionExpired()
        }
        return response
    }
}
