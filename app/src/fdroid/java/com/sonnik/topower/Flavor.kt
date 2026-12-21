package com.sonnik.topower

import android.content.Context
import com.sonnik.topower.backup.BackupStore
import com.sonnik.topower.garmin.GarminApi
import com.sonnik.topower.garmin.SecretStore

/**
 * Сборка для F-Droid: без сервисов Google Play и без сети. Входа в Google и проверки обновлений нет —
 * обновляет клиент F-Droid, а копию на Google Диск можно хранить файлом через окно «Сохранить в…».
 * Синхронизации с Garmin тоже нет: ей нужен Personal API в сети.
 */
object Flavor {
    const val UPDATE_CHECKS = false

    const val DRIVE_SIGN_IN = false

    const val GARMIN = false

    fun driveStore(context: Context): suspend () -> BackupStore = {
        throw UnsupportedOperationException("Google sign-in is not available in the F-Droid build")
    }

    fun garminSecrets(context: Context): SecretStore =
        throw UnsupportedOperationException("Garmin sync is not available in the F-Droid build")

    fun garminApi(secrets: SecretStore): GarminApi =
        throw UnsupportedOperationException("Garmin sync is not available in the F-Droid build")
}
