package com.jamonete.coquus

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.jamonete.coquus.data.AnySize
import com.jamonete.coquus.data.SyncWorker
import okio.Path.Companion.toOkioPath

class RecetasApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.start()
        SyncWorker.schedule(this)
    }

    /** Las fotos, con el mismo cliente que la API pero sin el token: sus direcciones no lo piden. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(AnySize())
            add(OkHttpNetworkFetcherFactory(callFactory = { graph.http }))
        }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("coil3_disk_cache").toOkioPath()).maxSizeBytes(PHOTOS_SIZE).build() }
        .crossfade(true)
        .build()

    private companion object {
        /** Lo que ocupan como mucho las fotos. Al pasarse se van las que hace más que no se ven. */
        const val PHOTOS_SIZE = 300L * 1024 * 1024
    }
}
