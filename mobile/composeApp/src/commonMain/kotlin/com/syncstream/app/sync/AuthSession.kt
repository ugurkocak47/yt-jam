package com.syncstream.app.sync

/**
 * Uygulama geneli kimlik doğrulama oturumu.
 *
 * Supabase Auth girişi tamamlandığında [accessToken] set edilir; StoreApi
 * (Authorization başlığı) ve SignalRConnection (access_token query) her istekte
 * bu değeri okur. Null iken tüm istekler anonimdir — backend'in JWT'siz
 * geliştirme moduyla birebir uyumlu. Login/refresh akışı eklendiğinde token'ı
 * güncel tutmak bu tek noktadan yapılır.
 */
object AuthSession {
    var accessToken: String? = null
    var refreshToken: String? = null
    var email: String? = null

    val tokenProvider: () -> String? = { accessToken }

    val isSignedIn: Boolean get() = !accessToken.isNullOrBlank()

    /** Başarılı login/refresh sonrası oturumu tek adımda uygular. */
    fun apply(session: AuthSessionData) {
        accessToken = session.accessToken
        refreshToken = session.refreshToken
        email = session.email
    }

    fun signOut() {
        accessToken = null
        refreshToken = null
        email = null
    }
}
