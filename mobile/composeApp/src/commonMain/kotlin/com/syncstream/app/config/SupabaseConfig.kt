package com.syncstream.app.config

/**
 * Supabase proje bilgileri (istemci tarafı — yalnızca public değerler).
 *
 * `anonKey` tasarım gereği istemcide taşınabilir bir PUBLIC anahtardır (RLS
 * ile korunur); service-role anahtarı ASLA mobil uygulamaya konmaz.
 * Değerler boş bırakılırsa uygulama misafir modunda çalışır (login ekranı
 * atlanır, tüm istekler anonim gider — backend'in JWT'siz geliştirme modu).
 */
object SupabaseConfig {
    var url: String? = null          // örn. https://xyzcompany.supabase.co
    var anonKey: String? = null

    val isConfigured: Boolean
        get() = !url.isNullOrBlank() && !anonKey.isNullOrBlank()
}
