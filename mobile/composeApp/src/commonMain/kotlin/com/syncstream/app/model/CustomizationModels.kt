package com.syncstream.app.model

/** Backend `CustomizationKind` karşılığı (System.Text.Json sayı veya string üretebilir). */
enum class CustomizationKind {
    EMOJI, THEME, COLOR, PRIORITY_SONG, UNKNOWN;

    companion object {
        fun fromCode(code: Int): CustomizationKind =
            entries.getOrElse(code) { UNKNOWN }

        fun fromName(name: String): CustomizationKind = when (name.uppercase()) {
            "EMOJI" -> EMOJI
            "THEME" -> THEME
            "COLOR" -> COLOR
            "PRIORITYSONG", "PRIORITY_SONG" -> PRIORITY_SONG
            else -> UNKNOWN
        }
    }
}

data class CustomizationItem(
    val slug: String,
    val kind: CustomizationKind,
    val title: String,
    val priceCoins: Int,
    val payload: Map<String, String> = emptyMap(),
)

data class StoreProfile(
    val username: String,
    val coins: Int,
    val ownedSlugs: Set<String>,
    val equippedSlugs: Set<String>,
)
