package com.yellowgm.emby.di

import android.content.Context
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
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
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val api = EmbyApi(httpClient, json)
    private val store = SessionStore(applicationContext)

    val repository = EmbyRepository(api, store, scope, httpClient)
}
