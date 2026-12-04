package com.fabledsword.minstrel.models

import com.fabledsword.minstrel.api.BaseUrlInterceptor
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CoverUrlsTest {
    // A cover is fetched through the placeholder host, which BaseUrlInterceptor
    // rewrites to the live server and AuthCookieInterceptor signs; any other
    // host would load without the session. A blank id has no picture.
    @Test
    fun `covers and artist images go through the host the interceptors rewrite`() {
        assertEquals(BaseUrlInterceptor.PLACEHOLDER_HOST, albumCoverPath("a1").toHttpUrl().host)
        assertEquals(BaseUrlInterceptor.PLACEHOLDER_HOST, artistImagePath("r1").toHttpUrl().host)
        assertEquals("", albumCoverPath(""))
        assertEquals("", artistImagePath(""))
    }
}
