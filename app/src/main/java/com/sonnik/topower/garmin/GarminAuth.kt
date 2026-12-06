package com.sonnik.topower.garmin

import java.util.Base64

/**
 * Ключ Personal API и токен доступа. Ключ создаёт пользователь в Garmin Connect; токен
 * получается в обмен на ключ, живёт сутки и хранится вместе со сроком, чтобы не менять
 * ключ на токен при каждом запросе.
 */
class GarminAuth(
    private val store: SecretStore,
    private val requestToken: suspend (key: String) -> String,
) {
    /**
     * Обменов ключа на токен с создания объекта. У этого адреса у Garmin самый жёсткий предел
     * (на форуме — 100, а после превышения аккаунт блокируется на дни), поэтому он и считается.
     */
    var tokenRequests: Int = 0
        private set

    /** Токен с годным запасом срока; иначе — новый в обмен на ключ. */
    suspend fun token(now: Long = System.currentTimeMillis()): String {
        store.get(KEY_TOKEN)?.takeIf { (expiresAt() ?: 0L) - now > REFRESH_WINDOW_MS }?.let { return it }
        val key = store.get(KEY_KEY)?.takeIf { it.isNotBlank() } ?: throw GarminAuthException()
        val token = requestToken(key)
        tokenRequests++
        store.put(KEY_TOKEN, token)
        store.put(KEY_EXPIRES, (tokenExpiresAt(token) ?: (now + TOKEN_TTL_MS)).toString())
        return token
    }

    /** Сервер отклонил токен: получает новый, не глядя на сохранённый срок. */
    suspend fun refreshToken(now: Long = System.currentTimeMillis()): String {
        store.put(KEY_TOKEN, null)
        return token(now)
    }

    private fun expiresAt(): Long? = store.get(KEY_EXPIRES)?.toLongOrNull()

    companion object {
        /** Срок токена по документации Garmin. */
        const val TOKEN_TTL_MS = 24 * 60 * 60 * 1000L

        /** Меняем токен заранее, как официальная библиотека Garmin. */
        const val REFRESH_WINDOW_MS = 60 * 60 * 1000L

        const val KEY_KEY = "api_key"
        const val KEY_TOKEN = "token"
        const val KEY_EXPIRES = "token_expires"

        fun hasKey(store: SecretStore): Boolean = !store.get(KEY_KEY).isNullOrBlank()

        /** Запоминает ключ; токен от прежнего ключа больше не годится. */
        fun saveKey(store: SecretStore, key: String) {
            store.put(KEY_KEY, key.trim())
            store.put(KEY_TOKEN, null)
            store.put(KEY_EXPIRES, null)
        }

        fun clear(store: SecretStore) {
            store.put(KEY_KEY, null)
            store.put(KEY_TOKEN, null)
            store.put(KEY_EXPIRES, null)
        }
    }
}

/**
 * Срок токена из claims JWT: поле «exp» в секундах. null — токен не JWT или поля нет,
 * тогда срок берётся по умолчанию.
 */
fun tokenExpiresAt(jwt: String): Long? {
    val payload = jwt.split('.').getOrNull(1) ?: return null
    val decoded = runCatching {
        val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
        String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
    }.getOrNull() ?: return null
    return Regex("\"exp\"\\s*:\\s*(\\d+)").find(decoded)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
}
