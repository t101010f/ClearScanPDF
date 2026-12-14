package com.clearscanner.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.imaging.OpenCvInitializer
import com.clearscanner.app.work.TrashPurgeWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class ClearScannerApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var settingsRepository: SettingsRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        OpenCvInitializer.ensureInitialized()
        appScope.launch {
            settingsRepository.settings.map { it.trashAutoDelete }.distinctUntilChanged().collect { enabled ->
                val workManager = WorkManager.getInstance(this@ClearScannerApp)
                if (enabled) {
                    workManager.enqueueUniquePeriodicWork(
                        TrashPurgeWorker.UNIQUE_WORK_NAME,
                        ExistingPeriodicWorkPolicy.KEEP,
                        PeriodicWorkRequestBuilder<TrashPurgeWorker>(1, TimeUnit.DAYS).build()
                    )
                } else {
                    workManager.cancelUniqueWork(TrashPurgeWorker.UNIQUE_WORK_NAME)
                }
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
