package com.fabledsword.minstrel.api

import com.fabledsword.minstrel.auth.AuthStore
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Attaches the session cookie from [AuthStore] to Minstrel-server
 * requests (waiting for the stored one to load at launch), captures
 * Set-Cookie from successful responses (login flow), and signs out when
 * the server refuses the cookie a request carried.
 *
 * Scoped to the [BaseUrlInterceptor.PLACEHOLDER_HOST] sentinel host
 * the same way BaseUrlInterceptor is. The shared OkHttpClient also
 * serves Coil's image fetches to external hosts such as
 * artwork.musicbrainz.org and coverartarchive.org; unscoped, this
 * would hand the session identifier to third-party logging, and a 401
 * from any of those hosts would sign the user out of Minstrel.
 */
@Singleton
class AuthCookieInterceptor
    @Inject
    constructor(
        private val authStore: AuthStore,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val original = chain.request()
            if (original.url.host != BaseUrlInterceptor.PLACEHOLDER_HOST) {
                // External request — no Minstrel session cookie attached,
                // and a 401 from this host does NOT clear the user's
                // session. Pass through untouched.
                return chain.proceed(original)
            }
            val cookie = authStore.sessionCookieForRequest()
            val request =
                original
                    .newBuilder()
                    .apply {
                        if (!cookie.isNullOrEmpty()) header("Cookie", cookie)
                    }.build()

            val response = chain.proceed(request)

            if (response.code == HTTP_UNAUTHORIZED) {
                // Only a refusal of the cookie this request carried ends the
                // session. A request sent without one says nothing about the
                // stored login, and a refusal of an older cookie must not
                // discard one a sign-in has stored since.
                if (!cookie.isNullOrEmpty()) authStore.dropRejectedSessionCookie(cookie)
            } else if (response.isSuccessful) {
                // Capture the first Set-Cookie pair on login; subsequent
                // responses that include Set-Cookie keep the store fresh.
                response.headers("Set-Cookie").firstOrNull()?.let { sc ->
                    val firstPair = sc.substringBefore(';')
                    if (firstPair.isNotBlank()) authStore.setSessionCookie(firstPair)
                }
            }
            return response
        }

        private companion object {
            const val HTTP_UNAUTHORIZED = 401
        }
    }
