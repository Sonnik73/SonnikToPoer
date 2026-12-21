package com.sonnik.topower.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sonnik.topower.domain.Muscle

@Database(
    entities = [
        ExerciseEntity::class,
        WorkoutEntity::class,
        WorkoutExerciseEntity::class,
        SetEntity::class,
        TemplateEntity::class,
        TemplateExerciseEntity::class,
        EquipmentEntity::class,
        MeasurementEntity::class,
        HrCurveEntity::class,
        HealthDayEntity::class,
        WatchActivityEntity::class,
        DayCurveEntity::class,
        GoalEntity::class,
    ],
    version = 11,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        const val NAME = "sonnik_to_power.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}

/** v2: инвентарь, тип инвентаря у упражнения, выбранный снаряд в подходе. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `equipment` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`type` TEXT NOT NULL, `weight` REAL, `minResistance` REAL, `maxResistance` REAL, " +
                "`color` INTEGER, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `equipmentType` TEXT")
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `bandAssist` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `sets` ADD COLUMN `equipmentId` TEXT")
        db.execSQL("ALTER TABLE `sets` ADD COLUMN `equipment2Id` TEXT")
        db.execSQL("ALTER TABLE `sets` ADD COLUMN `pair` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `sets` ADD COLUMN `bandMin` REAL")
    }
}

/** v3: своё время отдыха у упражнения. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `restSec` INTEGER")
    }
}

/** v4: данные со смарт-часов у тренировки. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `workouts` ADD COLUMN `maxHeartRate` INTEGER")
        db.execSQL("ALTER TABLE `workouts` ADD COLUMN `avgHeartRate` INTEGER")
        db.execSQL("ALTER TABLE `workouts` ADD COLUMN `watchDurationSec` INTEGER")
        db.execSQL("ALTER TABLE `workouts` ADD COLUMN `calories` INTEGER")
    }
}

/** v5: основные мышцы упражнения и срок восстановления после упражнения. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `muscles` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `workout_exercises` ADD COLUMN `recoveryHours` INTEGER")
        // Уже созданным упражнениям проставляем мышцы по известным названиям.
        MUSCLES_BY_NAME.forEach { (name, muscles) ->
            db.execSQL(
                "UPDATE `exercises` SET `muscles` = ? WHERE `name` = ? AND `muscles` = ''",
                arrayOf<Any>(Muscle.format(muscles), name),
            )
        }
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `repMin` INTEGER")
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `repMax` INTEGER")
    }
}

/** v7: техника выполнения упражнения; тексты по умолчанию проставляет [Repository.seedDefaultsIfNeeded]. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `technique` TEXT NOT NULL DEFAULT ''")
    }
}

/** v8: замеры тела (обхваты в сантиметрах с датой). */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `measurements` (`id` TEXT NOT NULL, `takenAt` INTEGER NOT NULL, " +
                "`part` TEXT NOT NULL, `valueCm` REAL NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_takenAt` ON `measurements` (`takenAt`)")
    }
}

/** v9: привязка тренировок к активностям Garmin, секунды в зонах пульса, кривые пульса и дневные показатели. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `workouts` ADD COLUMN `garminActivityId` INTEGER")
        db.execSQL("ALTER TABLE `workouts` ADD COLUMN `hrZones` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `hr_curves` (`workoutId` TEXT NOT NULL, `startAt` INTEGER NOT NULL, " +
                "`stepMs` INTEGER NOT NULL, `bpm` TEXT NOT NULL, PRIMARY KEY(`workoutId`), " +
                "FOREIGN KEY(`workoutId`) REFERENCES `workouts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_hr_curves_workoutId` ON `hr_curves` (`workoutId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `health_days` (`date` TEXT NOT NULL, `sleepStartAt` INTEGER, " +
                "`sleepEndAt` INTEGER, `sleepSec` INTEGER, `deepSec` INTEGER, `lightSec` INTEGER, " +
                "`remSec` INTEGER, `awakeSec` INTEGER, `napSec` INTEGER, `sleepScore` INTEGER, " +
                "`restingHr` INTEGER, `avgStress` INTEGER, `bodyBatteryMax` INTEGER, `bodyBatteryEnd` INTEGER, " +
                "`hrv` INTEGER, `hrvStatus` TEXT, `steps` INTEGER, `activeKcal` INTEGER, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`date`))"
        )
    }
}

/**
 * Колонки, которые v10 добавляет к `health_days`, — «имя ТИП». Они должны совпадать с новыми
 * полями [HealthDayEntity]; это сверяет `MigrationTest`.
 */
val HEALTH_DAY_EXTRA_COLUMNS: List<String> = listOf(
    "sleepScores TEXT", "awakeCount INTEGER", "sleepHr INTEGER", "sleepStress INTEGER", "sleepSpo2 INTEGER",
    "sleepSpo2Min INTEGER", "sleepRespiration INTEGER", "sleepNeedMin INTEGER",
    "minHr INTEGER", "maxHr INTEGER", "hrvWeek INTEGER", "hrvBalancedLow INTEGER", "hrvBalancedHigh INTEGER",
    "maxStress INTEGER", "stressQualifier TEXT", "restStressMin INTEGER", "highStressMin INTEGER",
    "bodyBatteryMin INTEGER", "bodyBatteryLatest INTEGER", "bodyBatteryAtWake INTEGER", "bodyBatteryCharged INTEGER",
    "bodyBatteryDrained INTEGER",
    "stepGoal INTEGER", "distanceM INTEGER", "floorsUp INTEGER", "floorsDown INTEGER",
    "moderateMin INTEGER", "vigorousMin INTEGER", "sedentaryMin INTEGER", "activeMin INTEGER", "highlyActiveMin INTEGER",
    "restingKcal INTEGER", "totalKcal INTEGER", "spo2Avg INTEGER", "spo2Min INTEGER",
    "respirationAvg INTEGER", "respirationMin INTEGER", "respirationMax INTEGER", "waterMl INTEGER", "waterGoalMl INTEGER",
    "weightKg REAL", "bmi REAL", "bodyFatPct REAL", "muscleKg REAL",
    "fitnessAge REAL", "fitnessAgeGoal REAL", "fitnessAgeChrono INTEGER",
)

/** v10: все показатели часов за сутки, активности часов и кривые за день. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        HEALTH_DAY_EXTRA_COLUMNS.forEach { column ->
            val name = column.substringBefore(' ')
            db.execSQL("ALTER TABLE `health_days` ADD COLUMN `$name` ${column.substringAfter(' ')}")
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `watch_activities` (`id` INTEGER NOT NULL, `startAt` INTEGER NOT NULL, " +
                "`typeKey` TEXT NOT NULL, `name` TEXT, `elapsedSec` INTEGER, `movingSec` INTEGER, `distanceM` INTEGER, " +
                "`calories` INTEGER, `avgHr` INTEGER, `maxHr` INTEGER, `hrZones` TEXT, `elevationGainM` INTEGER, " +
                "`avgSpeedMps` REAL, `maxSpeedMps` REAL, `steps` INTEGER, `aerobicTe` REAL, `anaerobicTe` REAL, " +
                "`trainingLoad` REAL, `avgStress` INTEGER, `batteryDrained` INTEGER, `manual` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_activities_startAt` ON `watch_activities` (`startAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `day_curves` (`date` TEXT NOT NULL, `kind` INTEGER NOT NULL, " +
                "`startAt` INTEGER NOT NULL, `stepMs` INTEGER NOT NULL, `points` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`date`, `kind`))"
        )
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS goals (name TEXT NOT NULL PRIMARY KEY, baseline REAL NOT NULL, " +
                "target REAL NOT NULL, exerciseId TEXT, FOREIGN KEY(exerciseId) REFERENCES exercises(id) ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_goals_exerciseId ON goals(exerciseId)")
    }
}

val MIGRATIONS = arrayOf(
    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
    MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
)
