# SonnikToPower privacy and permissions

From version 1.59 · [Русский](privacy.md)

You can log workouts offline without an account. There are no ads or analytics. The app stores
workouts, exercises, sets, body weight, measurements, notes and watch data in its private database
on this device. Preferences are stored separately. By default anyone who can unlock your phone can open the log.

## Protection from 1.60

Enable app lock in Settings to require authentication on launch and after leaving the app.
Android 8–10 uses your device PIN, password or pattern. Android 11 and later also support
strong biometrics. If you remove your device lock, set one up again in Android to sign in.
The app receives no credentials or biometric data. Android blocks screenshots while app lock
is enabled. This protects the interface. It does not encrypt the database or restrict widgets,
notifications or other apps with permission to read summaries.

Use “Save with a password (.stp)” for a one-time encrypted JSON export. Lost passwords cannot
be recovered. Use “Restore from file” to open the backup. Automatic backups, the previous
local backup and the undo copy remain unencrypted.

Diagnostics shows the app version and build, Android API level, notification and backup status.
Only “Copy report” puts this information on the system clipboard.

## Moving or removing your data

1. Before switching phones, export JSON or .stp from Settings. Check the date and entry counts in the
   restore preview on the new phone. CSV is for spreadsheets and cannot restore a log.
2. JSON includes workouts, equipment, templates, goals (from 1.61), measurements and watch data, including charts.
   The Garmin key and token are excluded. Both JSON and CSV are unencrypted. Store them privately.
   The provider you choose in the system file picker may upload the file to the cloud.
3. Android Auto Backup is disabled from version 1.59. The app also asks Android to exclude its
   data from device transfers. Manufacturer tools can behave differently. Check your device
   settings for system backups of older versions.
4. Turn off automatic backups in the app before deleting external copies. Delete the files from
   your chosen storage provider, including the SonnikToPower folder on Google Drive, and empty
   the trash. Disconnecting a provider leaves existing files in place.
5. The app keeps one local copy of the previous log for undoing a restore. You can delete this
   copy in the backup settings. Clear app storage in Android or uninstall to remove the entire
   local log and preferences. Exported files and copies already shared with others remain.
6. Before overwriting a linked file, the app keeps one previous copy locally. Restore or
   delete it in Settings. If the file changed elsewhere or was linked before 1.59, select
   it again to review the contents or create a new file.

## Watch data

Disconnecting Garmin stops sync and removes the key and token from this phone. Imported data stays.
You can revoke the key in Garmin Connect.

In Data and privacy, choose Erase watch data and review the selection. This also disconnects
Garmin and removes daily metrics, sleep, activities, charts, heart rate zones and workout links.
Your workouts, sets, body weight in the training log and measurements stay.

Heart rate, watch duration, workout calories and the maximum heart rate setting can come from
imports or manual entries. The app keeps them by default. A separate checkbox clears those
fields across **all** workouts, including manual entries.

Erasing local data leaves Garmin Connect and earlier backups intact. Autosave will update the
linked file on its next write. Restoring an old backup or reconnecting Garmin can bring data back.
The request counter and waiting period imposed by Garmin are retained.

## Sharing and Android permissions

Apps signed with the same certificate and granted `com.sonnik.ecosystem.permission.READ_DATA`
can read workout summaries, body weight, records, muscle load and recovery through the
[ecosystem interface](ecosystem). You choose when to export data and share cards with other apps.

| Permission | Purpose |
|---|---|
| `USE_BIOMETRIC` | System authentication for optional app lock. |
| `POST_NOTIFICATIONS`, `VIBRATE` | Rest timer alerts and reminders. The in-app countdown works without notifications. |
| `SCHEDULE_EXACT_ALARM` through Android 12L, `USE_EXACT_ALARM` from Android 13 | Time the end of a rest period. When exact alarms are unavailable the app uses an inexact alarm. |
| `RECEIVE_BOOT_COMPLETED` | Reschedule active timers and reminders after a restart. |
| `WAKE_LOCK`, `FOREGROUND_SERVICE`, `ACCESS_NETWORK_STATE` | AndroidX WorkManager background jobs. Network status permission does not grant internet access. |
| `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Internal AndroidX permission protecting event receivers. |
| `INTERNET`, `REQUEST_INSTALL_PACKAGES` | Full build only. Network features and handing an update to the Android installer when you choose to install it. |

## Online services in the full build

- GitHub receives version checks and APK download requests. You can disable update checks in Settings.
- When you sign in and enable Google Drive backups, the app retains up to ten JSON backups.
  It checks for changes every 12 hours. You can revoke access in your Google account.
- After you supply your personal key, the app requests activities, workout files, heart rate,
  sleep, weight and daily metrics from Garmin Connect. Android Keystore protects the key and token.
- These services may see your IP address and request details. See the privacy policies for
  [GitHub](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement),
  [Google](https://policies.google.com/privacy) and [Garmin](https://www.garmin.com/privacy/).

The `fdroid` build has no `INTERNET` permission. External storage providers and browsers operate
under their own policies.

The [issue tracker](https://github.com/Sonnik73/SonnikToPoer/issues) is public.
Please keep keys, training files and personal health information out of reports.
