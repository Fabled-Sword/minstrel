package com.fabledsword.minstrel.update.data

import android.content.Context
import com.fabledsword.minstrel.BuildConfig
import com.fabledsword.minstrel.update.api.ClientVersionApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import java.io.File
import java.io.IOException
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {
    /**
     * The download goes through the shared [OkHttpClient] so it inherits the
     * auth cookie and the BaseUrlInterceptor host rewrite (apkUrl is
     * server-relative, e.g. `/api/client/apk`). A refusal, such as the
     * server's one-download-a-minute limit, reads as an IOException, which
     * the repository reports and the fetch worker retries after a backoff.
     */
    @Provides
    @Singleton
    fun provideUpdateRepository(
        @ApplicationContext context: Context,
        retrofit: Retrofit,
        okHttpClient: OkHttpClient,
    ): UpdateRepository =
        UpdateRepository(
            api = retrofit.create(ClientVersionApi::class.java),
            apk =
                ApkSource { apkUrl ->
                    withContext(Dispatchers.IO) {
                        val request = Request.Builder().url("http://placeholder.invalid$apkUrl").build()
                        val response = okHttpClient.newCall(request).execute()
                        if (!response.isSuccessful) {
                            response.close()
                            throw IOException("Download failed: HTTP ${response.code}")
                        }
                        response.body ?: throw IOException("Empty download body")
                    }
                },
            dir = File(context.cacheDir, "update"),
            installedCode = BuildConfig.VERSION_CODE.toLong(),
            installedName = BuildConfig.VERSION_NAME,
            offers = !BuildConfig.DEBUG,
            legacyApk = File(context.cacheDir, "minstrel-update.apk"),
        )
}
