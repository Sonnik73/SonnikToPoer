package com.sonnik.topower.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sonnik.topower.R
import com.sonnik.topower.ui.common.SectionCard
import com.sonnik.topower.ui.common.CardHeading

/** Google Диск в сборке для F-Droid: только копия файлом через окно «Сохранить в…», без входа в Google. */
@Composable
fun DriveBackupSettings() {
    SectionCard {
        CardHeading(stringResource(R.string.drive_title))
        FileBackupSection()
    }
}
