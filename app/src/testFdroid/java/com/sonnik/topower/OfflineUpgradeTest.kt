package com.sonnik.topower

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import com.sonnik.topower.backup.BackupWorker
import com.sonnik.topower.backup.FileBackupWorker
import com.sonnik.topower.garmin.GarminWorker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class OfflineUpgradeTest {
    @Test fun eraseAlsoForgetsCredentialsLeftByFull() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        val sync = app.getSharedPreferences("garmin", Context.MODE_PRIVATE)
        val keys = app.getSharedPreferences("garmin_secrets", Context.MODE_PRIVATE)
        sync.edit().putBoolean("has_key", true).apply()
        keys.edit().putString("api_key", "test").putString("token", "test").putString("token_expires", "test").apply()
        kotlinx.coroutines.runBlocking { app.garmin.eraseWatchData(false) }
        assertFalse(sync.getBoolean("has_key", true))
        assertTrue(keys.all.isEmpty())
    }

    @Test fun switchFromFullRemovesNetworkWorkButKeepsFileBackups() {
        val app = ApplicationProvider.getApplicationContext<SonnikApp>()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        val manager = WorkManager.getInstance(app)
        fun active(name: String) = manager.getWorkInfosForUniqueWork(name).get(10, TimeUnit.SECONDS)
            .any { !it.state.isFinished }

        // Настройки и очередь, оставшиеся после установки fdroid поверх full.
        app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().putBoolean("connected", true).apply()
        app.getSharedPreferences("garmin", Context.MODE_PRIVATE).edit().putBoolean("has_key", true).apply()
        BackupWorker.schedule(app)
        GarminWorker.schedule(app)
        GarminWorker.requestSoon(app)
        FileBackupWorker.schedule(app)
        val networkJobs = listOf("drive-backup", "garmin-periodic", "garmin-soon")
        networkJobs.forEach { assertTrue(it, active(it)) }

        app.restoreBackgroundWork()

        networkJobs.forEach { assertFalse(it, active(it)) }
        assertTrue(active("file-backup-periodic"))
        assertTrue(app.driveBackup.state.value.connected)
    }
}
