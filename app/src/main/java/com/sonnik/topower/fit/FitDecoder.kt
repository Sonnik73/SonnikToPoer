package com.sonnik.topower.fit

/** Что берётся из записи тренировки на часах. */
data class FitActivity(
    /** Начало, epoch millis. */
    val startTime: Long?,
    val elapsedSec: Double?,
    val avgHr: Int?,
    val maxHr: Int?,
    val calories: Int?,
    /** Отсчёты пульса по времени: epoch millis → уд/мин. */
    val heartRate: List<Pair<Long, Int>>,
)

/**
 * Минимальный читатель FIT — формата, в котором Garmin хранит запись тренировки, — без
 * сторонних библиотек. Нужен ради пульса по секундам: в сводке активности его нет.
 * Из файла берутся сообщения session (сводка тренировки) и record (отсчёты), остальное
 * пропускается. Повреждённый файл и устаревшие файлы со сжатыми временными метками дают null.
 */
object FitDecoder {
    private const val SESSION = 18
    private const val RECORD = 20

    /** Секунд между 1970-01-01 и началом отсчёта времени FIT (1989-12-31). */
    private const val FIT_EPOCH_OFFSET_SEC = 631_065_600L

    /** Описание сообщения: глобальный номер, порядок байтов и поля (номер, размер, тип). */
    private class Definition(val global: Int, val bigEndian: Boolean, val fields: IntArray, val devSizes: IntArray)

    private class Session(
        var start: Long? = null,
        var elapsed: Double? = null,
        var avgHr: Int? = null,
        var maxHr: Int? = null,
        var calories: Int? = null,
    )

    /** Значения полей сообщения по порядку определения; -1 — поле отсутствует или невалидно. */
    private class Message(val next: Int, val values: LongArray)

    fun decode(bytes: ByteArray): FitActivity? {
        if (bytes.size < 14) return null
        val headerSize = bytes[0].toInt() and 0xFF
        if ((headerSize != 12 && headerSize != 14) || headerSize >= bytes.size) return null
        if (!bytes.sliceArray(4..7).contentEquals(".FIT".toByteArray(Charsets.US_ASCII))) return null
        // Контрольная сумма в конце файла по спецификации необязательна, поэтому пробуются оба
        // варианта: когда последние два байта — она, и когда записями заполнен весь файл.
        return decodeRecords(bytes, headerSize, bytes.size - 2) ?: decodeRecords(bytes, headerSize, bytes.size)
    }

    private fun decodeRecords(bytes: ByteArray, from: Int, to: Int): FitActivity? =
        runCatching { read(bytes, from, to) }.getOrNull()

    private fun read(bytes: ByteArray, from: Int, to: Int): FitActivity? {
        val definitions = HashMap<Int, Definition>()
        var session: Session? = null
        val heartRate = ArrayList<Pair<Long, Int>>()
        var pos = from
        while (pos < to) {
            val header = bytes[pos++].toInt() and 0xFF
            // Сжатая временная метка: старый формат, современные часы его не пишут.
            if (header and 0x80 != 0) return null
            if (header and 0x40 != 0) {
                pos = readDefinition(bytes, pos, header, definitions) ?: return null
            } else {
                val local = if (header and 0x10 != 0) bytes[pos++].toInt() and 0xFF else header and 0x0F
                val def = definitions[local] ?: return null
                val message = readMessage(bytes, pos, def) ?: return null
                pos = message.next
                // Запись вылезла за пределы файла — он обрезан.
                if (pos > to) return null
                when (def.global) {
                    SESSION -> if (session == null) session = readSession(message.values, def)
                    RECORD -> readRecord(message.values, def, heartRate)
                }
            }
        }
        val s = session ?: return null
        return FitActivity(
            startTime = s.start ?: heartRate.firstOrNull()?.first,
            elapsedSec = s.elapsed,
            avgHr = s.avgHr,
            maxHr = s.maxHr,
            calories = s.calories,
            heartRate = heartRate,
        )
    }

    private fun readDefinition(bytes: ByteArray, pos: Int, header: Int, definitions: HashMap<Int, Definition>): Int? {
        var p = pos
        val local = if (header and 0x10 != 0) u8(bytes, p++) else header and 0x0F
        p++ // reserved
        val bigEndian = u8(bytes, p++) != 0
        val global = u16(bytes, p, bigEndian)
        p += 2
        val count = u8(bytes, p++)
        val fields = IntArray(count * 3)
        for (i in 0 until count) {
            fields[i * 3] = u8(bytes, p)
            fields[i * 3 + 1] = u8(bytes, p + 1)
            fields[i * 3 + 2] = u8(bytes, p + 2)
            p += 3
        }
        // Developer-поля (данные производителей) только пропускаются — достаточно их размеров.
        var devSizes = IntArray(0)
        if (header and 0x20 != 0) {
            devSizes = IntArray(u8(bytes, p++))
            for (i in devSizes.indices) {
                devSizes[i] = u8(bytes, p + 1)
                p += 3
            }
        }
        definitions[local] = Definition(global, bigEndian, fields, devSizes)
        return p
    }

    private fun readMessage(bytes: ByteArray, pos: Int, def: Definition): Message? {
        var p = pos
        val count = def.fields.size / 3
        val values = LongArray(count)
        for (i in 0 until count) {
            val size = def.fields[i * 3 + 1]
            values[i] = value(bytes, p, size, def.fields[i * 3 + 2], def.bigEndian)
            p += size
        }
        for (size in def.devSizes) p += size
        return Message(p, values)
    }

    /** Беззнаковое значение; -1 — все биты единицы (для z-типов — все нули), то есть «нет значения». */
    private fun value(bytes: ByteArray, pos: Int, size: Int, baseType: Int, bigEndian: Boolean): Long {
        var v = 0L
        if (bigEndian) {
            for (i in 0 until size) v = (v shl 8) or (bytes[pos + i].toLong() and 0xFF)
        } else {
            for (i in size - 1 downTo 0) v = (v shl 8) or (bytes[pos + i].toLong() and 0xFF)
        }
        val invalid = when (baseType) {
            0x0A, 0x8B, 0x8C, 0x90 -> v == 0L // uint8z, uint16z, uint32z, uint64z
            else -> if (size >= 8) v == -1L else v == (1L shl (size * 8)) - 1
        }
        return if (invalid) -1L else v
    }

    private fun readSession(values: LongArray, def: Definition): Session {
        val s = Session()
        for (i in values.indices) {
            val v = values[i]
            if (v < 0) continue
            when (def.fields[i * 3]) {
                2 -> s.start = fitTime(v)
                7 -> s.elapsed = v / 1000.0
                11 -> s.calories = v.toInt()
                16 -> s.avgHr = v.toInt()
                17 -> s.maxHr = v.toInt()
            }
        }
        return s
    }

    private fun readRecord(values: LongArray, def: Definition, out: MutableList<Pair<Long, Int>>) {
        var timestamp = -1L
        var hr = -1L
        for (i in values.indices) {
            val v = values[i]
            if (v < 0) continue
            when (def.fields[i * 3]) {
                253 -> timestamp = v
                3 -> hr = v
            }
        }
        if (timestamp >= 0 && hr in 1..255) out += fitTime(timestamp) to hr.toInt()
    }

    private fun fitTime(seconds: Long): Long = (seconds + FIT_EPOCH_OFFSET_SEC) * 1000

    private fun u8(bytes: ByteArray, pos: Int): Int = bytes[pos].toInt() and 0xFF

    private fun u16(bytes: ByteArray, pos: Int, bigEndian: Boolean): Int =
        if (bigEndian) (u8(bytes, pos) shl 8) or u8(bytes, pos + 1) else u8(bytes, pos) or (u8(bytes, pos + 1) shl 8)
}
