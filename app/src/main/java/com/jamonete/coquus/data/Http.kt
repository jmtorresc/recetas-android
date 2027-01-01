package com.jamonete.coquus.data

import com.jamonete.coquus.BuildConfig
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Problem
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import okio.buffer
import okio.sink

fun httpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    // La API no redirige: seguir una redirección sería llevar el token a otro sitio
    .followRedirects(false)
    .addInterceptor { chain ->
        val request = chain.request().newBuilder().header("User-Agent", "Coquus/${BuildConfig.VERSION_NAME} (Android)")
        chain.proceed(request.build())
    }
    .build()

/** Lo que ha contestado el servidor, ya leído. */
class Answer(val status: Int, val etag: String?, val body: String)

/** Hace la petición y lee la respuesta. Un 304 es una respuesta; un error, una [ApiException]. */
suspend fun OkHttpClient.fetch(request: Request): Answer = try {
    newCall(request).executeAsync().use { response ->
        val body = withContext(Dispatchers.IO) { response.body.string() }
        if (!response.isSuccessful && response.code != 304) throw failure(response, body)
        Answer(response.code, response.header("ETag"), body)
    }
} catch (e: IOException) {
    throw ApiException.Network(e)
}

/** Hace la petición y deja en [into] lo que conteste, sin tenerlo entero en memoria. Un error es una [ApiException]. */
suspend fun OkHttpClient.download(request: Request, into: File) {
    try {
        newCall(request).executeAsync().use { response ->
            withContext(Dispatchers.IO) {
                if (!response.isSuccessful) throw failure(response, response.body.string())
                into.sink().buffer().use { it.writeAll(response.body.source()) }
            }
        }
    } catch (e: IOException) {
        throw ApiException.Network(e)
    }
}

/** Lo que no venga de la API (un proxy, por ejemplo) no trae el error descrito. */
private fun failure(response: Response, body: String): ApiException {
    val problem = runCatching { AppJson.decodeFromString<Problem>(body) }.getOrNull()
    return ApiException.Http(response.code, problem?.code, problem?.detail, problem?.errors.orEmpty())
}

/** Entiende una respuesta. Lo que no encaje es una [ApiException] más, no un fallo de la aplicación. */
suspend inline fun <reified T> Answer.parse(): T = parse(serializer<T>())

suspend fun <T> Answer.parse(serializer: KSerializer<T>): T = withContext(Dispatchers.Default) {
    try {
        AppJson.decodeFromString(serializer, body)
    } catch (e: IllegalArgumentException) {
        throw ApiException.Unreadable(e)
    }
}
