package com.syncstream.app.util

/**
 * "#RRGGBB" biçimindeki hex rengi 0xFFRRGGBB ARGB değerine çevirir.
 * Tema/renk özelleştirme payload'ları bu biçimi kullanır.
 */
fun parseHexColor(hex: String): Long? {
    val cleaned = hex.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    val rgb = cleaned.toLongOrNull(16) ?: return null
    return 0xFF000000L or rgb
}
