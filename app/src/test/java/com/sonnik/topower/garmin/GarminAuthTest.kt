package com.sonnik.topower.garmin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import kotlinx.coroutines.runBlocking

/** Ключ и токен Garmin: токен переиспользуется, пока у него есть запас срока. */
class GarminAuthTest {
    private class MemorySecrets : SecretStore {
        val values = HashMap<String, String>()
        override fun get(name: String): String? = values[name]
        override fun put(name: String, value: String?) {
            if (value == null) values.remove(name) else values[name] = value
        }
    }

    private val now = 1_700_000_000_000L
    private val store = MemorySecrets()
    private var requests = 0

    /** Токен — срок в claim «exp» (секунды). */
    private fun auth(expSec: Long = now / 1000 + 2 * 3600, raw: Boolean = false) = GarminAuth(store) {
        requests++
        if (raw) "opaque-token" else jwt(expSec)
    }

    private fun jwt(expSec: Long): String {
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"sub\":\"u1\",\"exp\":$expSec}".toByteArray())
        return "eyJhbGciOiJSUzI1NiJ9.$payload.c2ln"
    }

    /** Пока до срока больше часа, токен берётся из хранилища. */
    @Test fun tokenIsReusedWhileItHasAnHourLeft() = runBlocking {
        val auth = auth()
        store.put(GarminAuth.KEY_KEY, "key")
        assertEquals(0, requests)
        auth.token(now)
        auth.token(now + 30 * 60_000L)
        assertEquals(1, requests)
    }

    /** Осталось меньше часа — токен меняется заранее. */
    @Test fun tokenIsRefreshedWhenItIsAboutToExpire() = runBlocking {
        val auth = auth(expSec = now / 1000 + 30 * 60)
        store.put(GarminAuth.KEY_KEY, "key")
        auth.token(now)
        auth.token(now)
        assertEquals(2, requests)
    }

    /** Токен без claims живёт сутки — как говорит документация Garmin. */
    @Test fun nonJwtTokenLivesADay() = runBlocking {
        val auth = auth(raw = true)
        store.put(GarminAuth.KEY_KEY, "key")
        auth.token(now)
        auth.token(now + GarminAuth.TOKEN_TTL_MS - GarminAuth.REFRESH_WINDOW_MS - 1)
        assertEquals(1, requests)
        auth.token(now + GarminAuth.TOKEN_TTL_MS - GarminAuth.REFRESH_WINDOW_MS)
        assertEquals(2, requests)
    }

    @Test fun refreshTokenIgnoresCache() = runBlocking {
        val auth = auth()
        store.put(GarminAuth.KEY_KEY, "key")
        auth.token(now)
        auth.refreshToken(now)
        assertEquals(2, requests)
    }

    @Test fun withoutKeyItIsAnAuthError() = runBlocking {
        try {
            auth().token(now)
            fail("expected GarminAuthException")
        } catch (e: GarminAuthException) {
            assertEquals(0, requests)
        }
    }

    /** Новый ключ — старый токен больше не годится. */
    @Test fun savingKeyDropsOldToken() = runBlocking {
        val auth = auth()
        GarminAuth.saveKey(store, "  first-key  ")
        assertEquals("first-key", store.get(GarminAuth.KEY_KEY))
        assertTrue(GarminAuth.hasKey(store))
        auth.token(now)
        GarminAuth.saveKey(store, "second-key")
        assertNull(store.get(GarminAuth.KEY_TOKEN))
        auth.token(now)
        assertEquals(2, requests)
        GarminAuth.clear(store)
        assertFalse(GarminAuth.hasKey(store))
        assertTrue(store.values.isEmpty())
    }

    @Test fun readsExpiryFromJwt() {
        assertEquals(1_700_000_000_000L, tokenExpiresAt(jwt(1_700_000_000L)))
        assertNull(tokenExpiresAt("opaque-token"))
        assertNull(tokenExpiresAt("a.b-with-invalid-base64!"))
    }

    @Test fun syncIsDueHourAfterLastSuccessAndNotRightAfterFailure() {
        val hour = 60 * 60 * 1000L
        val pause = 15 * 60 * 1000L
        assertTrue(syncIsDue(lastSyncAt = 0, lastAttemptAt = 0, now = hour))
        assertFalse(syncIsDue(lastSyncAt = 0, lastAttemptAt = 0, now = hour - 1))
        // Прошёл час, но неудачная попытка была только что — ждём паузу.
        assertFalse(syncIsDue(lastSyncAt = 0, lastAttemptAt = hour - 1, now = hour))
        assertTrue(syncIsDue(lastSyncAt = 0, lastAttemptAt = hour - pause, now = hour))
        // Часы перевели назад — синхронизируем, не ждём «будущего».
        assertTrue(syncIsDue(lastSyncAt = 10 * hour, lastAttemptAt = 0, now = hour))
    }
}
