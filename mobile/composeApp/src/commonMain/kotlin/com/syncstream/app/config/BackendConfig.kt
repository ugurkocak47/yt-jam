package com.syncstream.app.config

/**
 * RoomHub WebSocket adresi.
 * Android emülatörü host makineye 10.0.2.2 üzerinden, iOS simülatörü
 * localhost üzerinden erişir. Gerçek cihazda LAN IP/domain ile değiştirilir.
 */
expect fun defaultHubUrl(): String

/** REST API kökü (mağaza uçları). */
expect fun defaultApiUrl(): String
