package com.sonnik.topower.fit

import java.io.ByteArrayOutputStream

/** Секунды времени FIT (от 31.12.1989) для epoch millis. */
internal fun fitSeconds(epochMs: Long): Long = epochMs / 1000 - 631_065_600L

/** Базовые типы FIT, которые встречаются в тестах. */
internal const val FIT_ENUM = 0x00
internal const val FIT_UINT8 = 0x02
internal const val FIT_UINT16 = 0x84
internal const val FIT_UINT32 = 0x86

/** Номера сообщений: session, record, event, split. */
internal const val MSG_SESSION = 18
internal const val MSG_RECORD = 20
internal const val MSG_EVENT = 21
internal const val MSG_SPLIT = 49

/** Поля session и record, которые читает декодер: (номер, размер, тип). */
internal val SESSION_FIELDS = listOf(
    Triple(253, 4, FIT_UINT32), Triple(2, 4, FIT_UINT32), Triple(7, 4, FIT_UINT32),
    Triple(11, 2, FIT_UINT16), Triple(16, 1, FIT_UINT8), Triple(17, 1, FIT_UINT8),
)
internal val RECORD_FIELDS = listOf(Triple(253, 4, FIT_UINT32), Triple(3, 1, FIT_UINT8))

/**
 * Сборка маленького FIT-файла для тестов: заголовок, описания сообщений и записи.
 * Контрольные суммы не считаются — декодер их не проверяет.
 */
internal class FitTestFile(private val bigEndian: Boolean = false) {
    private val out = ByteArrayOutputStream()

    /** Размеры полей по локальному номеру сообщения — из последнего его описания. */
    private val sizes = HashMap<Int, List<Int>>()

    init {
        out.write(14)
        out.write(0x20) // версия протокола
        out.write(0x64)
        out.write(0x07) // версия профиля 16.67
        ".FIT".toByteArray(Charsets.US_ASCII).forEach { out.write(it.toInt()) }
        repeat(6) { out.write(0) } // контрольные суммы файла и заголовка
    }

    fun definition(local: Int, global: Int, vararg fields: Triple<Int, Int, Int>) =
        definition(local, global, fields.toList(), emptyList())

    /** [dev] — developer-поля парами (номер, размер); декодер их только пропускает. */
    fun definition(local: Int, global: Int, fields: List<Triple<Int, Int, Int>>, dev: List<Pair<Int, Int>>) {
        val twoByteHeader = local > 15
        out.write(0x40 or (if (twoByteHeader) 0x10 else local) or (if (dev.isNotEmpty()) 0x20 else 0))
        if (twoByteHeader) out.write(local)
        out.write(0) // reserved
        out.write(if (bigEndian) 1 else 0)
        if (bigEndian) {
            out.write(global shr 8)
            out.write(global and 0xFF)
        } else {
            out.write(global and 0xFF)
            out.write(global shr 8)
        }
        out.write(fields.size)
        fields.forEach { (num, size, base) ->
            out.write(num)
            out.write(size)
            out.write(base)
        }
        if (dev.isNotEmpty()) {
            out.write(dev.size)
            dev.forEach { (num, size) ->
                out.write(num)
                out.write(size)
                out.write(0) // индекс developer-данных
            }
        }
        sizes[local] = fields.map { it.second }
    }

    /** Запись сообщения; [values] — по значению на поле, null — «значения нет» (все биты единицы). */
    fun data(local: Int, vararg values: Long?) = data(local, values.toList())

    fun data(local: Int, values: List<Long?>, devBytes: Int = 0) {
        val fieldSizes = sizes.getValue(local)
        check(values.size == fieldSizes.size) { "expected ${fieldSizes.size} values for local message $local" }
        if (local > 15) {
            out.write(0x10)
            out.write(local)
        } else {
            out.write(local)
        }
        values.forEachIndexed { index, value ->
            val size = fieldSizes[index]
            val raw = value ?: ((1L shl (size * 8)) - 1)
            val order = if (bigEndian) size - 1 downTo 0 else 0 until size
            for (i in order) out.write(((raw shr (i * 8)) and 0xFF).toInt())
        }
        repeat(devBytes) { out.write(0x5A) }
    }

    fun build(): ByteArray {
        out.write(0)
        out.write(0) // контрольная сумма файла
        return out.toByteArray()
    }
}

/** Файл тренировки с пульсом по секунде: [heartRate] — отсчёты от момента [start]. */
internal fun fitFileWithHeartRate(start: Long, heartRate: List<Int>, avgHr: Int = 128, maxHr: Int = 165, calories: Int = 431): ByteArray =
    FitTestFile().apply {
        definition(0, MSG_SESSION, *SESSION_FIELDS.toTypedArray())
        data(0, fitSeconds(start + heartRate.size * 1000L), fitSeconds(start), heartRate.size * 1000L, calories.toLong(), avgHr.toLong(), maxHr.toLong())
        definition(1, MSG_RECORD, *RECORD_FIELDS.toTypedArray())
        heartRate.forEachIndexed { second, bpm -> data(1, fitSeconds(start + second * 1000L), bpm.toLong()) }
    }.build()
