package com.syncstream.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.syncstream.app.sync.AuthApi
import com.syncstream.app.sync.AuthResult
import com.syncstream.app.sync.AuthSession
import kotlinx.coroutines.launch

/**
 * Supabase Auth (GoTrue) e-posta/şifre giriş ekranı.
 * Başarıda [AuthSession] doldurulur; sonrasında StoreApi ve SignalRConnection
 * token'ı otomatik kullanır. "Misafir" seçeneği her zaman açıktır —
 * backend JWT'siz modda çalışıyorsa misafir akışı tam işlevseldir.
 */
@Composable
fun LoginScreen(
    api: AuthApi,
    onDone: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val inputValid = email.contains('@') && password.length >= 6

    fun submit(action: suspend () -> AuthResult) {
        busy = true
        info = null
        scope.launch {
            when (val result = action()) {
                is AuthResult.Success -> {
                    AuthSession.apply(result.session)
                    onDone()
                }
                AuthResult.NeedsEmailConfirmation ->
                    info = "Kayıt alındı — e-postandaki doğrulama bağlantısına tıkla."
                is AuthResult.Failure -> info = result.message
            }
            busy = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("SyncStream", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Hesabınla giriş yap",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(32.dp))

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("E-posta") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Şifre (en az 6 karakter)") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        info?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = { submit { api.signIn(email.trim(), password) } },
            enabled = inputValid && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Bekleyin…" else "Giriş Yap") }

        Spacer(Modifier.height(8.dp))

        OutlinedButton(
            onClick = { submit { api.signUp(email.trim(), password) } },
            enabled = inputValid && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Kayıt Ol") }

        Spacer(Modifier.height(16.dp))

        TextButton(onClick = onDone, enabled = !busy) {
            Text("Misafir olarak devam et")
        }
    }
}
