package com.syncstream.app

import com.syncstream.app.model.CustomizationKind
import com.syncstream.app.sync.StoreApi
import com.syncstream.app.util.parseHexColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreApiTest {

    @Test
    fun parseCatalogFromBackendShape() {
        // System.Text.Json çıktısı: camelCase alanlar, enum sayı olarak.
        val body = """
            [
              {"slug":"theme-neon","kind":1,"title":"Neon Tema","priceCoins":200,
               "payload":{"primary":"#39FF14"}},
              {"slug":"emoji-fire","kind":0,"title":"Ateş Emojisi","priceCoins":50,
               "payload":{"emoji":"🔥"}},
              {"slug":"priority-song","kind":3,"title":"Öncelikli Şarkı","priceCoins":150,
               "payload":{}}
            ]
        """.trimIndent()

        val catalog = StoreApi.parseCatalog(body)

        assertEquals(3, catalog.size)
        assertEquals(CustomizationKind.THEME, catalog[0].kind)
        assertEquals("#39FF14", catalog[0].payload["primary"])
        assertEquals(CustomizationKind.EMOJI, catalog[1].kind)
        assertEquals(CustomizationKind.PRIORITY_SONG, catalog[2].kind)
        assertEquals(200, catalog[0].priceCoins)
    }

    @Test
    fun parseKindAcceptsStringToo() {
        val item = StoreApi.parseItem(
            SignalRJson("""{"slug":"x","kind":"theme","title":"T","priceCoins":1,"payload":{}}""")
        )
        assertEquals(CustomizationKind.THEME, item?.kind)
    }

    @Test
    fun parseProfileExtractsInventory() {
        val profile = StoreApi.parseProfile(
            """{"username":"ayse","coins":300,"ownedSlugs":["theme-neon"],"equippedSlugs":["theme-neon"]}"""
        )

        assertEquals("ayse", profile?.username)
        assertEquals(300, profile?.coins)
        assertTrue(profile!!.ownedSlugs.contains("theme-neon"))
        assertTrue(profile.equippedSlugs.contains("theme-neon"))
    }

    @Test
    fun malformedBodiesReturnEmptyOrNull() {
        assertTrue(StoreApi.parseCatalog("not json").isEmpty())
        assertNull(StoreApi.parseProfile("{}"))          // username zorunlu
        assertNull(StoreApi.parseProfile("garbage"))
    }

    @Test
    fun hexColorParsing() {
        assertEquals(0xFF39FF14, parseHexColor("#39FF14"))
        assertEquals(0xFF000000, parseHexColor("000000"))
        assertNull(parseHexColor("#39FF1"))              // eksik hane
        assertNull(parseHexColor("#GGGGGG"))             // geçersiz hex
    }
}

/** Test yardımcı: string'i JsonElement'e çevirir. */
private fun SignalRJson(raw: String) =
    com.syncstream.app.sync.SignalRProtocol.json.parseToJsonElement(raw)
