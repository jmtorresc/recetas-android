package com.jamonete.coquus.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.jamonete.coquus.RecetasApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Sincroniza ([Sync]) con la aplicación cerrada: manda lo que se cambió sin conexión en cuanto la haya y, de vez en
 * cuando, trae lo que hayan cambiado los demás, para que esté todo si después falta.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as RecetasApplication).graph
        // Puede ser lo primero que hace la aplicación
        val session = graph.session.state.first { it != Session.State.Loading }
        if (session is Session.State.SignedOut) return Result.success()
        val whole = inputData.getBoolean(WHOLE, false)
        val failure = graph.sync.run(whole)
        if (whole) graph.photoCache.fetchMissing()
        return if (failure == null || failure is ApiException.SignedOut) Result.success() else Result.retry()
    }

    companion object {
        private const val WHOLE = "whole"

        /** Para mandar lo pendiente. Si ya estaba encargado, sigue como estaba. */
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("changes", ExistingWorkPolicy.KEEP, request)
        }

        /** Para recibir, cada [HOURS] horas. */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true)
            val request = PeriodicWorkRequestBuilder<SyncWorker>(HOURS, TimeUnit.HOURS)
                .setConstraints(constraints.build())
                .setInputData(workDataOf(WHOLE to true))
                // La primera vez ya lo hace la aplicación, que está abierta
                .setInitialDelay(HOURS, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        private const val HOURS = 6L
    }
}
