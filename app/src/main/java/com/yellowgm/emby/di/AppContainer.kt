package com.yellowgm.emby.di

import android.content.Context
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.RetryInterceptor
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaLibraryDataCache
import com.yellowgm.emby.data.SessionStore
import com.yellowgm.emby.data.offline.OfflineDownloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class AppContainer(context: Context, scope: CoroutineScope) {
    private val applicationContext = context.applicationContext

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
        coerceInputValues = true
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(com.yellowgm.emby.data.SmartDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        // Bound concurrency so a burst of thumbnail/list requests is not mistaken for
        // a flood by reverse proxies.
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 6; maxRequestsPerHost = 4 })
        .addInterceptor(RetryInterceptor())
        .build()

    /** Kept in sync with the repository so the API layer can mirror identity headers. */
    private val sessionHolder = java.util.concurrent.atomic.AtomicReference<com.yellowgm.emby.data.Session?>(null)
    private val api = EmbyApi(httpClient, json, sessionHolder::get, appContext = applicationContext)
    private val store = SessionStore(applicationContext)

    private val mediaDataCache = MediaLibraryDataCache(File(applicationContext.cacheDir, "media-library-data"), json)
    val repository = EmbyRepository(api, store, scope, httpClient, sessionHolder, mediaDataCache)
    private val imageCacheExpiryManager = ImageCacheExpiryManager(applicationContext, repository, scope)
    internal val downloads = OfflineDownloads(applicationContext, repository, api, httpClient, json, scope)
}
