package com.sonnik.topower.fit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Чтение FIT-файла тренировки: сводка session и отсчёты пульса record. */
class FitDecoderTest {
    private val start = 1_790_000_000_000L

    @Test fun readsSessionAndHeartRate() {
        val file = FitTestFile()
        file.definition(0, MSG_SESSION, *SESSION_FIELDS.toTypedArray())
        file.data(0, fitSeconds(start + 3000), fitSeconds(start), 3000L, 431L, 128L, 165L)
        file.definition(1, MSG_RECORD, *RECORD_FIELDS.toTypedArray())
        file.data(1, fitSeconds(start), 100L)
        file.data(1, fitSeconds(start + 1000), 110L)
        file.data(1, fitSeconds(start + 2000), null) // 0xFF — часы не измерили
        file.data(1, fitSeconds(start + 3000), 120L)

        val activity = FitDecoder.decode(file.build())!!

        assertEquals(start, activity.startTime)
        assertEquals(3.0, activity.elapsedSec!!, 1e-9)
        assertEquals(128, activity.avgHr)
        assertEquals(165, activity.maxHr)
        assertEquals(431, activity.calories)
        assertEquals(listOf(start to 100, start + 1000 to 110, start + 3000 to 120), activity.heartRate)
    }

    /** Порядок байтов задаётся в описании сообщения, а локальный номер больше 15 идёт вторым байтом заголовка. */
    @Test fun readsBigEndianAndTwoByteHeaders() {
        val file = FitTestFile(bigEndian = true)
        file.definition(20, MSG_SESSION, Triple(2, 4, FIT_UINT32), Triple(7, 4, FIT_UINT32))
        file.data(20, fitSeconds(start), 65_000L)
        file.definition(3, MSG_RECORD, *RECORD_FIELDS.toTypedArray())
        file.data(3, fitSeconds(start), 99L)

        val activity = FitDecoder.decode(file.build())!!

        assertEquals(start, activity.startTime)
        assertEquals(65.0, activity.elapsedSec!!, 1e-9)
        assertEquals(listOf(start to 99), activity.heartRate)
    }

    /** Незнакомые сообщения и developer-поля перескакиваются, не сбивая чтение. */
    @Test fun skipsUnknownMessagesAndDeveloperFields() {
        val file = FitTestFile()
        file.definition(0, MSG_SPLIT, listOf(Triple(253, 4, FIT_UINT32), Triple(0, 2, FIT_UINT16)), dev = listOf(100 to 1, 101 to 2))
        file.data(0, listOf(fitSeconds(start), 5L), devBytes = 3)
        file.definition(1, MSG_SESSION, Triple(2, 4, FIT_UINT32))
        file.data(1, fitSeconds(start))
        file.definition(2, MSG_EVENT, Triple(253, 4, FIT_UINT32), Triple(0, 1, FIT_ENUM), Triple(1, 1, FIT_ENUM))
        file.data(2, fitSeconds(start), 0L, 4L)

        val activity = FitDecoder.decode(file.build())!!

        assertEquals(start, activity.startTime)
        assertTrue(activity.heartRate.isEmpty())
        assertNull(activity.avgHr)
    }

    @Test fun rejectsBrokenFiles() {
        assertNull(FitDecoder.decode(ByteArray(10)))
        assertNull(FitDecoder.decode(ByteArray(20) { 1 }))
        val valid = fitFileWithHeartRate(start, listOf(100, 110, 120))
        // Обрезанный посреди записи.
        assertNull(FitDecoder.decode(valid.copyOf(valid.size - 10)))
        // Контрольная сумма в конце файла необязательна.
        assertEquals(3, FitDecoder.decode(valid.copyOf(valid.size - 2))!!.heartRate.size)
        // Сжатая временная метка — устаревший формат.
        val legacy = valid.copyOf()
        legacy[14] = 0x81.toByte()
        assertNull(FitDecoder.decode(legacy))
    }

    /** Без сообщения session непонятно, чьи это отсчёты. */
    @Test fun requiresSession() {
        val file = FitTestFile()
        file.definition(1, MSG_RECORD, *RECORD_FIELDS.toTypedArray())
        file.data(1, fitSeconds(start), 100L)
        assertNull(FitDecoder.decode(file.build()))
    }

    /** Если у session нет времени начала, берётся первый отсчёт. */
    @Test fun startFallsBackToFirstSample() {
        val file = FitTestFile()
        file.definition(0, MSG_SESSION, Triple(16, 1, FIT_UINT8))
        file.data(0, 140L)
        file.definition(1, MSG_RECORD, *RECORD_FIELDS.toTypedArray())
        file.data(1, fitSeconds(start), 100L)
        file.data(1, fitSeconds(start + 1000), null)
        file.data(1, fitSeconds(start + 2000), 102L)

        val activity = FitDecoder.decode(file.build())!!

        assertEquals(start, activity.startTime)
        assertEquals(140, activity.avgHr)
        assertNull(activity.elapsedSec)
        assertEquals(2, activity.heartRate.size)
    }
}
