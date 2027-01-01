package com.jamonete.coquus.data

import android.content.Context
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.BlackholeDecoder
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.jamonete.coquus.core.Photo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Una foto del servidor, para llenar [pixels] de ancho. */
data class SizedPhoto(val photo: Photo, val pixels: Int)

/** Si no se puede traer una foto del tamaño que hace falta, vale otro que ya se tenga: el más grande. */
class AnySize : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val (photo, pixels) = chain.request.data as? SizedPhoto ?: return chain.proceed()
        val result = chain.withRequest(chain.request.newBuilder().data(photo.urlFor(pixels)).build()).proceed()
        if (result !is ErrorResult) return result
        for (url in photo.urls.run { listOf(large, medium, small) }) {
            val request = chain.request.newBuilder().data(url).networkCachePolicy(CachePolicy.DISABLED).build()
            chain.withRequest(request).proceed().let { if (it is SuccessResult) return it }
        }
        return result
    }
}

/**
 * Las fotos que se guardan en el dispositivo, que son las que guarda Coil: su contenido no cambia nunca
 * (docs/api.md#fotos), así que no caducan.
 */
class PhotoCache(private val context: Context, private val recipes: RecipeRepository, private val network: DeviceNetwork) {
    private val fetching = Mutex()
    private val loader get() = SingletonImageLoader.get(context)

    /**
     * Trae, de una en una, las pequeñas que falten, también las que nadie ha visto aún: sin conexión, cada receta
     * tiene alguna que enseñar. No con una red en la que se pague por lo que se usa.
     */
    suspend fun fetchMissing(): Unit = fetching.withLock {
        for (photo in recipes.photos()) {
            if (network.isMetered) return@withLock
            val url = photo.urls.small
            if (isKept(url)) continue
            val request = ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED)
                .decoderFactory(BlackholeDecoder.Factory()).build()
            val result = loader.execute(request)
            // Una que ya no existe no impide pedir las demás
            if (result is ErrorResult && result.throwable !is HttpException) return@withLock
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    private suspend fun isKept(url: String) = withContext(Dispatchers.IO) { loader.diskCache?.openSnapshot(url)?.use { true } ?: false }

    /** Al cerrar la sesión. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }
}
