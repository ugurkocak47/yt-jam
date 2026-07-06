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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.syncstream.app.util.RoomCode

/** Ana Ekran: kullanıcı adı + oda kurma / koda katılma + mağaza girişi. */
@Composable
fun HomeScreen(
    onEnterRoom: (roomCode: String, username: String) -> Unit,
    onOpenStore: (username: String) -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }

    val usernameValid = username.trim().length in 3..24
    val joinCodeValid = RoomCode.isValid(joinCode)

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("SyncStream", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Birlikte, aynı anda dinleyin",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(32.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Kullanıcı adı") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = { onEnterRoom(RoomCode.generate(), username.trim()) },
            enabled = usernameValid,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Oda Kur") }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = joinCode,
            onValueChange = { joinCode = RoomCode.normalize(it).take(RoomCode.LENGTH) },
            label = { Text("Oda kodu (örn. A7K2MP)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(8.dp))

        OutlinedButton(
            onClick = { onEnterRoom(RoomCode.normalize(joinCode), username.trim()) },
            enabled = usernameValid && joinCodeValid,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Odaya Katıl") }

        Spacer(Modifier.height(16.dp))

        TextButton(
            onClick = { onOpenStore(username.trim()) },
            enabled = usernameValid,
        ) { Text("🎨 Mağaza — tema & emoji") }
    }
}
