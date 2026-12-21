package com.sonnik.topower

import android.content.Context
import com.sonnik.topower.backup.BackupStore
import com.sonnik.topower.backup.DriveAuth
import com.sonnik.topower.backup.DriveRest
import com.sonnik.topower.garmin.GarminApi
import com.sonnik.topower.garmin.GarminAuth
import com.sonnik.topower.garmin.HttpGarminApi
import com.sonnik.topower.garmin.KeystoreSecrets
import com.sonnik.topower.garmin.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Сборка full (GitHub, IzzyOnDroid): вход в Google Диск, проверка обновлений и синхронизация с Garmin. */
object Flavor {
    /** Проверять обновления на GitHub — у F-Droid обновлениями занимается его клиент. */
    const val UPDATE_CHECKS = true

    const val DRIVE_SIGN_IN = true

    /** Синхронизация с Garmin Connect — только в сборке с сетью. */
    const val GARMIN = true

    /** Копии по датам на Google Диске с токеном входа в Google. */
    fun driveStore(context: Context): suspend () -> BackupStore = {
        val token = withContext(Dispatchers.IO) { DriveAuth.tokenBlocking(context) }
        DriveRest(token, context.getString(R.string.drive_sign_in_again))
    }

    /** Ключ и токен Garmin — в настройках, зашифрованных ключом из Android Keystore. */
    fun garminSecrets(context: Context): SecretStore = KeystoreSecrets(context)

    fun garminApi(secrets: SecretStore): GarminApi =
        HttpGarminApi(GarminAuth(secrets) { key -> HttpGarminApi.requestToken(key) })
}
