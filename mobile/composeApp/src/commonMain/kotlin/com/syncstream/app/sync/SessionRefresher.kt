package com.syncstream.app.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 401 alan istemciler için ortak oturum tazeleme noktası.
 *
 * Başarıda [AuthSession] güncellenir ve istek yeniden denenebilir (true döner).
 * Refresh token geçersizse oturum kapatılır (false) — kullanıcı tekrar login
 * olana kadar istekler anonim devam eder. Mutex, eşzamanlı 401'lerin aynı anda
 * birden çok refresh isteği atmasını önler.
 */
class SessionRefresher(private val authApi: AuthApi?) {
    private val mutex = Mutex()

    suspend fun tryRefresh(): Boolean = mutex.withLock {
        val api = authApi ?: return false
        val refreshToken = AuthSession.refreshToken ?: return false

        when (val result = api.refresh(refreshToken)) {
            is AuthResult.Success -> {
                AuthSession.apply(result.session)
                true
            }
            else -> {
                AuthSession.signOut()
                false
            }
        }
    }
}
