package it.andrea.polizzalinear

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Controllo automatico in background. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        return try {
            store.lastOutcome = SyncRunner.run(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConsentRequiredException) {
            store.lastOutcome = "Autorizzazione Google scaduta: tocca \"Controlla ora\"."
            Alerts.consentNeeded(applicationContext)
            Result.failure()
        } catch (e: Exception) {
            store.lastOutcome = "Errore: ${e.message}"
            val temporary = if (e is HttpException) e.code == 429 || e.code >= 500 else e is IOException
            if (temporary && runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val HOURS = 6L
        private const val WORK_NAME = "controllo-giornaliero"

        fun setEnabled(context: Context, enabled: Boolean) {
            val workManager = WorkManager.getInstance(context)
            if (!enabled) {
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(HOURS, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
