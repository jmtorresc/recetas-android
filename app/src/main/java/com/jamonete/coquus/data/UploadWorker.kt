package com.jamonete.coquus.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jamonete.coquus.RecetasApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/** Sube las fotos que queden ([Uploads]) cuando hay conexión, también con la aplicación cerrada. */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as RecetasApplication).graph
        // Puede ser lo primero que hace la aplicación
        graph.session.state.first { it != Session.State.Loading }
        return if (graph.uploads.run()) Result.success() else Result.retry()
    }

    companion object {
        /** En lugar del que hubiera esperando: el siguiente intento es ya. */
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("photos", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
