package com.syncstream.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.syncstream.app.config.SupabaseConfig
import com.syncstream.app.config.defaultApiUrl
import com.syncstream.app.sync.AuthApi
import com.syncstream.app.sync.AuthSession
import com.syncstream.app.sync.SessionRefresher
import com.syncstream.app.sync.StoreApi
import com.syncstream.app.ui.HomeScreen
import com.syncstream.app.ui.LoginScreen
import com.syncstream.app.ui.RoomScreen
import com.syncstream.app.ui.StoreScreen
import com.syncstream.app.util.parseHexColor

/** Basit ekran durumu — ileride navigation kütüphanesine taşınabilir. */
sealed interface Screen {
    data object Login : Screen
    data object Home : Screen
    data class Room(val roomCode: String, val username: String) : Screen
    data class Store(val username: String) : Screen
}

@Composable
fun App() {
    // Kuşanılan tema/renk özelleştirmesi MaterialTheme'e buradan uygulanır.
    var equippedPrimaryHex by remember { mutableStateOf<String?>(null) }
    val colorScheme = remember(equippedPrimaryHex) {
        equippedPrimaryHex?.let(::parseHexColor)
            ?.let { darkColorScheme(primary = Color(it)) }
            ?: darkColorScheme()
    }

    MaterialTheme(colorScheme = colorScheme) {
        Surface(color = MaterialTheme.colorScheme.background) {
            // Supabase yapılandırılmışsa girişle başlanır; değilse misafir modu (Home).
            var screen by remember {
                mutableStateOf<Screen>(if (SupabaseConfig.isConfigured) Screen.Login else Screen.Home)
            }
            val authApi = remember {
                if (SupabaseConfig.isConfigured) AuthApi(SupabaseConfig.url!!, SupabaseConfig.anonKey!!)
                else null
            }
            val storeApi = remember {
                val refresher = SessionRefresher(authApi)
                StoreApi(
                    defaultApiUrl(),
                    tokenProvider = AuthSession.tokenProvider,
                    onUnauthorized = refresher::tryRefresh,
                )
            }

            when (val current = screen) {
                is Screen.Login -> LoginScreen(
                    api = authApi ?: return@Surface,     // Login yalnızca yapılandırılmışken açılır
                    onDone = { screen = Screen.Home },
                )
                is Screen.Home -> HomeScreen(
                    onEnterRoom = { code, username -> screen = Screen.Room(code, username) },
                    onOpenStore = { username -> screen = Screen.Store(username) },
                )
                is Screen.Room -> RoomScreen(
                    roomCode = current.roomCode,
                    username = current.username,
                    onLeave = { screen = Screen.Home },
                )
                is Screen.Store -> StoreScreen(
                    username = current.username,
                    api = storeApi,
                    onEquippedColorChanged = { equippedPrimaryHex = it },
                    onBack = { screen = Screen.Home },
                )
            }
        }
    }
}
