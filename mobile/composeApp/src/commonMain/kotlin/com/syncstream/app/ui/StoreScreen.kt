package com.syncstream.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.syncstream.app.model.CustomizationItem
import com.syncstream.app.model.CustomizationKind
import com.syncstream.app.model.StoreProfile
import com.syncstream.app.sync.StoreApi
import kotlinx.coroutines.launch

/**
 * Customization mağazası: coin bakiyesi, katalog, satın alma ve kuşanma.
 * Tema/renk kuşanıldığında `onEquippedColorChanged` üst katmana bildirir
 * (App, MaterialTheme'i günceller).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoreScreen(
    username: String,
    api: StoreApi,
    onEquippedColorChanged: (primaryHex: String?) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<List<CustomizationItem>>(emptyList()) }
    var profile by remember { mutableStateOf<StoreProfile?>(null) }
    var status by remember { mutableStateOf("Yükleniyor…") }

    fun notifyTheme(newProfile: StoreProfile?, items: List<CustomizationItem>) {
        val equippedColor = items.firstOrNull {
            it.slug in (newProfile?.equippedSlugs ?: emptySet()) &&
                (it.kind == CustomizationKind.THEME || it.kind == CustomizationKind.COLOR)
        }
        onEquippedColorChanged(equippedColor?.payload?.get("primary"))
    }

    LaunchedEffect(username) {
        try {
            catalog = api.getCatalog()
            profile = api.getProfile(username)
            status = if (catalog.isEmpty()) "Katalog boş veya sunucuya erişilemiyor" else ""
            notifyTheme(profile, catalog)
        } catch (e: Exception) {
            status = "Bağlantı hatası: ${e.message}"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Mağaza")
                        Text(
                            "${profile?.coins ?: "…"} coin · $username",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (status.isNotEmpty()) {
                Text(
                    status,
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(catalog, key = { it.slug }) { item ->
                    StoreItemCard(
                        item = item,
                        owned = item.slug in (profile?.ownedSlugs ?: emptySet()),
                        equipped = item.slug in (profile?.equippedSlugs ?: emptySet()),
                        onBuy = {
                            scope.launch {
                                api.purchase(username, item.slug)?.let {
                                    profile = it
                                } ?: run { status = "Satın alınamadı (bakiye yetersiz olabilir)" }
                            }
                        },
                        onEquip = {
                            scope.launch {
                                api.equip(username, item.slug)?.let {
                                    profile = it
                                    notifyTheme(it, catalog)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreItemCard(
    item: CustomizationItem,
    owned: Boolean,
    equipped: Boolean,
    onBuy: () -> Unit,
    onEquip: () -> Unit,
) {
    Card {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    (item.payload["emoji"]?.plus(" ") ?: "") + item.title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    "${item.priceCoins} coin · ${kindLabel(item.kind)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                equipped -> OutlinedButton(onClick = {}, enabled = false) { Text("Aktif") }
                owned -> OutlinedButton(onClick = onEquip) { Text("Kuşan") }
                else -> Button(onClick = onBuy) { Text("Satın Al") }
            }
        }
    }
}

private fun kindLabel(kind: CustomizationKind): String = when (kind) {
    CustomizationKind.EMOJI -> "Emoji"
    CustomizationKind.THEME -> "Tema"
    CustomizationKind.COLOR -> "Renk"
    CustomizationKind.PRIORITY_SONG -> "Öncelikli şarkı"
    CustomizationKind.UNKNOWN -> "Diğer"
}
